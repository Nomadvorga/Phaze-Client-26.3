package vorga.phazeclient.api.system.gfx;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.renderer.DynamicGpuDataStorage;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;

/**
 * Uniform blocks for the mod's draws. A block is a run of floats laid out as the shader's
 * std140 block; every mod block is declared without padding holes so the floats map one to one.
 * Slices stay valid until {@link #endFrame}.
 */
public final class PhazeUniforms {
    /** Size of one block; the largest block a mod shader declares has to fit. */
    public static final int BLOCK_BYTES = 256;
    public static final int LARGE_BLOCK_BYTES = 512;

    private static @Nullable DynamicGpuDataStorageMapped<Block> storage;
    private static @Nullable DynamicGpuDataStorageMapped<Block> largeStorage;
    private static final Block[] ONE = {new Block()};
    private static final Block[] LARGE = {new Block()};
    private static final Block[] TWO = {new Block(), new Block()};

    private PhazeUniforms() {
    }

    public static GpuBufferSlice write(float[] data) {
        ONE[0].set(data);
        return storage().writeData(ONE)[0];
    }

    /** Two blocks with one buffer mapping. */
    public static GpuBufferSlice[] write(float[] first, float[] second) {
        TWO[0].set(first);
        TWO[1].set(second);
        return storage().writeData(TWO);
    }

    /** A block of up to {@link #LARGE_BLOCK_BYTES}, for the few shaders whose parameters hold several matrices. */
    public static GpuBufferSlice writeLarge(float[] data) {
        if (data.length * Float.BYTES > LARGE_BLOCK_BYTES) {
            throw new IllegalArgumentException("Uniform block of " + data.length + " floats exceeds " + LARGE_BLOCK_BYTES + " bytes");
        }
        DynamicGpuDataStorageMapped<Block> current = largeStorage;
        if (current == null) {
            largeStorage = current = new DynamicGpuDataStorageMapped<>("Phaze large UBO", LARGE_BLOCK_BYTES, GpuBuffer.USAGE_UNIFORM, 4);
        }
        LARGE[0].data = data;
        return current.writeData(LARGE)[0];
    }

    private static DynamicGpuDataStorageMapped<Block> storage() {
        DynamicGpuDataStorageMapped<Block> current = storage;
        if (current == null) {
            storage = current = new DynamicGpuDataStorageMapped<>("Phaze UBO", BLOCK_BYTES, GpuBuffer.USAGE_UNIFORM, 64);
        }
        return current;
    }

    public static void endFrame() {
        if (storage != null) storage.endFrame();
        if (largeStorage != null) largeStorage.endFrame();
    }

    public static void close() {
        if (storage != null) {
            storage.close();
            storage = null;
        }
        if (largeStorage != null) {
            largeStorage.close();
            largeStorage = null;
        }
    }

    private static final class Block implements DynamicGpuDataStorage.DynamicGpuData {
        private float[] data;

        void set(float[] data) {
            if (data.length * Float.BYTES > BLOCK_BYTES) {
                throw new IllegalArgumentException("Uniform block of " + data.length + " floats exceeds " + BLOCK_BYTES + " bytes");
            }
            this.data = data;
        }

        @Override
        public void write(ByteBuffer buffer) {
            for (float value : data) buffer.putFloat(value);
        }

        // The storage hands out the previous slice again for equal data; these objects are reused with new content.
        @Override
        public boolean equals(Object other) {
            return false;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }
}
