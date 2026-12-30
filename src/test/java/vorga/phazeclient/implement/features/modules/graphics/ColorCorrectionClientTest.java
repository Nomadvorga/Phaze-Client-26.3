package vorga.phazeclient.implement.features.modules.graphics;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.world.Difficulty;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;
import vorga.phazeclient.api.system.hud.HudPassState;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.menu.components.implement.settings.ValueComponent;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.GpuFence;
import org.joml.Vector4f;

import java.util.List;

public final class ColorCorrectionClientTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        ColorCorrection module = context.computeOnClient(client -> ColorCorrection.getInstance());
        List<ValueSetting> sliders = List.of(module.brightness, module.contrast, module.saturation,
                module.hue, module.gamma, module.temperature, module.vibrance);
        List<Float> previous = context.computeOnClient(client -> sliders.stream().map(ValueSetting::getValue).toList());
        boolean enabled = context.computeOnClient(client -> module.isState());
        Screen previousScreen = context.computeOnClient(client -> client.gui.screen());
        try {
            context.runOnClient(client -> {
                sliders.forEach(ValueSetting::reset);
                module.setStateSilent(false);
                check(module.settings().size() == 8, "General and seven ordinary sliders remain");
                MenuScreen.INSTANCE.openGui();
                MenuScreen.INSTANCE.openModuleDetail(module);
            });
            context.waitTicks(8);
            context.runOnClient(client -> check(MenuScreen.INSTANCE.getModuleDetailComponent().getSettingComponents()
                    .stream().filter(row -> row instanceof ValueComponent).count() == 7, "Seven native slider rows"));
            System.out.println("Basic Color Correction UI: " + context.takeScreenshot("color-correction-basic-only"));
            context.runOnClient(client -> {
                MenuScreen.INSTANCE.closeModuleDetail();
                client.gui.setScreen(new TitleScreen());
                int[] unmodified = sample(client, module);
                module.brightness.setValue(0.25F);
                equal(sample(client, module), unmodified, "Disabled module preserves framebuffer pixels");
                sliders.forEach(ValueSetting::reset);
                module.setStateSilent(true);
                equal(sample(client, module), unmodified, "Defaults preserve framebuffer pixels");
                float[] adjustments = {0.25F, 1.5F, 0.0F, 0.3F, 1.7F, 0.7F, 1.5F};
                for (int index = 0; index < sliders.size(); index++) {
                    ValueSetting setting = sliders.get(index);
                    setting.setValue(adjustments[index]);
                    check(difference(sample(client, module), unmodified) > 10,
                            setting.getRawName() + " still changes real post-process pixels");
                    setting.reset();
                }
                equal(sample(client, module), unmodified, "Reset restores identity");
                module.shader.reload();
                module.brightness.setValue(0.25F);
                check(difference(sample(client, module), unmodified) > 10, "Reload retains uniform uploads");
                module.brightness.reset();
            });
            try (var world = context.worldBuilder().adjustSettings(creator -> {
                creator.setName("Phaze Basic Color Correction");
                creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                creator.setDifficulty(Difficulty.PEACEFUL);
            }).create()) {
                context.waitFor(client -> client.player != null && client.level != null);
                context.runOnClient(client -> module.brightness.setValue(0.15F));
                context.waitTicks(20);
                System.out.println("Basic Color Correction world: " + context.takeScreenshot("color-correction-world"));
                context.runOnClient(client -> check(client.level != null && client.player != null, "World still renders"));
            }
        } finally {
            context.runOnClient(client -> {
                for (int index = 0; index < sliders.size(); index++) sliders.get(index).setValue(previous.get(index));
                module.setStateSilent(enabled);
                MenuScreen.INSTANCE.closeModuleDetail();
                client.gui.setScreen(previousScreen);
            });
        }
        System.out.println("Basic Color Correction native client checks passed");
    }

    private static int[] sample(Minecraft client, ColorCorrection module) {
        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flush();
        var framebuffer = client.gameRenderer.mainRenderTarget();
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.clearColorTexture(framebuffer.getColorTexture(), new Vector4f(64/255f,102/255f,153/255f,1));
        encoder.submit();
        module.shader.apply();
        int width=framebuffer.width,height=framebuffer.height;
        byte[] pixels=new byte[width*height*4];
        encoder=RenderSystem.getDevice().createCommandEncoder();
        try(var buffer=RenderSystem.getDevice().createBuffer(() -> "Color correction test pixels",
                GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,pixels.length)) {
            encoder.copyTextureToBuffer(framebuffer.getColorTexture(),buffer,0L,()->{},0);
            try(var fence=encoder.createFence()) {
                encoder.submit();
                check(fence.awaitCompletion(GpuFence.NO_TIMEOUT),"Post process readback completes");
            }
            try(var mapped=buffer.map(true,false)){mapped.data().get(pixels);}
        }
        int offset=((height/2)*width+width/2)*4;
        return new int[]{pixels[offset]&255,pixels[offset+1]&255,pixels[offset+2]&255};
    }

    private static int difference(int[] a, int[] b) {
        return Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]);
    }
    private static void equal(int[] actual, int[] expected, String message) { check(difference(actual, expected) <= 3, message); }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
