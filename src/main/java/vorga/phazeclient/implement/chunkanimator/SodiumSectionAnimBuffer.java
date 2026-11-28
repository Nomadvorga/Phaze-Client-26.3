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

/**
 * Per-section World Animator values for Sodium's terrain shader: one float per section, indexed like Sodium's
 * own section time buffer ({@code regionId * 256 + sectionIndex}). 0 means "at rest"; otherwise the slide
 * distance in blocks, or {@code 1 - progress} for Fade and Scale. Render thread only.
 */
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

    private static ByteBuffer mirror = allocate(INITIAL_REGIONS);
    private static FloatBuffer floats = mirror.asFloatBuffer();
    private static int regions = INITIAL_REGIONS;
    private static GpuBuffer buffer;
    private static boolean stale;
    private static final BitSet animating = new BitSet();
    private static int dirtyMin = Integer.MAX_VALUE;
    private static int dirtyMax = -1;

    private SodiumSectionAnimBuffer() {
    }

    /** The buffer every pass binds; safe to call inside a pass. */
    public static GpuBuffer buffer() {
        if (buffer == null) {
            buffer = RenderSystem.getDevice().createBuffer(() -> "Phaze section animation", USAGE, mirror.slice(0, mirror.capacity()));
            stale = false;
        }
        return buffer;
    }

    /** Sets one region's 256 values, or puts the region back at rest when {@code values} is null. */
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

    /** Puts every region back at rest. */
    public static void clear() {
        for (int id = animating.nextSetBit(0); id >= 0; id = animating.nextSetBit(id + 1)) {
            floats.put(id * SECTIONS_PER_REGION, ZERO_ROW, 0, SECTIONS_PER_REGION);
            dirtyMin = Math.min(dirtyMin, id);
            dirtyMax = Math.max(dirtyMax, id);
        }
        animating.clear();
    }

    /** Uploads what changed. Must run outside a render pass. */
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
        int grown = Math.max(needed, regions * 2);
        ByteBuffer larger = allocate(grown);
        larger.put(0, mirror, 0, mirror.capacity());
        mirror = larger;
        floats = larger.asFloatBuffer();
        regions = grown;
        stale = true;
    }

    private static ByteBuffer allocate(int regionCount) {
        return ByteBuffer.allocateDirect(regionCount * ROW_BYTES).order(ByteOrder.nativeOrder());
    }
}
