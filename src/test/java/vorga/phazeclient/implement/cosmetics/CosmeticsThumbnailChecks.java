package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.ScissorState;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.resources.Identifier;
import com.mojang.math.Axis;
import org.joml.Matrix3x2f;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static vorga.phazeclient.implement.cosmetics.CosmeticGuiElementRenderer.rasteriseUnclipped;

public final class CosmeticsThumbnailChecks {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Clip previous = Clip.capture();
        try {
            restoresScreenClip();
            realWingsAreNotBakedWithTheScreenClip();
            cachedQuadKeepsItsMenuTransformAndClip();
            clippedModelsDoNotKeepTheMenuRepainting();
            liveRasterUsesTheClipScope();
        } finally {
            previous.restore();
        }
        System.out.println("Cosmetics thumbnail checks passed: " + checks);
    }

    private static void restoresScreenClip() {
        Clip screen = new Clip(true, 156, 44, 400, 300);
        screen.restore();
        rasteriseUnclipped(() -> check(!Clip.capture().enabled(), "raster starts without screen clipping"));
        check(screen.equals(Clip.capture()), "normal completion restores the exact screen clip");

        IllegalStateException expected = new IllegalStateException("raster failure");
        try {
            rasteriseUnclipped(() -> {
                check(!Clip.capture().enabled(), "failed raster also starts unclipped");
                RenderSystem.enableScissorForRenderTypeDraws(1, 2, 3, 4);
                throw expected;
            });
            throw new AssertionError("Raster failure was swallowed");
        } catch (IllegalStateException failure) {
            check(failure == expected, "the original raster exception propagates");
        }
        check(screen.equals(Clip.capture()), "failure restores clip coordinates captured before mutation");

        RenderSystem.disableScissorForRenderTypeDraws();
        rasteriseUnclipped(() -> RenderSystem.enableScissorForRenderTypeDraws(5, 6, 7, 8));
        check(!Clip.capture().enabled(), "an initially disabled screen clip remains disabled");

        screen.restore();
        rasteriseUnclipped(() -> {
            rasteriseUnclipped(() -> check(!Clip.capture().enabled(), "nested rasters stay unclipped"));
            check(!Clip.capture().enabled(), "inner completion preserves the outer raster scope");
        });
        check(screen.equals(Clip.capture()), "nested completion restores the original screen clip");
    }

    private static void realWingsAreNotBakedWithTheScreenClip() throws Exception {
        for (String fixture : List.of("angel_wings.bbmodel", "butterfly_wings.bbmodel")) {
            BlockbenchWingModel model = BlockbenchWingModel.load(
                    Path.of("src/main/resources/assets/phaze/cosmetics/models", fixture));
            Field texturesField = BlockbenchWingModel.class.getDeclaredField("textures");
            texturesField.setAccessible(true);
            List<?> textures = (List<?>) texturesField.get(model);
            for (Object texture : textures) textureId(texture, Identifier.fromNamespaceAndPath("phaze", "test/thumbnail"));
            try {
                for (int factor : new int[]{1, 2, 3}) {
                    int width = 100 * factor, height = 40 * factor;
                    Clip screen = new Clip(true, 78 * factor, 22 * factor, 200 * factor, 150 * factor);
                    screen.restore();
                    Vertices broken = record(model, width, height);
                    check(broken.visible < broken.count / 2,
                            fixture + ": screen coordinates reproduce a mostly clipped cached thumbnail");

                    Vertices[] raster = new Vertices[1];
                    rasteriseUnclipped(() -> raster[0] = record(model, width, height));
                    Vertices complete = raster[0];
                    check(complete.count > 100 && complete.count == broken.count,
                            fixture + ": the real model still emits all native catalog vertices");
                    check(complete.visible == complete.count,
                            fixture + ": every raster vertex survives the screen-clip isolation");
                    check(complete.minX > 0 && complete.maxX < width
                                    && complete.minY > 0 && complete.maxY < height,
                            fixture + ": existing model bounds fit entirely inside the texture");
                    check(near((complete.minX + complete.maxX) * 0.5F, width * 0.5F)
                                    && near((complete.minY + complete.maxY) * 0.5F, height * 0.5F),
                            fixture + ": the real geometry is centred before the menu transform");
                    check(screen.equals(Clip.capture()), fixture + ": rendering restores the parent screen clip");
                }
            } finally {
                for (Object texture : textures) textureId(texture, null);
            }
        }
    }

    private static Vertices record(BlockbenchWingModel model, int width, int height) {
        BlockbenchWingModel.Bounds bounds = model.catalogBounds();
        float fit = Math.min(width * 0.84F / (bounds.frontIsXAxis() ? bounds.depth() : bounds.width()),
                height * 0.84F / bounds.height());
        PoseStack matrices = new PoseStack();
        matrices.translate(width * 0.5F, height * 0.5F, 0);
        matrices.scale(fit, -fit, fit);
        matrices.rotate(Axis.YP.rotationDegrees(bounds.frontIsXAxis() ? 90 : 180));
        matrices.translate(-bounds.centerX(), -bounds.centerY(), -bounds.centerZ());
        Vertices vertices = new Vertices(height, Clip.capture());
        model.renderCatalog(matrices,new net.minecraft.client.renderer.SubmitNodeStorage(){
            @Override public void submitCustomGeometry(PoseStack pose,net.minecraft.client.renderer.rendertype.RenderType layer,net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer renderer){renderer.render(pose.last().copy(),vertices);}
        },15728880,null);
        return vertices;
    }

    private static void cachedQuadKeepsItsMenuTransformAndClip() {
        for (float scale : new float[]{0.65F, 0.88F, 1.0F, 1.5F}) {
            Matrix3x2f pose = new Matrix3x2f().translate(19, -7).scale(scale);
            ScreenRectangle textureQuad = new ScreenRectangle(200, 80, 100, 40);
            ScreenRectangle transformed = textureQuad.transformAxisAligned(pose);
            ScreenRectangle parent = new ScreenRectangle(transformed.left() + 9, transformed.top() + 3,
                    transformed.width() - 18, transformed.height() - 6);
            CosmeticGuiElementState state = new CosmeticGuiElementState("Angel Wings", 200, 80, 300, 120,
                    1, 7, pose, parent);
            check(state.pose().equals(pose) && state.scissorArea().equals(parent),
                    "cached thumbnail keeps its menu pose and screen-space parent clip");
            check(state.bounds().equals(parent), "native layering uses the transformed, clipped card bounds");
        }
    }

    private static void clippedModelsDoNotKeepTheMenuRepainting() {
        for (float scale : new float[]{0.65F, 0.88F, 1, 1.5F}) {
            Matrix3x2f pose = new Matrix3x2f().translate(19, -7).scale(scale);
            ScreenRectangle clip = new ScreenRectangle(200, 100, 100, 100).transformAxisAligned(pose);
            check(!new CosmeticGuiElementState("Angel Wings", 210, 40, 290, 80, 1, 7, pose, clip).isVisible(),
                    "a visible card footer must not wait for its model clipped above the catalog");
            check(!new CosmeticGuiElementState("Angel Wings", 210, 201, 290, 241, 1, 7, pose, clip).isVisible(),
                    "a card at the bottom edge must not wait for its model below the catalog");
            check(new CosmeticGuiElementState("Angel Wings", 210, 80, 290, 120, 1, 7, pose, clip).isVisible(),
                    "partially clipped model previews still request their missing thumbnails");
            check(!new CosmeticGuiElementState("Angel Wings", 210, 120, 290, 160, 0, 7, pose, clip).isVisible(),
                    "fully transparent previews do not request a raster Minecraft will discard");
        }
    }

    private static void liveRasterUsesTheClipScope() throws Exception {
        ClassNode renderer = new ClassNode();
        try (InputStream input = CosmeticsThumbnailChecks.class.getResourceAsStream("CosmeticGuiElementRenderer.class")) {
            if (input == null) throw new AssertionError("Missing native thumbnail renderer bytecode");
            new ClassReader(input).accept(renderer, 0);
        }
        MethodNode prepare=renderer.methods.stream().filter(m->m.name.equals("prepare")&&m.desc.contains("CosmeticGuiElementState")).findFirst().orElseThrow();
        check(calls(prepare).contains("rasteriseUnclipped"),"live native PIP prepare isolates the caller clip");
        MethodNode scope=renderer.methods.stream().filter(m->m.name.equals("rasteriseUnclipped")).findFirst().orElseThrow();
        check(calls(scope).containsAll(List.of("getScissorStateForRenderTypeDraws","disableScissorForRenderTypeDraws","enableScissorForRenderTypeDraws")),"native scissor snapshot is restored after PIP raster");
        MethodNode tint=renderer.methods.stream().filter(m->m.name.equals("tint")).findFirst().orElseThrow();
        check(calls(tint).contains("<init>"),"native composition has a separate fade proxy");
        ClassNode proxy=new ClassNode();try(InputStream input=CosmeticsThumbnailChecks.class.getResourceAsStream("CosmeticGuiElementRenderer$1.class")){if(input==null)throw new AssertionError("Missing native tint proxy");new ClassReader(input).accept(proxy,0);}
        check(proxy.methods.stream().anyMatch(m->calls(m).containsAll(List.of("pose","scissorArea","addBlitToCurrentLayer"))),"cached PIP composition preserves parent pose and clip");
    }

    private static List<String> calls(MethodNode method) {
        List<String> names = new ArrayList<>();
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call) names.add(call.name);
        }
        return names;
    }

    private static void textureId(Object texture, Identifier value) throws Exception {
        Field id = texture.getClass().getDeclaredField("id");
        id.setAccessible(true);
        id.set(texture, value);
    }

    private record Clip(boolean enabled, int x, int y, int width, int height) {
        static Clip capture() {
            ScissorState state = RenderSystem.getScissorStateForRenderTypeDraws();
            return new Clip(state.enabled(), state.x(), state.y(), state.width(), state.height());
        }
        void restore() {
            if (enabled) RenderSystem.enableScissorForRenderTypeDraws(x, y, width, height);
            else RenderSystem.disableScissorForRenderTypeDraws();
        }
    }

    private static final class Vertices implements VertexConsumer {
        private final int height;
        private final Clip clip;
        private int count, visible;
        private float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
        private float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;

        Vertices(int height, Clip clip) { this.height = height; this.clip = clip; }
        @Override public VertexConsumer addVertex(float x, float y, float z) {
            count++;
            float framebufferY = height - y;
            if (!clip.enabled || x >= clip.x && x < clip.x + clip.width
                    && framebufferY >= clip.y && framebufferY < clip.y + clip.height) visible++;
            minX = Math.min(minX, x); minY = Math.min(minY, y);
            maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
            return this;
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setColor(int color) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
        @Override public VertexConsumer setUv3(float u,float v){return this;}
    }

    private static boolean near(float actual, float expected) { return Math.abs(actual - expected) < 0.002F; }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
