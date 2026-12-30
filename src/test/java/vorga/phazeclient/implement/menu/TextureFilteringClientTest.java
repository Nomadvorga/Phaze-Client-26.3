package vorga.phazeclient.implement.menu;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.renderer.texture.AbstractTexture;
import vorga.phazeclient.api.system.gfx.PhazeCommand;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazeTarget;
import vorga.phazeclient.api.system.gfx.PhazeUniforms;
import vorga.phazeclient.testsupport.ClientGpu;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.implement.Image;
import vorga.phazeclient.implement.menu.components.implement.other.BackgroundComponent;
import vorga.phazeclient.implement.menu.components.implement.window.implement.settings.color.SettingColorPickerWindow;
import vorga.phazeclient.implement.menu.components.implement.window.implement.settings.color.component.AlphaComponent;
import vorga.phazeclient.implement.menu.components.implement.window.implement.settings.color.component.SaturationComponent;
import vorga.phazeclient.implement.menu.components.implement.window.implement.settings.itempicker.ItemPickerColorWindow;
import vorga.phazeclient.implement.menu.loading.BootstrapLoadingRenderer;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;


public final class TextureFilteringClientTest implements FabricClientGameTest {
    private static final String HUE = "textures/color_picker/hue.png";
    private static final String TRIANGLE = "textures/color_picker/triangle.png";
    private static final List<String> UI_TEXTURES = List.of(
            "textures/back_arrow.png", "textures/settings.png", "textures/trash.png",
            "textures/reset.png", "textures/file.png", "textures/file_import.png",
            "textures/edit.png", "textures/share.png", HUE, TRIANGLE,
            "textures/color_picker/alpha.png", "phaze:textures/menu/cross.png");
    private int checks;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(this::verifyDraws);
        var reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone() && client.gui.overlay() == null);
        check(!reload.isCompletedExceptionally(), "real resource reload succeeds");
        context.runOnClient(this::verifyDraws);
        System.out.println("Texture filtering RenderPearl checks passed: " + checks + " (including real resource reload)");
    }

    private void verifyDraws(Minecraft client) {
        BatchedRectangle.flush();
        var previousContext = GuiBatch.currentContext();
        boolean clipped = GuiClipState.isEnabled();
        int clipX = GuiClipState.boxX(), clipY = GuiClipState.boxY(), clipWidth = GuiClipState.boxWidth(), clipHeight = GuiClipState.boxHeight();
        float previousHeight = BatchedRectangle.getRenderTargetFbHeight();
        PhazeOffscreen target = ClientGpu.framebuffer("texture-filtering-check", 128, 128, false);
        var commands = new ArrayList<PhazeCommand>();
        var previous = PhazeGfx.record(commands);
        try {
            GuiBatch.use(ClientGpu.context(client));
            GuiClipState.onDisable();
            BatchedRectangle.setRenderTargetFbHeight(target.height());
            var textures = client.getTextureManager();
            var atlas = textures.getTexture(TextureAtlas.LOCATION_BLOCKS);
            var worldSampler = atlas.getSampler();
            var worldView = atlas.getTextureView();
            var cache = RenderSystem.getSamplerCache();
            UiMsdfIconAtlas.warmup();
            for (String path : UI_TEXTURES) textures.getTexture(Identifier.parse(path));
            List<Draw> draws = draws(new PoseStack());
            for (boolean mipmaps : new boolean[]{false, true}) {
                var hud = cache.getClampToEdge(FilterMode.NEAREST, mipmaps);
                for (int repeat = 0; repeat < 4; repeat++) {
                    for (Draw draw : draws) {
                        int start = commands.size();
                        draw.action.run();
                        BatchedRectangle.flush();
                        check(commands.size() > start, draw.name + " records a draw");
                        executeAndRead(target, commands, draw.name);
                        check(atlas.getSampler() == worldSampler && atlas.getTextureView() == worldView
                                && !worldView.isClosed(), draw.name + " preserves the live block atlas");
                        check(cache.getClampToEdge(FilterMode.NEAREST, mipmaps) == hud
                                && hud.getMagFilter() == FilterMode.NEAREST && hud.getMinFilter() == FilterMode.NEAREST,
                                draw.name + " preserves the cached nearest HUD sampler");
                    }
                }
            }
            for (String path : UI_TEXTURES) {
                var sampler = textures.getTexture(Identifier.parse(path)).getSampler();
                check(sampler.getMinFilter() == FilterMode.LINEAR && sampler.getMagFilter() == FilterMode.LINEAR,
                        "UI image uses smooth filtering: " + path);
            }
            for (int cycle = 0; cycle < 3; cycle++) {
                BootstrapLoadingRenderer.close();
                int start = commands.size();
                BootstrapLoadingRenderer.render(64, 64, 0.5F, 1);
                check(commands.size() > start && atlas.getSampler() == worldSampler, "loading preserves world sampler");
                executeAndRead(target, commands, "bootstrap loading");
                Object renderer = field(BootstrapLoadingRenderer.class, "instance", null);
                Object font = field(renderer.getClass(), "medium", renderer);
                var owned = ((AbstractTexture) field(font.getClass(), "texture", font)).getTextureView();
                check(!owned.isClosed(), "loading atlas is live");
                BootstrapLoadingRenderer.close();
                BootstrapLoadingRenderer.close();
                check(owned.isClosed(), "bootstrap disposal releases its owned atlas");
            }
        } finally {
            BatchedRectangle.discardPending();
            GuiClipState.onBox(clipX, clipY, clipWidth, clipHeight);
            if (clipped) GuiClipState.onEnable(); else GuiClipState.onDisable();
            BatchedRectangle.setRenderTargetFbHeight(previousHeight);
            GuiBatch.use(previousContext);
            PhazeGfx.record(previous);
            BootstrapLoadingRenderer.close();
            target.close();
        }
    }

    private void executeAndRead(PhazeOffscreen target, List<PhazeCommand> commands, String label) {
        ClientGpu.clear(target, 0);
        PhazeGfx.run(commands, new PhazeTarget(target.colorView(), null,
                RenderSystem.getDynamicUniforms().writeTransform(new org.joml.Matrix4f()),
                PhazeUniforms.write(ClientGpu.orthoYDown(64, 64).get(new float[16]))));
        commands.clear();
        byte[] pixels = ClientGpu.readRgba(target);
        boolean visible = false;
        for (int i = 3; i < pixels.length; i += 4) if ((pixels[i] & 255) > 2) { visible = true; break; }
        check(visible, label + " executes and produces real GPU pixels");
    }

    private List<Draw> draws(PoseStack matrices) {
        List<Draw> result = new ArrayList<>();
        Image raw = new Image().setTexture("textures/color_picker/alpha.png");
        Image msdf = new Image().setTexture("textures/settings.png");
        var shape = ShapeProperties.create(matrices, 2, 2, 12, 12).build();
        // The 46:1 alpha strip needs a whole-pixel interior after aspect fitting and rotation.
        result.add(new Draw("Image raster fallback", () ->
                raw.render(ShapeProperties.create(matrices, 2, 2, 46, 46).build())));
        result.add(new Draw("Image MSDF icon", () -> msdf.render(shape)));
        for (Class<?> type : List.of(AlphaComponent.class, SaturationComponent.class)) {
            Method strip = method(type, "renderVerticalGradientStrip", PoseStack.class, String.class,
                    float.class, float.class, float.class, float.class, int.class);
            String texture = type == AlphaComponent.class ? "textures/color_picker/alpha.png" : HUE;
            result.add(new Draw(type.getSimpleName() + " gradient", () -> invoke(strip, null, matrices, texture, 2F, 2F, 6F, 30F, -1)));
            Method triangle = method(type, "renderLeftPointingTriangle", PoseStack.class, String.class,
                    float.class, float.class, float.class, float.class, int.class);
            result.add(new Draw(type.getSimpleName() + " triangle", () -> invoke(triangle, null, matrices, TRIANGLE, 2F, 2F, 6F, 6F, -1)));
        }
        for (Class<?> type : List.of(SettingColorPickerWindow.class, ItemPickerColorWindow.class)) {
            Method hue = method(type, "renderHorizontalHueTexture", PoseStack.class,
                    float.class, float.class, float.class, float.class, int.class);
            result.add(new Draw(type.getSimpleName() + " hue", () -> invoke(hue, null, matrices, 2F, 2F, 30F, 6F, -1)));
        }
        Method cross = method(BackgroundComponent.class, "renderConfigCross", PoseStack.class,
                float.class, float.class, float.class, int.class);
        BackgroundComponent background = new BackgroundComponent();
        result.add(new Draw("configuration cross", () -> invoke(cross, background, matrices, 2F, 2F, 10F, -1)));
        return result;
    }

    private static Method method(Class<?> type, String name, Class<?>... parameters) {
        try {
            Method method = type.getDeclaredMethod(name, parameters);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot inspect texture draw " + name, e);
        }
    }

    private static void invoke(Method method, Object receiver, Object... arguments) {
        try {
            method.invoke(receiver, arguments);
        } catch (InvocationTargetException e) {
            throw new AssertionError("Texture draw failed: " + method, e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object field(Class<?> type, String name, Object receiver) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(receiver);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot inspect texture state " + name, e);
        }
    }

    private void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private record Draw(String name, Runnable action) { }
}
