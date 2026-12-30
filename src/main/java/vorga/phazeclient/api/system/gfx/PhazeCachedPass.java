package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.textures.GpuSampler;
import org.lwjgl.system.MemoryUtil;
import java.util.Optional;

/** Immutable full-screen procedural pass. Deferred users retain resources until frame retirement. */
public final class PhazeCachedPass implements AutoCloseable {
    private final RenderPipeline pipeline;
    private final GpuBuffer uniform;
    private final int[] regions;
    private boolean retired;
    public PhazeCachedPass(RenderPipeline pipeline, float[] parameters, int[] regions) {
        this.pipeline = pipeline;
        this.regions = regions.clone();
        var bytes = MemoryUtil.memCalloc(Math.max(16, (parameters.length * 4 + 15) & ~15));
        try {
            for (float value : parameters) bytes.putFloat(value);
            bytes.rewind();
            uniform = RenderSystem.getDevice().createBuffer(() -> "Phaze immutable blur pass", GpuBuffer.USAGE_UNIFORM, bytes);
        } finally { MemoryUtil.memFree(bytes); }
    }
    public void submit(GpuTextureView destination, GpuTextureView source, GpuSampler sampler) {
        if (retired) throw new IllegalStateException("Retired blur pass");
        PhazeGfx.submit(target -> {
            if (destination.isClosed() || source.isClosed()) throw new IllegalStateException("Closed blur attachment");
            var compiled = PhazePipelines.compiled(pipeline);
            if (compiled == null) throw new IllegalStateException("Missing cached blur pipeline");
            try (var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Phaze cached blur", destination, Optional.empty())) {
                pass.setPipeline(compiled);
                pass.setUniform("PhazeParams", uniform.slice());
                pass.setUniform("Sampler0", source, sampler);
                int w = destination.getWidth(0), h = destination.getHeight(0);
                for (int i = 0; i < regions.length; i += 4) {
                    int x = Math.max(0, regions[i]), y = Math.max(0, regions[i + 1]);
                    int right = Math.min(w, regions[i] + regions[i + 2]), top = Math.min(h, regions[i + 1] + regions[i + 3]);
                    if (right <= x || top <= y) continue;
                    pass.enableScissor(x, y, right - x, top - y);
                    pass.draw(3, 1, 0, 0);
                }
            }
        });
    }
    @Override public void close() {
        if (retired) return;
        retired = true;
        PhazeGfx.retire(uniform::close);
    }
}
