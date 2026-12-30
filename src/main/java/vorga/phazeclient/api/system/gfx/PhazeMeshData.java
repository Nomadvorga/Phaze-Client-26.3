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
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.jetbrains.annotations.Nullable;
import vorga.phazeclient.api.system.gfx.PhazePipelines.Pair;

import java.nio.ByteBuffer;
import java.util.List;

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
    private final List<PreparedRenderType.Texture> textures;
    private CompiledRenderPipeline pipeline;
    private GpuBuffer indexBuffer;
    private IndexType indexType;
    private int firstIndex;

    private PhazeMeshData(@Nullable RenderPipeline definition, @Nullable Pair pair, GpuBufferSlice vertices,
                          @Nullable GpuBufferSlice indices, MeshData.DrawState state, @Nullable GpuBufferSlice fog,
                          @Nullable GpuTextureView texture, @Nullable GpuSampler sampler,
                          List<PreparedRenderType.Texture> textures) {
        this.definition = definition;
        this.pair = pair;
        this.vertices = vertices;
        this.indices = indices;
        this.state = state;
        this.fog = fog;
        this.texture = texture;
        this.sampler = sampler;
        this.textures = List.copyOf(textures);
    }

    public static void submit(MeshData mesh, RenderPipeline pipeline, @Nullable GpuBufferSlice fog) {
        submit(mesh, pipeline, fog, null, null);
    }

    public static void submit(MeshData mesh, RenderPipeline pipeline, @Nullable GpuBufferSlice fog,
                              @Nullable GpuTextureView texture, @Nullable GpuSampler sampler) {
        submit(mesh, pipeline, null, fog, texture, sampler, List.of());
    }

    /** Borrows all native texture bindings for this deferred draw without taking GPU ownership. */
    public static void submit(MeshData mesh, RenderPipeline pipeline, @Nullable GpuBufferSlice fog,
                              List<PreparedRenderType.Texture> textures) {
        submit(mesh, pipeline, null, fog, null, null, textures);
    }

    public static void submit(MeshData mesh, Pair pipelines, GpuTextureView texture, GpuSampler sampler) {
        submit(mesh, null, pipelines, null, texture, sampler, List.of());
    }

    private static void submit(MeshData mesh, @Nullable RenderPipeline pipeline, @Nullable Pair pipelines,
                               @Nullable GpuBufferSlice fog, @Nullable GpuTextureView texture, @Nullable GpuSampler sampler,
                               List<PreparedRenderType.Texture> textures) {
        try (mesh) {
            MeshData.DrawState state = mesh.drawState();
            if (state.vertexCount() == 0 || state.indexCount() == 0) return;
            GpuBufferSlice vertices = VERTICES.append(mesh.vertexBuffer());
            ByteBuffer sorted = mesh.indexBuffer();
            GpuBufferSlice indices = sorted == null ? null : INDICES.append(sorted);
            PhazeGfx.submit(new PhazeMeshData(pipeline, pipelines, vertices, indices, state, fog, texture, sampler, textures));
        }
    }

    static void beginFrame() {
        VERTICES.beginFrame();
        INDICES.beginFrame();
    }

    static void close() {
        Throwable failure = PhazeRelease.attempt(null, VERTICES::close);
        failure = PhazeRelease.attempt(failure, INDICES::close);
        PhazeRelease.finish(failure);
    }

    @Override
    public boolean prepare(PhazeTarget target) {
        pipeline = PhazePipelines.compiled(pair != null ? pair.forTarget(target) : definition);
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
        for (PreparedRenderType.Texture binding : textures) {
            pass.setUniform(binding.name(), binding.textureView(), binding.sampler());
        }
        pass.setVertexBuffer(0, vertices);
        pass.setIndexBuffer(indexBuffer, indexType);
        pass.drawIndexed(state.indexCount(), 1, firstIndex, 0, 0);
    }
}
