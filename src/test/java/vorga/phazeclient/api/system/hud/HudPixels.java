package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.GpuFence;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;

/** Synchronous RGBA8 readback for pixel assertions on the render thread. */
public final class HudPixels {
    private HudPixels() {}

    public static void awaitGpu() {
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        try (var fence = encoder.createFence()) {
            encoder.submit();
            if (!fence.awaitCompletion(GpuFence.NO_TIMEOUT)) throw new AssertionError("GPU work did not finish");
        }
    }

    public static byte[] read(PhazeOffscreen target) {
        var device = RenderSystem.getDevice();
        var encoder = device.createCommandEncoder();
        byte[] pixels = new byte[target.width() * target.height() * 4];
        try (var buffer = device.createBuffer(() -> "HUD test pixels",
                GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, pixels.length)) {
            encoder.copyTextureToBuffer(target.colorView().texture(), buffer, 0L, () -> {}, 0);
            try (var fence = encoder.createFence()) {
                encoder.submit();
                if (!fence.awaitCompletion(GpuFence.NO_TIMEOUT)) throw new AssertionError("HUD readback failed");
            }
            try (var view = buffer.map(true, false)) {
                view.data().get(pixels);
            }
        }
        return pixels;
    }
}
