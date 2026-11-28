package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.jetbrains.annotations.Nullable;
import vorga.phazeclient.api.system.gfx.PhazePipelines.Pair;

import java.nio.ByteBuffer;

/**
 * Draws a mesh built with a vanilla {@code BufferBuilder}: the world overlays, whose vertices vanilla code
 * and the mod's helpers write through {@code VertexConsumer}. Quads and lines use the index pattern vanilla
 * uses for them, or the mesh's own indices when its quads were sorted.
 */
public final class PhazeMeshData implements PhazeDraw {
    private final @Nullable RenderPipeline definition;
    private final @Nullable Pair pair;
    private static final PhazeStreamBuffer VERTICES = new PhazeStreamBuffer("Phaze mesh vertices", GpuBuffer.USAGE_VERTEX);
    private static final PhazeStreamBuffer INDICES = new PhazeStreamBuffer("Phaze mesh indices", GpuBuffer.USAGE_INDEX);

    private final GpuBufferSlice vertices;
    private final @Nullable GpuBufferSlice indices;
    private final MeshData.DrawState state;
    private final @Nullable GpuBufferSlice fog;
    private final @Nullable GpuTextureView texture;
    private final @Nullable GpuSampler sampler;
    private CompiledRenderPipeline pipeline;
    private GpuBuffer indexBuffer;
    private IndexType indexType;
    private int firstIndex;

    private PhazeMeshData(@Nullable RenderPipeline definition, @Nullable Pair pair, GpuBufferSlice vertices,
                          @Nullable GpuBufferSlice indices, MeshData.DrawState state, @Nullable GpuBufferSlice fog,
                          @Nullable GpuTextureView texture, @Nullable GpuSampler sampler) {
        this.definition = definition;
        this.pair = pair;
        this.vertices = vertices;
        this.indices = indices;
        this.state = state;
        this.fog = fog;
        this.texture = texture;
        this.sampler = sampler;
    }

    /**
     * Submits {@code mesh} and closes it. The pipeline's vertex format and topology have to be the mesh's.
     *
     * @param fog the {@code Fog} block for pipelines that read it, or null
     */
    public static void submit(MeshData mesh, RenderPipeline pipeline, @Nullable GpuBufferSlice fog) {
        submit(mesh, pipeline, fog, null, null);
    }

    /** {@link #submit(MeshData, RenderPipeline, GpuBufferSlice)} for a pipeline that samples {@code Sampler0}. */
    public static void submit(MeshData mesh, RenderPipeline pipeline, @Nullable GpuBufferSlice fog,
                              @Nullable GpuTextureView texture, @Nullable GpuSampler sampler) {
        submit(mesh, pipeline, null, fog, texture, sampler);
    }

    /** For a target that may or may not have depth: draws with the variant of {@code pipelines} that fits it. */
    public static void submit(MeshData mesh, Pair pipelines, GpuTextureView texture, GpuSampler sampler) {
        submit(mesh, null, pipelines, null, texture, sampler);
    }

    private static void submit(MeshData mesh, @Nullable RenderPipeline pipeline, @Nullable Pair pipelines,
                               @Nullable GpuBufferSlice fog, @Nullable GpuTextureView texture, @Nullable GpuSampler sampler) {
        try (mesh) {
            MeshData.DrawState state = mesh.drawState();
            if (state.vertexCount() == 0 || state.indexCount() == 0) return;
            GpuBufferSlice vertices = VERTICES.append(mesh.vertexBuffer());
            ByteBuffer sorted = mesh.indexBuffer();
            GpuBufferSlice indices = sorted == null ? null : INDICES.append(sorted);
            PhazeGfx.submit(new PhazeMeshData(pipeline, pipelines, vertices, indices, state, fog, texture, sampler));
        }
    }

    /** Start of a frame: the vertex and index data of the previous one is no longer drawn. */
    static void beginFrame() {
        VERTICES.beginFrame();
        INDICES.beginFrame();
    }

    static void close() {
        VERTICES.close();
        INDICES.close();
    }

    @Override
    public boolean prepare(PhazeTarget target) {
        pipeline = RenderSystem.getCompiledPipelineNullable(pair != null ? pair.forTarget(target) : definition);
        if (pipeline == null || vertices.buffer().isClosed()) return false;
        if (indices != null) {
            indexBuffer = indices.buffer();
            indexType = state.indexType();
            firstIndex = (int) (indices.offset() / indexType.bytes);
        } else {
            RenderSystem.AutoStorageIndexBuffer sequential = RenderSystem.getSequentialBuffer(state.primitiveTopology());
            indexBuffer = sequential.getBuffer(state.indexCount());
            indexType = sequential.type();
            firstIndex = 0;
        }
        return true;
    }

    @Override
    public void draw(RenderPass pass, PhazeTarget target) {
        pass.setPipeline(pipeline);
        if (fog != null) pass.setUniform("Fog", fog);
        if (texture != null) pass.setUniform("Sampler0", texture, sampler);
        pass.setVertexBuffer(0, vertices);
        pass.setIndexBuffer(indexBuffer, indexType);
        pass.drawIndexed(state.indexCount(), 1, firstIndex, 0, 0);
    }
}
