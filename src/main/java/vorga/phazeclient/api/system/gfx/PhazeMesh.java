package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

/**
 * Colored geometry with a color per vertex, drawn like the vanilla GUI's plain quads were:
 * translucent, depth tested. Vertices of one frame share one buffer, like the GUI batch's instances.
 */
public final class PhazeMesh {
    /** {@code DefaultVertexFormat.POSITION_COLOR}: three floats and RGBA8. */
    private static final int STRIDE = 16;

    private static long data;
    private static int capacity;
    private static int count;
    private static int frame;
    private static final PhazeStreamBuffer STREAM = new PhazeStreamBuffer("Phaze GUI mesh vertices", GpuBuffer.USAGE_VERTEX);
    private static final Quads QUADS = new Quads();

    private PhazeMesh() {
    }

    /** Starts a run of quads. The returned builder is shared: finish it with {@link Quads#submit} before starting another. */
    public static Quads quads() {
        QUADS.first = count;
        QUADS.corner = 0;
        return QUADS;
    }

    /** Restarts the vertex buffer. Draws recorded before this call no longer draw. */
    public static void beginFrame() {
        count = 0;
        frame++;
        STREAM.beginFrame();
    }

    public static void close() {
        beginFrame();
        STREAM.close();
        if (data != 0L) {
            MemoryUtil.nmemFree(data);
            data = 0L;
            capacity = 0;
        }
    }

    private static void put(float x, float y, float z, int color) {
        if (count == capacity) {
            int grown = Math.max(4096, capacity * 2);
            data = data == 0L ? MemoryUtil.nmemAlloc((long) grown * STRIDE) : MemoryUtil.nmemRealloc(data, (long) grown * STRIDE);
            if (data == 0L) throw new OutOfMemoryError("GUI mesh vertex buffer");
            capacity = grown;
        }
        long p = data + (long) count++ * STRIDE;
        MemoryUtil.memPutFloat(p, x);
        MemoryUtil.memPutFloat(p + 4L, y);
        MemoryUtil.memPutFloat(p + 8L, z);
        // ARGB to the RGBA byte order of a little-endian int write.
        MemoryUtil.memPutInt(p + 12L, (color & 0xFF00FF00) | ((color >>> 16) & 0xFF) | ((color & 0xFF) << 16));
    }

    private static GpuBufferSlice upload(int first, int vertices) {
        GpuBuffer buffer = STREAM.mirror(data, (long) count * STRIDE, (long) capacity * STRIDE);
        return buffer.slice((long) first * STRIDE, (long) vertices * STRIDE);
    }

    /** Quads given corner by corner, split into the two triangles (0, 1, 2) and (2, 3, 0) an indexed quad has. */
    public static final class Quads {
        private int first;
        private int corner;
        private final float[] x = new float[4], y = new float[4], z = new float[4];
        private final int[] color = new int[4];

        private Quads() {
        }

        public Quads vertex(Matrix4f m, float px, float py, int argb) {
            x[corner] = m.m00() * px + m.m10() * py + m.m30();
            y[corner] = m.m01() * px + m.m11() * py + m.m31();
            z[corner] = m.m02() * px + m.m12() * py + m.m32();
            color[corner] = argb;
            if (++corner == 4) {
                corner = 0;
                emit(0);
                emit(1);
                emit(2);
                emit(2);
                emit(3);
                emit(0);
            }
            return this;
        }

        private void emit(int index) {
            put(x[index], y[index], z[index], color[index]);
        }

        public void submit() {
            submit(PhazePipelines.COLORED);
        }

        public void submit(PhazePipelines.Pair pipelines) {
            int vertices = count - first;
            if (vertices > 0) PhazeGfx.submit(new Draw(pipelines, frame, first, vertices));
            first = count;
        }
    }

    private static final class Draw implements PhazeDraw {
        private final PhazePipelines.Pair pipelines;
        private final int frame, first, vertices;
        private CompiledRenderPipeline pipeline;
        private GpuBufferSlice slice;

        Draw(PhazePipelines.Pair pipelines, int frame, int first, int vertices) {
            this.pipelines = pipelines;
            this.frame = frame;
            this.first = first;
            this.vertices = vertices;
        }

        @Override
        public boolean prepare(PhazeTarget target) {
            if (frame != PhazeMesh.frame) return false;
            pipeline = RenderSystem.getCompiledPipelineNullable(pipelines.forTarget(target));
            if (pipeline == null) return false;
            slice = upload(first, vertices);
            return true;
        }

        @Override
        public void draw(RenderPass pass, PhazeTarget target) {
            pass.setPipeline(pipeline);
            pass.setVertexBuffer(0, slice);
            pass.draw(vertices, 1, 0, 0);
        }
    }
}
