package vorga.phazeclient.implement.chunkanimator;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.BitSet;

public final class SodiumSectionAnimBuffer {
    public static final String UNIFORM = "u_PhazeChunkAnim";
    public static final BindGroupLayout LAYOUT = BindGroupLayout.builder()
            .withUniform(UNIFORM, UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT)
            .build();

    public static final int SECTIONS_PER_REGION = 256;
    private static final int ROW_BYTES = SECTIONS_PER_REGION * Float.BYTES;
    private static final int INITIAL_REGIONS = 64;
    private static final int USAGE = GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST;
    private static final float[] ZERO_ROW = new float[SECTIONS_PER_REGION];

    private static ByteBuffer mirror;
    private static FloatBuffer floats;
    private static int regions;
    private static GpuBuffer buffer;
    private static boolean stale;
    private static final BitSet animating = new BitSet();
    private static int dirtyMin = Integer.MAX_VALUE;
    private static int dirtyMax = -1;

    private SodiumSectionAnimBuffer() {
    }

    public static GpuBuffer buffer() {
        if (buffer == null) {
            ensureRegions(INITIAL_REGIONS);
            buffer = RenderSystem.getDevice().createBuffer(() -> "Phaze section animation", USAGE, mirror.slice(0, mirror.capacity()));
            stale = false;
        }
        return buffer;
    }

    public static void close() {
        GpuBuffer previous = buffer;
        buffer = null;
        mirror = null;
        floats = null;
        regions = 0;
        stale = false;
        animating.clear();
        dirtyMin = Integer.MAX_VALUE;
        dirtyMax = -1;
        if (previous != null) {
            previous.close();
        }
    }

    public static void setRow(int regionId, float[] values) {
        if (regionId < 0) {
            return;
        }
        if (values == null) {
            if (!animating.get(regionId)) {
                return;
            }
            animating.clear(regionId);
            values = ZERO_ROW;
        } else {
            ensureRegions(regionId + 1);
            animating.set(regionId);
        }
        floats.put(regionId * SECTIONS_PER_REGION, values, 0, SECTIONS_PER_REGION);
        dirtyMin = Math.min(dirtyMin, regionId);
        dirtyMax = Math.max(dirtyMax, regionId);
    }

    public static void clear() {
        for (int id = animating.nextSetBit(0); id >= 0; id = animating.nextSetBit(id + 1)) {
            floats.put(id * SECTIONS_PER_REGION, ZERO_ROW, 0, SECTIONS_PER_REGION);
            dirtyMin = Math.min(dirtyMin, id);
            dirtyMax = Math.max(dirtyMax, id);
        }
        animating.clear();
    }

    public static void flush() {
        if (dirtyMax < 0) {
            return;
        }
        if (stale && buffer != null) {
            buffer.close();
            buffer = null;
        }
        if (buffer == null) {
            buffer();
        } else {
            long offset = (long) dirtyMin * ROW_BYTES;
            int length = (dirtyMax - dirtyMin + 1) * ROW_BYTES;
            RenderSystem.getDevice().createCommandEncoder()
                    .writeToBuffer(buffer.slice(offset, length), mirror.slice((int) offset, length));
        }
        dirtyMin = Integer.MAX_VALUE;
        dirtyMax = -1;
    }

    private static void ensureRegions(int needed) {
        if (needed <= regions) {
            return;
        }
        int grown = Math.max(needed, Math.max(INITIAL_REGIONS, regions * 2));
        ByteBuffer larger = allocate(grown);
        if (mirror != null) {
            larger.put(0, mirror, 0, mirror.capacity());
        }
        mirror = larger;
        floats = larger.asFloatBuffer();
        regions = grown;
        stale = true;
    }

    private static ByteBuffer allocate(int regionCount) {
        return ByteBuffer.allocateDirect(regionCount * ROW_BYTES).order(ByteOrder.nativeOrder());
    }
}
