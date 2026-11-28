package vorga.phazeclient.api.system.motionblur;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazePass;

/**
 * A whole-frame effect: the shader reads the main target and writes a swap texture, which is then copied
 * back. The main target cannot be read and written by one pass.
 */
public class PostEffectShader {
    private final RenderPipeline pipeline;
    private final boolean readsDepth;
    private final PhazeOffscreen swap = new PhazeOffscreen("Phaze post effect", false);

    /** @param readsDepth whether the shader also samples the frame's depth as {@code Sampler1} */
    public PostEffectShader(RenderPipeline pipeline, boolean readsDepth) {
        this.pipeline = pipeline;
        this.readsDepth = readsDepth;
    }

    /** Applies the effect to the main target now. {@code params} is the shader's {@code PhazeParams} block. */
    public void render(float[] params) {
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        GpuTextureView frame = main.getColorTextureView();
        GpuTextureView depth = main.getDepthTextureView();
        if (frame == null || (readsDepth && depth == null)) return;
        swap.resize(main.width, main.height);
        GpuTextureView output = swap.colorView();
        // Nearest, as the post chain sampled its inputs.
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        if (readsDepth) {
            PhazePass.submit(output, pipeline, params, frame, nearest, depth, nearest);
        } else {
            PhazePass.submit(output, pipeline, params, frame, nearest, null);
        }
        PhazePass.copy(output, nearest, 0, 0, main.width, main.height, frame, 0, 0, main.width, main.height);
    }

    /** Releases the swap texture; the next {@link #render} recreates it. */
    public void reload() {
        swap.close();
    }
}
