package vorga.phazeclient.api.system.gfx;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.renderer.DynamicGpuDataStorage;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;

public final class PhazeUniforms {
    public static final int BLOCK_BYTES = 256;
    public static final int LARGE_BLOCK_BYTES = 512;

    private static @Nullable DynamicGpuDataStorageMapped<Block> storage;
    private static @Nullable DynamicGpuDataStorageMapped<Block> largeStorage;
    private static boolean storageUsed, largeStorageUsed;
    private static final Block[] ONE = {new Block()};
    private static final Block[] LARGE = {new Block()};
    private static final Block[] TWO = {new Block(), new Block()};

    private PhazeUniforms() {
    }

    public static GpuBufferSlice write(float[] data) {
        ONE[0].set(data);
        storageUsed = true;
        return storage().writeData(ONE)[0];
    }

    public static GpuBufferSlice[] write(float[] first, float[] second) {
        TWO[0].set(first);
        TWO[1].set(second);
        storageUsed = true;
        return storage().writeData(TWO);
    }

    public static GpuBufferSlice writeLarge(float[] data) {
        if (data.length * Float.BYTES > LARGE_BLOCK_BYTES) {
            throw new IllegalArgumentException("Uniform block of " + data.length + " floats exceeds " + LARGE_BLOCK_BYTES + " bytes");
        }
        DynamicGpuDataStorageMapped<Block> current = largeStorage;
        if (current == null) {
            largeStorage = current = new DynamicGpuDataStorageMapped<>("Phaze large UBO", LARGE_BLOCK_BYTES, GpuBuffer.USAGE_UNIFORM, 4);
        }
        LARGE[0].data = data;
        largeStorageUsed = true;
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
        if (storageUsed && storage != null) {
            storage.endFrame();
            storageUsed = false;
        }
        if (largeStorageUsed && largeStorage != null) {
            largeStorage.endFrame();
            largeStorageUsed = false;
        }
    }

    public static void close() {
        var oldStorage = storage;
        var oldLargeStorage = largeStorage;
        storage = null;
        largeStorage = null;
        storageUsed = largeStorageUsed = false;
        Throwable failure = null;
        if (oldStorage != null) failure = PhazeRelease.attempt(failure, oldStorage::close);
        if (oldLargeStorage != null) failure = PhazeRelease.attempt(failure, oldLargeStorage::close);
        PhazeRelease.finish(failure);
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
