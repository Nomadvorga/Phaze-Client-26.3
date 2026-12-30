package vorga.phazeclient.implement.features.modules.trajectory;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;

import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;

final class PredictionLineBuffer {
    private static final VertexFormat FORMAT = DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH;
    private static final int STRIDE = FORMAT.getVertexSize();
    private static final int COLOR = FORMAT.getElement("Color").offset();
    private static final int NORMAL = FORMAT.getElement("Normal").offset();
    private static final int WIDTH = FORMAT.getElement("LineWidth").offset();
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private final ByteBufferBuilder allocator;
    private int vertices;

    static {
        if (STRIDE != 24 || FORMAT.getElement("Position").offset() != 0 || COLOR != 12 || NORMAL != 16 || WIDTH != 20)
            throw new IllegalStateException("Unexpected vanilla prediction line vertex layout");
    }

    PredictionLineBuffer(ByteBufferBuilder allocator) { this.allocator = allocator; }

    void segment(float x, float y, float z, float ex, float ey, float ez,
                 int startColor, int endColor, float nx, float ny, float nz, float width) {
        long start = allocator.reserve(STRIDE * 4);
        byte normalX = normal(nx), normalY = normal(ny), normalZ = normal(nz);
        vertex(start, x, y, z, startColor, normalX, normalY, normalZ, width);
        MemoryUtil.memCopy(start, start + STRIDE, STRIDE);
        long end = start + STRIDE * 2L;
        vertex(end, ex, ey, ez, endColor, normalX, normalY, normalZ, width);
        MemoryUtil.memCopy(end, end + STRIDE, STRIDE);
        vertices += 4;
    }

    private static void vertex(long address, float x, float y, float z, int color, byte nx, byte ny, byte nz, float width) {
        MemoryUtil.memPutFloat(address, x);
        MemoryUtil.memPutFloat(address + 4, y);
        MemoryUtil.memPutFloat(address + 8, z);
        int rgba = ARGB.toABGR(color);
        MemoryUtil.memPutInt(address + COLOR, LITTLE_ENDIAN ? rgba : Integer.reverseBytes(rgba));
        MemoryUtil.memPutByte(address + NORMAL, nx);
        MemoryUtil.memPutByte(address + NORMAL + 1, ny);
        MemoryUtil.memPutByte(address + NORMAL + 2, nz);
        MemoryUtil.memPutByte(address + NORMAL + 3, (byte) 0);
        MemoryUtil.memPutFloat(address + WIDTH, width);
    }

    private static byte normal(float value) {
        return (byte) ((int) (Mth.clamp(value, -1, 1) * 127) & 255);
    }

    MeshData end() {
        if (vertices == 0) return null;
        var allocated = allocator.build();
        if (allocated == null) return null;
        return new MeshData(allocated, new MeshData.DrawState(FORMAT, vertices,
                PrimitiveTopology.LINES.indexCount(vertices), PrimitiveTopology.LINES,
                IndexType.least(vertices)));
    }
}
