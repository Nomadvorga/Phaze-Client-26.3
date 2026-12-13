package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;
import org.joml.Vector4f;
import static vorga.phazeclient.api.system.hud.HudPixels.read;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.hud.HudPixels;
import org.lwjgl.system.MemoryUtil;
import vorga.phazeclient.api.system.shape.implement.Blur;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.Locale;

/** Real shader/FBO checks on deterministic images, without a world, network actions or user configs. */
public final class HudBlurClientTest implements FabricClientGameTest {
    private int checks;
    private int largestDifference;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        try {
            context.runOnClient(client -> {
                try (Render2DState state = Render2DState.capture()) {
                    for (int[] size : new int[][]{{320, 180}, {321, 181}, {127, 73}}) testSize(size[0], size[1]);
                    roundedEdges(client);
                    if (Boolean.getBoolean("phaze.hudBlur.benchmark")) benchmarkSubmissions();
                }
            });
        } catch (Exception failure) {
            throw new AssertionError("HUD blur GPU regression", failure);
        }
        System.out.println("HUD blur GPU checks passed: " + checks + "; max channel difference: " + largestDifference);
    }

    private void testSize(int width, int height) throws Exception {
        Blur blur = new Blur();
        PhazeOffscreen input = framebuffer(width, height);
        PhazeOffscreen half = framebuffer(width / 2, height / 2);
        PhazeOffscreen quarterA = framebuffer(width / 4, height / 4);
        PhazeOffscreen quarterB = framebuffer(width / 4, height / 4);
        PhazeOffscreen reference = framebuffer(width / 2, height / 2);
        PhazeOffscreen result = framebuffer(width / 2, height / 2);
        PhazeOffscreen fine = framebuffer(width, height);
        PhazeOffscreen maskReference = framebuffer(width, height);
        PhazeOffscreen maskResult = framebuffer(width, height);
        set(blur, "input", input); set(blur, "hudHalfInput", half);
        set(blur, "quarterA", quarterA); set(blur, "quarterB", quarterB);
        Class<?> rectType = Class.forName(Blur.class.getName() + "$BlurRegion");
        Constructor<?> rect = rectType.getDeclaredConstructor(int.class, int.class, int.class, int.class);
        rect.setAccessible(true);
        Method passes = method("runHudKawasePasses", PhazeOffscreen.class, float.class, List.class);
        Method finePass = method("runDualKawasePass", PhazeOffscreen.class, PhazeOffscreen.class,
                float.class, boolean.class, rectType);
        Object whole = rect.newInstance(0, 0, width, height);
        List<HudBlurPlanner.Rect> regions = List.of(new HudBlurPlanner.Rect(0, 0, 11, 9),
                new HudBlurPlanner.Rect(width - 13, height - 11, 13, 11),
                new HudBlurPlanner.Rect(width / 2, height / 2, 7, 5),
                new HudBlurPlanner.Rect(width / 2 + 3, height / 2 + 1, 12, 7));
        List<Object> requested = new ArrayList<>();
        for (HudBlurPlanner.Rect region : regions) requested.add(rect.newInstance(region.x(), region.y(), region.width(), region.height()));
        try {
            for (int revision = 1; revision <= 2; revision++) {
                pattern(input, revision);
                set(blur, "hudInputRevision", (long) revision);
                method("ensureHudHalfInput").invoke(blur);
                for (float radius : new float[]{8.01F, 12.0F, 16.0F, 16.01F, 24.0F}) {
                    passes.invoke(blur, reference, radius, List.of(whole));
                    byte[] expected = read(reference);
                    check((expected[3] & 255) == 255, "Kawase pipeline wrote opaque pixels");
                    poison(quarterA); poison(quarterB); poison(result);
                    passes.invoke(blur, result, radius, requested);
                    byte[] actual = read(result);
                    for (HudBlurPlanner.Rect region : regions) {
                        compare(expected, actual, result.width(),
                                HudBlurPlanner.scale(region, width, height, result.width(), result.height()), 1,
                                "grouped blur equals full-image kernel at radius " + radius);
                    }
                    // Screen UVs must work for both even and odd sizes with direct half-resolution sampling.
                    mask(result, maskResult, width, height, 0, 0.0F);
                    mask(reference, maskReference, width, height, 0, 0.0F);
                    byte[] fullExpected = read(maskReference), fullActual = read(maskResult);
                    for (HudBlurPlanner.Rect region : regions) compare(fullExpected, fullActual, width, region, 1, "half-mask UV alignment");
                }
                for (float radius : new float[]{0.001F, 0.5F, 2.0F, 4.0F, 8.0F}) {
                    finePass.invoke(blur, input, fine, radius / 8.0F, true, whole);
                    mask(fine, maskReference, width, height, 0, 0.0F);
                    mask(input, maskResult, width, height, 4, radius / 8.0F);
                    compare(read(maskReference), read(maskResult), width, new HudBlurPlanner.Rect(0, 0, width, height), 1,
                            "bounded fine filter equals its five-tap reference");
                }
                // Both algorithm boundaries must converge to the same image from either side.
                passes.invoke(blur, reference, 8.001F, List.of(whole));
                mask(input, maskReference, width, height, 4, 1.0F);
                mask(reference, input, maskResult, width, height, 5, 8.001F);
                compare(read(maskReference), read(maskResult), width, new HudBlurPlanner.Rect(0, 0, width, height), 1,
                        "fine/strong transition starts continuously");
                passes.invoke(blur, reference, 11.999F, List.of(whole));
                mask(reference, maskReference, width, height, 0, 0.0F);
                mask(reference, input, maskResult, width, height, 5, 11.999F);
                compare(read(maskReference), read(maskResult), width, new HudBlurPlanner.Rect(0, 0, width, height), 1,
                        "fine/strong transition ends continuously");
                passes.invoke(blur, reference, 16.0F, List.of(whole));
                passes.invoke(blur, result, 16.001F, List.of(whole));
                compare(read(reference), read(result), half.width(),
                        new HudBlurPlanner.Rect(0, 0, half.width(), half.height()), 1,
                        "additional quarter pass starts continuously");
            }
            HudBlurPlanner planner = (HudBlurPlanner) field("hudBlurPlanner").get(blur);
            planner.beginFrame();
            for (HudBlurPlanner.Rect region : regions) planner.remember(24.0F, region);
            planner.endFrame();
            set(blur, "hudGroupsPrepared", false);
            method("prepareHudBlurGroups").invoke(blur);
            Object[] slots = (Object[]) field("hudBlurSlots").get(blur);
            int allocated = 0;
            PhazeOffscreen groupTarget = null;
            for (Object slot : slots) if (slot != null) {
                allocated++;
                Field target = slot.getClass().getDeclaredField("framebuffer"); target.setAccessible(true);
                PhazeOffscreen framebuffer = (PhazeOffscreen) target.get(slot);
                groupTarget = framebuffer;
                check(framebuffer.width() == half.width() && framebuffer.height() == half.height(),
                        "HUD cache slots are half resolution");
            }
            check(allocated == 1, "same-radius overlapping HUD group shares one slot");
            passes.invoke(blur, reference, 24.0F, List.of(whole));
            byte[] expectedGroup = read(reference), actualGroup = read(groupTarget);
            Method prepared = method("applyOptimizedHudKawaseBlur", net.minecraft.client.Minecraft.class, float.class, rectType);
            for (int i = 0; i < regions.size(); i++) {
                check(prepared.invoke(blur, net.minecraft.client.Minecraft.getInstance(), 24.0F, requested.get(i)) == groupTarget,
                        "live masks hit the preprepared group rather than repeating filters");
                compare(expectedGroup, actualGroup, half.width(),
                        HudBlurPlanner.scale(regions.get(i), width, height, half.width(), half.height()), 1,
                        "history preparation equals current world image");
            }
            HudBlurPlanner.Rect moved = new HudBlurPlanner.Rect(width / 2 - 5, height / 2 + 6, 15, 8);
            Object movedRegion = rect.newInstance(moved.x(), moved.y(), moved.width(), moved.height());
            PhazeOffscreen movedTarget = (PhazeOffscreen) prepared.invoke(blur, net.minecraft.client.Minecraft.getInstance(), 24.0F, movedRegion);
            compare(expectedGroup, read(movedTarget), half.width(),
                    HudBlurPlanner.scale(moved, width, height, half.width(), half.height()), 1,
                    "moving HUD gets a freshly computed fallback, not historical pixels");
            check(!groupTarget.colorView().isClosed(), "grouped texture remains valid through fallback");
        } finally {
            // Blur owns the injected input/half/quarter buffers and any lazily allocated slots.
            blur.cleanup();
            for (PhazeOffscreen framebuffer : new PhazeOffscreen[]{reference, result, fine, maskReference, maskResult}) framebuffer.close();
        }
    }

    private void roundedEdges(net.minecraft.client.Minecraft client) throws Exception {
        PhazeOffscreen target = framebuffer(256, 192), source = framebuffer(256, 192);

        String[] directions = {"Left to Right", "Right to Left", "Top to Bottom", "Bottom to Top", "Diagonal Down", "Diagonal Up", "Pulse"};
        try {
            RenderSystem.getDevice().createCommandEncoder().clearColorTexture(source.colorView().texture(), new Vector4f(1));
            for (float scale : new float[]{1, 1.5F, 3, 4}) {
                float x = 14.25F, y = 12.375F, w = 40 * scale, h = 28 * scale, r = 8 * scale;
                byte[] geometry = null;
                for (boolean animated : new boolean[]{false, true}) for (String direction : directions) {
                    var draw = PhazeGraphics.of(new GuiGraphicsExtractor(client, new GuiRenderState(), 0, 0));
                    float guiScale = (float) client.getWindow().getGuiScale();
                    target.beginCapture(PhazeOffscreen.ortho(256 / guiScale, 192 / guiScale, -1000, 1000), new Matrix4f());
                    draw.pose().scale(scale / guiScale, scale / guiScale, 1);
                    HudBackgroundGeometryRenderer.roundedGradient(draw, x / scale, y / scale, (x + w) / scale, (y + h) / scale,
                            0xFFFFFFFF, 0xFF2060A0, direction, 0.37F, animated, 8);
                    target.endCapture(true);
                    byte[] pixels = read(target);
                    for (int py = 0; py < 192; py++) for (int px = 0; px < 256; px++) {
                        float qx = Math.abs(px + 0.5F - x - w / 2) - w / 2 + r;
                        float qy = Math.abs((192 - py - 0.5F) - y - h / 2) - h / 2 + r;
                        float d = Math.min(Math.max(qx, qy), 0) + (float) Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) - r;
                        float expected = Math.max(0, Math.min(1, 0.5F - d));
                        int alpha = pixels[(py * 256 + px) * 4 + 3] & 255;
                        check(Math.abs(alpha / 255.0F - expected) <= 0.17F,
                                "rounded contour coverage " + scale + " " + direction + " at " + px + "," + py + " alpha=" + alpha + " expected=" + expected);
                        if (geometry != null) check(alpha == (geometry[(py * 256 + px) * 4 + 3] & 255), "gradient/animation preserves contour alpha");
                    }
                    if (geometry == null) geometry = pixels;
                }
                byte[] previous = null;
                float guiScale = (float) client.getWindow().getGuiScale();
                target.beginCapture(PhazeOffscreen.ortho(256 / guiScale, 192 / guiScale, -1000, 1000), new Matrix4f());
                var solid = PhazeGraphics.of(new GuiGraphicsExtractor(client, new GuiRenderState(), 0, 0));
                solid.pose().scale(scale / guiScale, scale / guiScale, 1);
                HudBackgroundGeometryRenderer.solidRounded(solid, x / scale, y / scale, 40, 28, -1, 8);
                target.endCapture(true);
                byte[] solidPixels = read(target);
                for (int i = 3; i < solidPixels.length; i += 4) check(solidPixels[i] == geometry[i], "solid and gradient have identical rounding");
                for (int mode : new int[]{0, 4, 5}) for (float strength : new float[]{0.001F, 1, 24}) {
                    drawMask(source, source, target, x, y, w, h, r, mode, strength);
                    byte[] pixels = read(target);
                    for (int i = 3; i < pixels.length; i += 4) {
                        check(Math.abs((pixels[i] & 255) - (geometry[i] & 255)) <= 48, "blur/gradient contour alignment");
                        if (previous != null) check(pixels[i] == previous[i], "blur strength/mode cannot change rounding");
                    }
                    previous = pixels;
                }
            }
            System.out.println("Rounded HUD GPU coverage passed: solid/7 gradients/animation, scales 1/1.5/3/4, 3 blur modes and strengths");
        } finally { target.close(); source.close(); }
    }

    private static void mask(PhazeOffscreen source, PhazeOffscreen target, int width, int height, int mode, float radius) throws Exception {
        mask(source, source, target, width, height, mode, radius);
    }

    private static void mask(PhazeOffscreen source, PhazeOffscreen original, PhazeOffscreen target, int width, int height, int mode, float radius) throws Exception {
        drawMask(source, original, target, 0, 0, width, height, 0, mode, radius);
    }

    private static void drawMask(PhazeOffscreen source, PhazeOffscreen original, PhazeOffscreen target,
                                 float x, float y, float w, float h, float corner, int mode, float radius) throws Exception {
        var params = (float[]) method("maskParams", float.class, float.class, Vector4f.class, float.class,
                float.class, int.class, int.class, float.class, float.class).invoke(null, w, h, new Vector4f(corner),
                0.001F, radius, mode, 0, (float) target.width(), (float) target.height());
        Arrays.fill(params, 8, 12, 1.0F);
        float pad = corner > 0 ? 0.5F : 0;
        params[14] = params[15] = pad;
        var linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        target.beginCapture(PhazeOffscreen.ortho(target.width(), target.height(), -1000, 1000), new Matrix4f());
        try {
            PhazeQuad.submit(PhazePipelines.BLUR_MASK, new Matrix4f(), x - pad, y - pad, w + 2 * pad, h + 2 * pad,
                    params, source.colorView(), linear, original.colorView(), linear);
        } finally { target.endCapture(true); }
    }

    private void benchmarkSubmissions() throws Exception {
        Blur blur = new Blur();
        PhazeOffscreen input = framebuffer(1920, 1080), half = framebuffer(960, 540);
        PhazeOffscreen quarterA = framebuffer(480, 270), quarterB = framebuffer(480, 270);
        PhazeOffscreen halfB = framebuffer(960, 540), oldOutput = framebuffer(1920, 1080), newOutput = framebuffer(960, 540);
        set(blur, "input", input); set(blur, "hudHalfInput", half);
        set(blur, "quarterA", quarterA); set(blur, "quarterB", quarterB); set(blur, "halfB", halfB);
        Class<?> rectType = Class.forName(Blur.class.getName() + "$BlurRegion");
        Constructor<?> rect = rectType.getDeclaredConstructor(int.class, int.class, int.class, int.class); rect.setAccessible(true);
        List<Object> regions = new ArrayList<>();
        for (int i = 0; i < 17; i++) regions.add(rect.newInstance(60 + i % 5 * 350, 60 + i / 5 * 230, 250, 150));
        Method pass = method("runDualKawasePass", PhazeOffscreen.class, PhazeOffscreen.class, float.class, boolean.class, rectType);
        Method blit = method("blitColorRegion", PhazeOffscreen.class, PhazeOffscreen.class, rectType, FilterMode.class);
        Method grouped = method("runHudKawasePasses", PhazeOffscreen.class, float.class, List.class);
        int samples = 24, repeats = 8;
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        double[][] cpu = new double[2][samples], gpu = new double[2][samples];
        try (var queries = RenderSystem.getDevice().createTimestampQueryPool(samples * 4)) {
            pattern(input, 1); set(blur, "hudInputRevision", 1L); method("ensureHudHalfInput").invoke(blur);
            for (int warm = 0; warm < 40; warm++) {
                submitBaseline(blur, pass, blit, half, quarterA, quarterB, halfB, oldOutput, regions);
                try (Render2DState state = Render2DState.capture()) {
                    grouped.invoke(blur, newOutput, 24.0F, regions);
                }
            }
            for (int sample = 0; sample < samples; sample++) {
                for (int order = 0; order < 2; order++) {
                    int variant = (sample + order) % 2;
                    int query = (sample * 2 + variant) * 2;
                    encoder.writeTimestamp(queries, query);
                    long start = System.nanoTime();
                    for (int repeat = 0; repeat < repeats; repeat++) {
                        if (variant == 0) submitBaseline(blur, pass, blit, half, quarterA, quarterB, halfB, oldOutput, regions);
                        else try (Render2DState state = Render2DState.capture()) {
                            grouped.invoke(blur, newOutput, 24.0F, regions);
                        }
                    }
                    cpu[variant][sample] = (System.nanoTime() - start) / (double) repeats / 1_000_000;
                    encoder.writeTimestamp(queries, query + 1);
                }
            }
            HudPixels.awaitGpu();
            for (int sample = 0; sample < samples; sample++) for (int variant = 0; variant < 2; variant++) {
                int query = (sample * 2 + variant) * 2;
                gpu[variant][sample] = (queries.getValue(query + 1).orElseThrow() - queries.getValue(query).orElseThrow())
                        / (double) repeats / 1_000_000;
            }
            System.out.printf(Locale.ROOT, "HUD blur synthetic prepass A/B (1920x1080, 17 regions, radius 24, %s): "
                            + "CPU median %.4f -> %.4f ms; GPU elapsed median %.4f -> %.4f ms; filter draws 68 -> 4%n",
                    RenderSystem.getDevice().getDeviceInfo(), median(cpu[0]), median(cpu[1]), median(gpu[0]), median(gpu[1]));
        } finally {
            blur.cleanup(); oldOutput.close(); newOutput.close();
        }
    }

    private static void submitBaseline(Blur blur, Method pass, Method blit, PhazeOffscreen half, PhazeOffscreen quarterA,
            PhazeOffscreen quarterB, PhazeOffscreen halfB, PhazeOffscreen output, List<Object> regions) throws Exception {
        for (Object region : regions) try (Render2DState state = Render2DState.capture()) {
            pass.invoke(blur, half, quarterA, 24.0F * 0.14F, true, region);
            pass.invoke(blur, quarterA, quarterB, 24.0F * 0.18F, true, region);
            pass.invoke(blur, quarterB, quarterA, 24.0F * (0.18F + 0.025F + 0.015F), true, region);
            pass.invoke(blur, quarterA, halfB, 24.0F * 0.10F, false, region);
            blit.invoke(blur, halfB, output, region, FilterMode.LINEAR);
        }
    }

    private static double median(double[] values) {
        double[] sorted = values.clone(); Arrays.sort(sorted); return (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2;
    }

    private static PhazeOffscreen framebuffer(int width, int height) {
        PhazeOffscreen framebuffer = new PhazeOffscreen("HUD blur test", false);
        framebuffer.resize(Math.max(1, width), Math.max(1, height));
        return framebuffer;
    }

    private static void pattern(PhazeOffscreen target, int revision) {
        ByteBuffer pixels = MemoryUtil.memAlloc(target.width() * target.height() * 4);
        try {
            for (int y = 0; y < target.height(); y++) for (int x = 0; x < target.width(); x++) {
                pixels.put((byte) ((x * 13 + y * 7 + revision * 47) & 255));
                pixels.put((byte) (((x / 3 + y / 5 + revision) & 1) * 255));
                pixels.put((byte) ((y * 23 + revision * 71) & 255)); pixels.put((byte) 255);
            }
            pixels.flip();
            RenderSystem.getDevice().createCommandEncoder().writeToTexture(target.colorView().texture(), pixels,
                    0, 0, 0, 0, target.width(), target.height());
        } finally { MemoryUtil.memFree(pixels); }
    }

    private static void poison(PhazeOffscreen target) {
        RenderSystem.getDevice().createCommandEncoder().clearColorTexture(target.colorView().texture(), new Vector4f(1, 0, 1, 1));
    }

    private void compare(byte[] expected, byte[] actual, int width, HudBlurPlanner.Rect rect, int tolerance, String label) {
        for (int y = rect.y(); y < rect.y() + rect.height(); y++) for (int x = rect.x(); x < rect.x() + rect.width(); x++) {
            for (int channel = 0; channel < 4; channel++) {
                int index = (y * width + x) * 4 + channel;
                int difference = Math.abs((expected[index] & 255) - (actual[index] & 255));
                largestDifference = Math.max(largestDifference, difference);
                check(difference <= tolerance, label + " at " + x + "," + y + ": " + difference);
            }
        }
    }

    private void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
    private static Field field(String name) throws Exception { Field field = Blur.class.getDeclaredField(name); field.setAccessible(true); return field; }
    private static void set(Blur blur, String name, Object value) throws Exception { field(name).set(blur, value); }
    private static Method method(String name, Class<?>... parameters) throws Exception {
        Method method = Blur.class.getDeclaredMethod(name, parameters); method.setAccessible(true); return method;
    }
}
