package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import static vorga.phazeclient.api.system.hud.HudPixels.read;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import org.lwjgl.system.MemoryUtil;

/** GPU pixel reference for cropped, fractional, premultiplied editor-cache composition. */
public final class HudCachedReplayClientTest implements FabricClientGameTest {
    private static int checks;

    @Override
    public void runTest(ClientGameTestContext context) {
        checks = 0;
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(client -> {
            int width = client.getWindow().getWidth(), height = client.getWindow().getHeight();
            HudBuffer source = new HudBuffer(FilterMode.LINEAR), neighbour = new HudBuffer();
            try (Render2DState original = Render2DState.capture()) {
                PhazeOffscreen target = new PhazeOffscreen("HUD replay test");
                target.resize(width, height);
                try {
                    PhazeOffscreen pixels;
                    try (HudCapture capture = source.openCapture()) {
                        check(capture != null, "isolated cache capture ready");
                        pixels = PhazeOffscreen.capturing();
                        check(pixels != null && pixels.isCapturing(), "isolated recording has its own target");
                        capture.commit();
                    }
                    try (HudCapture capture = neighbour.openCapture()) {
                        check(capture != null, "ordinary neighbour capture ready");
                        check(filter(neighbour) == FilterMode.NEAREST, "ordinary HUD textures remain nearest");
                        capture.commit();
                    }
                    var data = MemoryUtil.memCalloc(width * height * 4);
                    try {
                        rect(data, width, height, 32, 48, 16, 12, 0xFF0000FF);
                        rect(data, width, height, 48, 48, 16, 12, 0x0000FFFF);
                        rect(data, width, height, 32, 60, 16, 12, 0x00FF00FF);
                        rect(data, width, height, 48, 60, 16, 12, 0x80400080);
                        rect(data, width, height, 220, 24, 12, 12, 0xFF00FFFF);
                        RenderSystem.getDevice().createCommandEncoder().writeToTexture(pixels.colorView().texture(), data, 0, 0, 0, 0, width, height);
                    } finally { MemoryUtil.memFree(data); }
                    byte[] reference = read(pixels);
                    check(sample(reference, width, height, 32, 48, 0) == 255, "source upload is visible");
                    HudCachedTransform transform = HudCachedTransform.capture(32, 48, 32, 24, 2, 4, width, height);
                    check(filter(source) == FilterMode.LINEAR, "only the isolated editor texture is linear");
                    for (float[] live : new float[][]{{143, 91, 2}, {153.25F, 93.25F, 3}, {210.125F, 141.375F, 1.5F}}) {
                        RenderSystem.getModelViewStack().identity().translate(3, 5, 7);
                        RenderSafetyClientTest.Snapshot state = RenderSafetyClientTest.Snapshot.read();
                        target.beginCapture();
                        try {
                            check(source.drawCached(transform, live[0], live[1], live[2]), "transformed replay submitted");
                        } finally { target.endCapture(true); }
                        state.assertCurrent("transformed replay");
                        check(filter(neighbour) == FilterMode.NEAREST, "replay preserves unrelated filtering");
                        compare(read(target), reference, width, height, transform, live);
                    }
                    check(filter(source) == FilterMode.LINEAR, "replay does not mutate its own allocation policy");
                } finally {
                    source.cleanup();
                    neighbour.cleanup();
                    target.close();
                }
            }
        });
        System.out.println("HUD transformed replay GPU checks passed: " + checks);
    }

    private static void rect(java.nio.ByteBuffer data, int width, int height, int x, int y, int w, int h, int rgba) {
        for (int row = y; row < y + h; row++) for (int col = x; col < x + w; col++) {
            int p = ((height - 1 - row) * width + col) * 4;
            for (int c = 0; c < 4; c++) data.put(p + c, (byte) (rgba >>> (24 - 8 * c)));
        }
    }

    private static FilterMode filter(HudBuffer buffer) {
        try {
            var method = HudBuffer.class.getDeclaredMethod("sampler");
            method.setAccessible(true);
            var sampler = (com.mojang.renderpearl.api.textures.GpuSampler) method.invoke(buffer);
            check(sampler.getMinFilter() == sampler.getMagFilter(), "minification and magnification agree");
            return sampler.getMagFilter();
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static void compare(byte[] actual, byte[] source, int width, int height, HudCachedTransform captured, float[] live) {
        float ratio = live[2] / captured.scale();
        float left = captured.mapX(captured.left(), live[0], live[2]);
        float right = captured.mapX(captured.right(), live[0], live[2]);
        float top = captured.mapY(captured.top(), live[1], live[2]);
        float bottom = captured.mapY(captured.bottom(), live[1], live[2]);
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            boolean inside = x + 0.5F >= left && x + 0.5F < right && y + 0.5F >= top && y + 0.5F < bottom;
            float sx = captured.x() + (x + 0.5F - live[0]) / ratio - 0.5F;
            float sy = captured.y() + (y + 0.5F - live[1]) / ratio - 0.5F;
            int ix = (int) Math.floor(sx), iy = (int) Math.floor(sy);
            float fx = sx - ix, fy = sy - iy;
            for (int channel = 0; channel < 4; channel++) {
                float expected = 0;
                if (inside) {
                    expected = sample(source, width, height, ix, iy, channel) * (1 - fx) * (1 - fy)
                            + sample(source, width, height, ix + 1, iy, channel) * fx * (1 - fy)
                            + sample(source, width, height, ix, iy + 1, channel) * (1 - fx) * fy
                            + sample(source, width, height, ix + 1, iy + 1, channel) * fx * fy;
                }
                int value = sample(actual, width, height, x, y, channel);
                checks++;
                if (Math.abs(value - expected) > 2) {
                    throw new AssertionError("bilinear/crop/premultiplied mismatch at " + x + "," + y + "/" + channel
                            + ": " + value + " vs " + expected);
                }
            }
        }
    }

    private static int sample(byte[] pixels, int width, int height, int x, int y, int channel) {
        x = Math.clamp(x, 0, width - 1);
        y = Math.clamp(y, 0, height - 1);
        return pixels[((height - 1 - y) * width + x) * 4 + channel] & 255;
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
