package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * A screen-filling shader pass into a texture of its own: the steps of a blur chain and copies between
 * textures. The pipeline pairs {@code minecraft:core/screenquad} with a fragment shader that reads
 * {@code Sampler0} and, when it has parameters, the {@code PhazeParams} block.
 */
public final class PhazePass implements PhazeCommand {
    private final GpuTextureView destination;
    private final RenderPipeline pipeline;
    private final float @Nullable [] params;
    private final GpuTextureView source;
    private final GpuSampler sampler;
    private final int @Nullable [] regions;
    private @Nullable GpuTextureView source1;
    private @Nullable GpuSampler sampler1;

    private PhazePass(GpuTextureView destination, RenderPipeline pipeline, float @Nullable [] params,
                      GpuTextureView source, GpuSampler sampler, int @Nullable [] regions) {
        this.destination = destination;
        this.pipeline = pipeline;
        this.params = params;
        this.source = source;
        this.sampler = sampler;
        this.regions = regions;
    }

    /**
     * Submits the pass.
     *
     * @param params  the {@code PhazeParams} block in declaration order, or null when the shader has none
     * @param regions pixel rectangles of the destination to write as {@code x, y, width, height} runs (y up), or
     *                null for all of it
     */
    public static void submit(GpuTextureView destination, RenderPipeline pipeline, float @Nullable [] params,
                              GpuTextureView source, GpuSampler sampler, int @Nullable [] regions) {
        PhazeGfx.submit(new PhazePass(destination, pipeline, params, source, sampler, regions));
    }

    /** {@link #submit} over the whole destination for a shader that also reads {@code Sampler1}. */
    public static void submit(GpuTextureView destination, RenderPipeline pipeline, float[] params,
                              GpuTextureView source, GpuSampler sampler, GpuTextureView source1, GpuSampler sampler1) {
        PhazePass pass = new PhazePass(destination, pipeline, params, source, sampler, null);
        pass.source1 = source1;
        pass.sampler1 = sampler1;
        PhazeGfx.submit(pass);
    }

    /**
     * Copies the pixel rectangle {@code sx, sy, sw, sh} of {@code source} onto the rectangle {@code dx, dy, dw, dh}
     * of {@code destination}, scaled with the sampler's filter.
     */
    public static void copy(GpuTextureView source, GpuSampler sampler, int sx, int sy, int sw, int sh,
                            GpuTextureView destination, int dx, int dy, int dw, int dh) {
        if (dw <= 0 || dh <= 0) return;
        submit(destination, PhazePipelines.BLIT_REGION, new float[]{sx, sy, sw, sh, dx, dy, dw, dh},
                source, sampler, new int[]{dx, dy, dw, dh});
    }

    @Override
    public void execute(PhazeTarget target) {
        if (destination.isClosed() || source.isClosed() || (source1 != null && source1.isClosed())) return;
        CompiledRenderPipeline compiled = RenderSystem.getCompiledPipelineNullable(pipeline);
        if (compiled == null) return;
        GpuBufferSlice block = params == null ? null
                : params.length * Float.BYTES > PhazeUniforms.BLOCK_BYTES ? PhazeUniforms.writeLarge(params) : PhazeUniforms.write(params);
        int width = destination.getWidth(0);
        int height = destination.getHeight(0);
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder()
                .createRenderPass(() -> "Phaze pass", destination, Optional.empty())) {
            pass.setPipeline(compiled);
            if (block != null) pass.setUniform("PhazeParams", block);
            pass.setUniform("Sampler0", source, sampler);
            if (source1 != null) pass.setUniform("Sampler1", source1, sampler1);
            if (regions == null) {
                pass.draw(3, 1, 0, 0);
                return;
            }
            for (int i = 0; i + 3 < regions.length; i += 4) {
                int left = Math.max(0, regions[i]);
                int bottom = Math.max(0, regions[i + 1]);
                int right = Math.min(width, regions[i] + regions[i + 2]);
                int top = Math.min(height, regions[i + 1] + regions[i + 3]);
                if (right <= left || top <= bottom) continue;
                pass.enableScissor(left, bottom, right - left, top - bottom);
                pass.draw(3, 1, 0, 0);
            }
        }
    }
}
