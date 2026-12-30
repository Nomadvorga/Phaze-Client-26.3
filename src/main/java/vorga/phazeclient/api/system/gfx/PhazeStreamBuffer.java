package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

public final class PhazeStreamBuffer {
    private static final int TURNS = 3;
    private static final long MIN_BYTES = 16L * 1024L;

    private final String label;
    private final @GpuBuffer.Usage int usage;
    private final GpuBuffer[] buffers = new GpuBuffer[TURNS];
    private int turn;
    private long filled;

    public PhazeStreamBuffer(String label, @GpuBuffer.Usage int usage) {
        this.label = label;
        this.usage = usage | GpuBuffer.USAGE_COPY_DST;
    }

    public void beginFrame() {
        turn = (turn + 1) % TURNS;
        filled = 0L;
    }

    public GpuBuffer mirror(long data, long used, long capacity) {
        GpuBuffer buffer = buffers[turn];
        if (buffer == null || buffer.size() < used) {
            buffer = replace(buffer, Math.max(used, capacity));
        }
        if (filled < used) {
            int length = (int) (used - filled);
            RenderSystem.getDevice().createCommandEncoder()
                    .writeToBuffer(buffer.slice(filled, length), MemoryUtil.memByteBuffer(data + filled, length));
            filled = used;
        }
        return buffer;
    }

    public void truncate(long used) {
        filled = Math.min(filled, used);
    }

    public GpuBufferSlice append(ByteBuffer data) {
        int length = data.remaining();
        long offset = (filled + 3L) & ~3L;
        GpuBuffer buffer = buffers[turn];
        if (buffer == null || buffer.size() < offset + length) {
            buffer = replace(buffer, Math.max(length * 2L, buffer == null ? MIN_BYTES : buffer.size() * 2L));
            offset = 0L;
        }
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(offset, length), data);
        filled = offset + length;
        return buffer.slice(offset, length);
    }

    private GpuBuffer replace(GpuBuffer old, long size) {
        if (old != null) PhazeGfx.retire(old::close);
        filled = 0L;
        return buffers[turn] = RenderSystem.getDevice().createBuffer(() -> label, usage, size);
    }

    public void close() {
        Throwable failure = null;
        filled = 0L;
        for (int i = 0; i < TURNS; i++) {
            GpuBuffer old = buffers[i];
            buffers[i] = null;
            if (old != null) failure = PhazeRelease.attempt(failure, old::close);
        }
        PhazeRelease.finish(failure);
    }
}
