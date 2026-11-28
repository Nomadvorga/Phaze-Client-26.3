package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * A GPU buffer that is refilled every frame. Three buffers take turns, so a frame never writes into one
 * the GPU may still be drawing the previous frame from, which makes drivers wait. Render thread only;
 * uploads need no render pass to be open.
 */
public final class PhazeStreamBuffer {
    private static final int TURNS = 3;
    private static final long MIN_BYTES = 16L * 1024L;

    private final String label;
    private final @GpuBuffer.Usage int usage;
    private final GpuBuffer[] buffers = new GpuBuffer[TURNS];
    private int turn;
    /** Bytes of this frame's buffer that hold this frame's data. */
    private long filled;

    public PhazeStreamBuffer(String label, @GpuBuffer.Usage int usage) {
        this.label = label;
        this.usage = usage | GpuBuffer.USAGE_COPY_DST;
    }

    /** Starts the next frame; slices handed out before this call must not be drawn any more. */
    public void beginFrame() {
        turn = (turn + 1) % TURNS;
        filled = 0L;
    }

    /**
     * For data that grows in one block of memory during the frame: makes the frame's buffer hold bytes
     * {@code 0..used} of {@code data}, uploading only what was added since the last call, and returns it.
     *
     * @param capacity size to allocate when the buffer has to grow, at least {@code used}
     */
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

    /** After the mirrored block was cut back to {@code used} bytes: what is written there next is uploaded again. */
    public void truncate(long used) {
        filled = Math.min(filled, used);
    }

    /** Copies {@code data} behind what this frame already holds and returns where it went, 4-byte aligned. */
    public GpuBufferSlice append(ByteBuffer data) {
        int length = data.remaining();
        long offset = (filled + 3L) & ~3L;
        GpuBuffer buffer = buffers[turn];
        if (buffer == null || buffer.size() < offset + length) {
            // Earlier slices of this frame stay on the old buffer, which lives until the next frame.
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
        for (int i = 0; i < TURNS; i++) {
            if (buffers[i] != null) {
                buffers[i].close();
                buffers[i] = null;
            }
        }
        filled = 0L;
    }
}
