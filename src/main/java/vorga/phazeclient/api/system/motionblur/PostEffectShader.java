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

public class PostEffectShader {
    private final RenderPipeline pipeline;
    private final boolean readsDepth;
    private final PhazeOffscreen swap = new PhazeOffscreen("Phaze post effect", false);

    public PostEffectShader(RenderPipeline pipeline, boolean readsDepth) {
        this.pipeline = pipeline;
        this.readsDepth = readsDepth;
    }

    public void render(float[] params) {
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        GpuTextureView frame = main.getColorTextureView();
        GpuTextureView depth = main.getDepthTextureView();
        if (frame == null || (readsDepth && depth == null)) return;
        swap.resize(main.width, main.height);
        GpuTextureView output = swap.colorView();
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        if (readsDepth) {
            PhazePass.submit(output, pipeline, params, frame, nearest, depth, nearest);
        } else {
            PhazePass.submit(output, pipeline, params, frame, nearest, null);
        }
        PhazePass.copy(output, nearest, 0, 0, main.width, main.height, frame, 0, 0, main.width, main.height);
    }

    public void reload() {
        swap.close();
    }
}
