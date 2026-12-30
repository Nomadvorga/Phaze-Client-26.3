package vorga.phazeclient.testsupport;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazeGui;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;
import vorga.phazeclient.api.system.gfx.PhazeUniforms;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

/** Native RenderPearl test IO. Raw RGBA has a lower-left origin, matching the screenshot readback API. */
public final class ClientGpu {
    private ClientGpu() {}

    public static PhazeOffscreen framebuffer(String name, int width, int height, boolean depth) {
        PhazeOffscreen result = new PhazeOffscreen(name, depth);
        result.resize(Math.max(1, width), Math.max(1, height));
        return result;
    }
    public static PhazeGraphics context(Minecraft client) {
        GuiRenderState extracting = PhazeGui.extractingState();
        if (extracting != null) return PhazeGraphics.of(new GuiGraphicsExtractor(client, extracting, 0, 0));
        GuiRenderState state = new GuiRenderState();
        return PhazeGraphics.standalone(new GuiGraphicsExtractor(client, state, 0, 0), state,
                () -> NativeGuiRendererFactory.create(client, state));
    }
    public static PhazeGraphics gameContext(Minecraft client) {
        return context(client);
    }
    public static Matrix4f orthoYUp(float width, float height) {
        return new Matrix4f().setOrtho(0, width, 0, height, 1000, -1000,
                RenderSystem.getDevice().getDeviceInfo().isZZeroToOne());
    }
    public static Matrix4f orthoYDown(float width, float height) {
        return PhazeOffscreen.ortho(width, height, -1000, 1000);
    }
    public static void useOrtho(Matrix4f matrix, boolean yDown) {
        RenderSystem.setProjectionMatrix(PhazeUniforms.write(matrix.get(new float[16])), ProjectionType.ORTHOGRAPHIC);
    }
    public static void clear(PhazeOffscreen target, int argb) {
        clear(Objects.requireNonNull(target.colorView(), "Incomplete offscreen target").texture(), argb);
    }
    public static void clear(RenderTarget target, int argb) {
        clear(Objects.requireNonNull(target.getColorTexture(), "Incomplete render target"), argb);
    }
    private static void clear(GpuTexture texture, int argb) {
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.clearColorTexture(texture, new Vector4f(((argb >>> 16) & 255) / 255F,
                ((argb >>> 8) & 255) / 255F, (argb & 255) / 255F, (argb >>> 24) / 255F));
        encoder.submit();
    }
    public static byte[] readRgba(PhazeOffscreen target) {
        return readRgba(Objects.requireNonNull(target.colorView(), "Incomplete offscreen target").texture());
    }
    public static byte[] readRgba(RenderTarget target) {
        return readRgba(Objects.requireNonNull(target.getColorTexture(), "Incomplete render target"));
    }
    private static byte[] readRgba(GpuTexture texture) {
        if (texture.getFormat().blockSize() != 4) throw new AssertionError("Readback requires four-byte color pixels");
        int bytes = Math.multiplyExact(Math.multiplyExact(texture.getWidth(0), texture.getHeight(0)), 4);
        AtomicReference<byte[]> pixels = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try (GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Phaze test readback",
                GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, bytes)) {
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            encoder.copyTextureToBuffer(texture, buffer, 0L, () -> {
                try (var mapped = buffer.map(true, false)) {
                    byte[] copy = new byte[bytes];
                    mapped.data().get(copy);
                    pixels.set(copy);
                } catch (Throwable error) {
                    failure.set(error);
                }
            }, 0);
            encoder.submit();
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (pixels.get() == null && failure.get() == null && System.nanoTime() < deadline) {
                RenderSystem.executePendingTasks();
                LockSupport.parkNanos(100_000L);
            }
            if (failure.get() != null) throw new AssertionError("Native GPU readback failed", failure.get());
            byte[] result = pixels.get();
            if (result == null) throw new AssertionError("GPU readback fence did not complete within two seconds");
            return result;
        }
    }
    public static NativeImage screenshot(PhazeOffscreen target) {
        return screenshot(readRgba(target), target.width(), target.height());
    }
    public static NativeImage screenshot(RenderTarget target) {
        return screenshot(readRgba(target), target.width, target.height);
    }
    private static NativeImage screenshot(byte[] rgba, int width, int height) {
        NativeImage image = new NativeImage(width, height, false);
        try {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int i = (y * width + x) * 4;
                    int argb = ((rgba[i + 3] & 255) << 24) | ((rgba[i] & 255) << 16)
                            | ((rgba[i + 1] & 255) << 8) | (rgba[i + 2] & 255);
                    image.setPixel(x, height - 1 - y, argb);
                }
            }
            return image;
        } catch (RuntimeException | Error failure) {
            image.close();
            throw failure;
        }
    }
    public static void uploadRgba(PhazeOffscreen target, byte[] rgbaBottomUp) {
        int bytes = Math.multiplyExact(Math.multiplyExact(target.width(), target.height()), 4);
        if (rgbaBottomUp.length != bytes) throw new AssertionError("RGBA upload size does not match target");
        ByteBuffer data = MemoryUtil.memAlloc(bytes);
        try {
            data.put(rgbaBottomUp).flip();
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            encoder.writeToTexture(Objects.requireNonNull(target.colorView()).texture(), data,
                    0, 0, 0, 0, target.width(), target.height());
            encoder.submit();
        } finally { MemoryUtil.memFree(data); }
    }
    public static void fillRect(PhazeOffscreen target, int x, int y, int width, int height,
                                float red, float green, float blue, float alpha) {
        byte[] data = readRgba(target);
        for (int row = 0; row < height; row++) {
            int py = target.height() - y - height + row;
            if (py < 0 || py >= target.height()) continue;
            for (int col = 0; col < width; col++) {
                int px = x + col;
                if (px < 0 || px >= target.width()) continue;
                int i = (py * target.width() + px) * 4;
                data[i] = (byte) Math.round(red * 255);
                data[i + 1] = (byte) Math.round(green * 255);
                data[i + 2] = (byte) Math.round(blue * 255);
                data[i + 3] = (byte) Math.round(alpha * 255);
            }
        }
        uploadRgba(target, data);
    }

    /** Native reference shader submission independent of Blur's cache, scheduling and panel geometry. */
    public static void drawBlurComposite(Matrix4f matrix, float x, float y, float width, float height, int argb,
                                         GpuTextureView blurred, GpuTextureView previous,
                                         float sizeX, float sizeY, Vector4f radius, float smoothness,
                                         float blurRadius, int blurMode, Vector4f tint, float frameMix,
                                         boolean rectMask, float maskPadX, float maskPadY,
                                         float screenWidth, float screenHeight) {
        float[] params = new float[34];
        params[0] = radius.x; params[1] = radius.y; params[2] = radius.z; params[3] = radius.w;
        params[4] = tint.x; params[5] = tint.y; params[6] = tint.z; params[7] = tint.w;
        params[8] = ((argb >>> 16) & 255) / 255F; params[9] = ((argb >>> 8) & 255) / 255F;
        params[10] = (argb & 255) / 255F; params[11] = (argb >>> 24) / 255F;
        params[12] = sizeX; params[13] = sizeY; params[14] = maskPadX; params[15] = maskPadY;
        params[16] = screenWidth; params[17] = screenHeight;
        params[18] = smoothness; params[19] = blurRadius; params[20] = previous == null ? 1 : frameMix;
        params[21] = Float.intBitsToFloat(blurMode); params[22] = Float.intBitsToFloat(rectMask ? 1 : 0);
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        PhazeQuad.submit(PhazePipelines.BLUR_MASK, new Matrix4f(matrix), x, y, width, height,
                params, blurred, sampler, previous == null ? blurred : previous, sampler);
    }
}
