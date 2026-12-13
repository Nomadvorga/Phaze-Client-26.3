package vorga.phazeclient.api.system.shape.batched;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;
import vorga.phazeclient.api.system.gfx.PhazeDraw;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeStreamBuffer;
import vorga.phazeclient.api.system.gfx.PhazeTarget;

import java.util.Arrays;

/**
 * One deferred stream of rounded rects, MSDF glyphs/icons and plain textured quads, drawn with a
 * single instanced {@code phaze:core/gui_batched} call in exact submission order.
 *
 * <p>Every primitive is one 116-byte instance; the vertex shader expands it into its quad. All a
 * primitive needs travels with it: geometry, SDF or MSDF parameters, a texture slot and the scissor
 * box active at submission ({@link GuiClipState}). Overlap, scissor changes and per-string shader
 * parameters therefore never split the batch. It is drained only before foreign draws and
 * framebuffer work, and when a ninth texture is needed.</p>
 *
 * <p>Instances of one frame share one buffer. Draining turns the pending instances into a
 * {@link Batch} command; the buffer restarts in {@link #beginFrame}.</p>
 */
public final class GuiBatch {
    public static final int KIND_RECT = 0;
    public static final int KIND_MSDF = 1;
    public static final int KIND_TEXTURE = 2;
    /** Quad UVs rotated a quarter turn, as {@code UiMsdfIconAtlas} legacy-oriented icons are. */
    public static final int UV_SWAP = 1 << 7;
    private static final int MAX_TEXTURES = PhazePipelines.GUI_BATCH_TEXTURES;

    /*
     * Instance layout (offset: attribute), PhazePipelines.GUI_BATCH_INSTANCE:
     *   0  Geom0         origin.xy, edge-s.xy        (GUI space, after the CPU matrix)
     *  16  Geom1         edge-t.xy, z, meta          (meta = kind | slot << 3 | flags)
     *  32  Uv            u0, v0, u1, v1
     *  48  Color0..3     RGBA8 at corners (s, t) = (0,0), (1,0), (0,1), (1,1)
     *  64  ShapeA        rect: base.xy, size.xy | msdf: fade left, right, width, range
     *  80  ShapeB        rect: corner radii     | msdf: fade strength l, r, thickness, smoothness
     *  96  Params        rect: thickness, softness
     * 104  OutlineColor  RGBA8
     * 108  Clip          short4 min.xy, max.xy (framebuffer px, y-up)
     */
    private static final int STRIDE = 116;
    private static final String[] SAMPLERS = new String[MAX_TEXTURES];

    static {
        if (PhazePipelines.GUI_BATCH_INSTANCE.getVertexSize() != STRIDE) {
            throw new IllegalStateException("GUI batch instance layout is " + PhazePipelines.GUI_BATCH_INSTANCE.getVertexSize() + " bytes");
        }
        for (int i = 0; i < MAX_TEXTURES; i++) SAMPLERS[i] = "Sampler" + i;
    }

    private static long data;
    private static int capacity;
    /** Instances written this frame; those from {@link #batchStart} on are not drained yet. */
    private static int count;
    private static int batchStart;
    private static int frame;
    private static final PhazeStreamBuffer STREAM = new PhazeStreamBuffer("Phaze GUI batch instances", GpuBuffer.USAGE_VERTEX);
    private static final GpuTextureView[] views = new GpuTextureView[MAX_TEXTURES];
    private static final GpuSampler[] samplers = new GpuSampler[MAX_TEXTURES];
    private static int textureCount;
    private static boolean supported = true;
    private static final Run RUN = new Run();

    private GuiBatch() {
    }

    /** False once the batch pipeline failed to compile, until resources reload; every renderer then keeps its eager path. */
    public static boolean isAvailable() {
        return supported;
    }

    /** The batch pipeline is tried again with the reloaded shaders. Render thread only. */
    public static void onResourcesReloaded() {
        vorga.phazeclient.implement.menu.MenuFrameCache.onResourcesReloaded();
        if (!supported) System.err.println("[Phaze/GuiBatch] Resources reloaded; batching enabled again");
        supported = true;
    }

    public static boolean hasPending() {
        return count > batchStart;
    }

    /** Restarts the instance buffer. Commands recorded before this call no longer draw. */
    public static void beginFrame() {
        count = 0;
        batchStart = 0;
        frame++;
        STREAM.beginFrame();
        clearSlots();
    }

    private static void clearSlots() {
        Arrays.fill(views, 0, textureCount, null);
        Arrays.fill(samplers, 0, textureCount, null);
        textureCount = 0;
    }

    private static long reserve() {
        if (count == capacity) {
            int grown = Math.max(1024, capacity * 2);
            data = data == 0L ? MemoryUtil.nmemAlloc((long) grown * STRIDE)
                    : MemoryUtil.nmemRealloc(data, (long) grown * STRIDE);
            if (data == 0L) throw new OutOfMemoryError("GUI batch instance buffer");
            capacity = grown;
        }
        return data + (long) count++ * STRIDE;
    }

    /** Slot for the texture; drains the batch first when all eight slots hold other textures. */
    private static int slot(GpuTextureView view, GpuSampler sampler) {
        for (int i = 0; i < textureCount; i++) {
            if (views[i] == view && samplers[i] == sampler) return i;
        }
        if (textureCount == MAX_TEXTURES) BatchedRectangle.flush();
        views[textureCount] = view;
        samplers[textureCount] = sampler;
        return textureCount++;
    }

    /**
     * One rounded rect over the local box {@code (x0, y0, w, h)}; corner colors are given at
     * (s, t) = (0,0), (1,0), (0,1), (1,1) with s along x and t along y.
     */
    static void rect(Matrix4f m, float x0, float y0, float w, float h,
                     int color00, int color10, int color01, int color11,
                     float baseX, float baseY, float sizeX, float sizeY,
                     float r0, float r1, float r2, float r3,
                     float thickness, float softness, int outlineColor) {
        long p = reserve();
        putGeometry(p, m, x0, y0, w, h, 0.0F, KIND_RECT);
        putFloats(p + 32L, 0.0F, 0.0F, 0.0F, 0.0F);
        MemoryUtil.memPutInt(p + 48L, abgr(color00));
        MemoryUtil.memPutInt(p + 52L, abgr(color10));
        MemoryUtil.memPutInt(p + 56L, abgr(color01));
        MemoryUtil.memPutInt(p + 60L, abgr(color11));
        putFloats(p + 64L, baseX, baseY, sizeX, sizeY);
        putFloats(p + 80L, r0, r1, r2, r3);
        MemoryUtil.memPutFloat(p + 96L, thickness);
        MemoryUtil.memPutFloat(p + 100L, softness);
        MemoryUtil.memPutInt(p + 104L, abgr(outlineColor));
        putClip(p + 108L);
    }

    /** Run of MSDF quads; a {@code fadeWidth} of zero disables the label fade. Valid until the next batch call. */
    public static Run msdf(GpuTextureView texture, GpuSampler sampler, float range, float thickness, float smoothness,
                           float fadeLeft, float fadeRight, float fadeWidth,
                           float fadeLeftStrength, float fadeRightStrength) {
        int slot = slot(texture, sampler);
        return RUN.begin(KIND_MSDF | slot << 3, fadeLeft, fadeRight, fadeWidth, range,
                fadeLeftStrength, fadeRightStrength, thickness, smoothness);
    }

    /** Run of textured quads drawn like {@code POSITION_TEX_COLOR}: texture times color. */
    public static Run texture(GpuTextureView texture, GpuSampler sampler) {
        int slot = slot(texture, sampler);
        return RUN.begin(KIND_TEXTURE | slot << 3, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    /** Submits every pending primitive as one draw. Callers go through {@link BatchedRectangle#flush}. */
    static void draw() {
        int first = batchStart;
        int instances = count - first;
        int slots = textureCount;
        batchStart = count;
        if (instances == 0) {
            clearSlots();
            return;
        }
        GuiDrawStats.rectDraws++;
        GuiDrawStats.batchInstances += instances;

        Batch batch = new Batch(frame, first, instances, Arrays.copyOf(views, slots), Arrays.copyOf(samplers, slots));
        clearSlots();
        PhazeGfx.submit(batch);
    }

    /** Buffer range of {@code instances} instances from {@code first}, uploading what this frame has not sent yet. */
    private static GpuBufferSlice upload(int first, int instances) {
        GpuBuffer buffer = STREAM.mirror(data, (long) count * STRIDE, (long) capacity * STRIDE);
        return buffer.slice((long) first * STRIDE, (long) instances * STRIDE);
    }

    /** Drops pending primitives without drawing them. */
    public static void discard() {
        count = batchStart;
        STREAM.truncate((long) count * STRIDE);
        clearSlots();
    }

    /** Releases the GPU buffer and the instance memory; the next batch recreates them. */
    public static void close() {
        beginFrame();
        STREAM.close();
        if (data != 0L) {
            MemoryUtil.nmemFree(data);
            data = 0L;
            capacity = 0;
        }
    }

    /** One instanced draw of {@code count} instances from {@code first} of the frame's buffer. */
    private static final class Batch implements PhazeDraw {
        private final int frame, first, count;
        private final GpuTextureView[] views;
        private final GpuSampler[] samplers;
        private CompiledRenderPipeline pipeline;
        private GpuBufferSlice instances;
        private GpuTextureView unusedView;
        private GpuSampler unusedSampler;

        Batch(int frame, int first, int count, GpuTextureView[] views, GpuSampler[] samplers) {
            this.frame = frame;
            this.first = first;
            this.count = count;
            this.views = views;
            this.samplers = samplers;
        }

        @Override
        public boolean prepare(PhazeTarget target) {
            if (frame != GuiBatch.frame || !supported) return false;
            RenderPipeline definition = PhazePipelines.GUI_BATCHED.forTarget(target);
            pipeline = PhazePipelines.compiled(definition);
            if (pipeline == null) {
                // Later scopes stay closed, so every renderer falls back to its eager path.
                supported = false;
                System.err.println("[Phaze/GuiBatch] Disabled: pipeline " + definition + " failed to compile");
                return false;
            }
            instances = upload(first, count);
            // Every declared sampler has to be bound; unused slots repeat the first texture.
            unusedView = views.length > 0 ? views[0] : PhazeGfx.whiteTexture();
            unusedSampler = views.length > 0 ? samplers[0] : RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            return true;
        }

        @Override
        public void draw(RenderPass pass, PhazeTarget target) {
            pass.setPipeline(pipeline);
            for (int i = 0; i < MAX_TEXTURES; i++) {
                boolean used = i < views.length;
                pass.setUniform(SAMPLERS[i], used ? views[i] : unusedView, used ? samplers[i] : unusedSampler);
            }
            pass.setVertexBuffer(0, instances);
            // firstInstance stays 0: the OpenGL backend needs ARB_base_instance otherwise.
            pass.draw(4, count, 0, 0);
        }

        @Override
        public boolean clipsItself() {
            return true;
        }
    }

    /** Origin and edge vectors of the local box under the affine GUI matrix, plus z and meta. */
    private static void putGeometry(long p, Matrix4f m, float x, float y, float w, float h, float z, int meta) {
        MemoryUtil.memPutFloat(p, m.m00() * x + m.m10() * y + m.m20() * z + m.m30());
        MemoryUtil.memPutFloat(p + 4L, m.m01() * x + m.m11() * y + m.m21() * z + m.m31());
        MemoryUtil.memPutFloat(p + 8L, m.m00() * w);
        MemoryUtil.memPutFloat(p + 12L, m.m01() * w);
        MemoryUtil.memPutFloat(p + 16L, m.m10() * h);
        MemoryUtil.memPutFloat(p + 20L, m.m11() * h);
        MemoryUtil.memPutFloat(p + 24L, m.m02() * x + m.m12() * y + m.m22() * z + m.m32());
        MemoryUtil.memPutFloat(p + 28L, meta);
    }

    private static void putFloats(long p, float x, float y, float z, float w) {
        MemoryUtil.memPutFloat(p, x);
        MemoryUtil.memPutFloat(p + 4L, y);
        MemoryUtil.memPutFloat(p + 8L, z);
        MemoryUtil.memPutFloat(p + 12L, w);
    }

    private static void putClip(long p) {
        MemoryUtil.memPutShort(p, GuiClipState.minX());
        MemoryUtil.memPutShort(p + 2L, GuiClipState.minY());
        MemoryUtil.memPutShort(p + 4L, GuiClipState.maxX());
        MemoryUtil.memPutShort(p + 6L, GuiClipState.maxY());
    }

    /** ARGB to the RGBA byte order of a little-endian int write. */
    private static int abgr(int argb) {
        return (argb & 0xFF00FF00) | ((argb >>> 16) & 0xFF) | ((argb & 0xFF) << 16);
    }

    /** Quads sharing one kind, texture slot and parameter set. */
    public static final class Run {
        private int meta;
        private float ax, ay, az, aw, bx, by, bz, bw;

        private Run begin(int meta, float ax, float ay, float az, float aw,
                          float bx, float by, float bz, float bw) {
            this.meta = meta;
            this.ax = ax;
            this.ay = ay;
            this.az = az;
            this.aw = aw;
            this.bx = bx;
            this.by = by;
            this.bz = bz;
            this.bw = bw;
            return this;
        }

        /**
         * Quad over the local box {@code (x, y, w, h)}: u runs {@code u0..u1} along x and v
         * {@code v0..v1} along y, or, with {@link #UV_SWAP}, u along y and v along x.
         */
        public void quad(Matrix4f m, float x, float y, float w, float h, float z,
                         float u0, float v0, float u1, float v1, int color, int flags) {
            long p = reserve();
            putGeometry(p, m, x, y, w, h, z, meta | flags);
            putFloats(p + 32L, u0, v0, u1, v1);
            int c = abgr(color);
            MemoryUtil.memPutInt(p + 48L, c);
            MemoryUtil.memPutInt(p + 52L, c);
            MemoryUtil.memPutInt(p + 56L, c);
            MemoryUtil.memPutInt(p + 60L, c);
            putFloats(p + 64L, ax, ay, az, aw);
            putFloats(p + 80L, bx, by, bz, bw);
            MemoryUtil.memPutFloat(p + 96L, 0.0F);
            MemoryUtil.memPutFloat(p + 100L, 0.0F);
            MemoryUtil.memPutInt(p + 104L, 0);
            putClip(p + 108L);
        }
    }
}
