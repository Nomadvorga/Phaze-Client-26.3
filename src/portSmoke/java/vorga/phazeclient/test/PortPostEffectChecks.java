package vorga.phazeclient.test;

import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.motionblur.PostEffectShader;

/** Deliberately unregistered: native RenderSystem owns the shader cache, not the instance. */
final class PortPostEffectChecks {
    private final PostEffectShader effect = new PostEffectShader(Identifier.fromNamespaceAndPath("phazeclient", "color_correction"));
    private CompiledRenderPipeline previous;
    private int generation = -1;

    PortPostEffectChecks() {
        effect.declareUniformBlock("ColorCorrectionConfig", "Brightness", "Contrast", "Saturation",
                "Hue", "Gamma", "Temperature", "Vibrance");
        effect.setUniformValue("Contrast", 1f);
        effect.setUniformValue("Saturation", 1f);
        effect.setUniformValue("Gamma", 1f);
        verify(0);
    }

    void verify(int reloads) {
        effect.setUniformValue("Brightness", (reloads & 1) == 0 ? 0f : 0.01f);
        CompiledRenderPipeline before = PhazePipelines.compiled(PhazePipelines.COLOR_CORRECTION);
        if (before == null) throw new AssertionError("Native color-correction pipeline did not compile");
        if (generation >= 0 && reloads != generation && before == previous) {
            throw new AssertionError("Unregistered effect retained the previous shader cache after reload " + reloads);
        }
        if (reloads == generation && before != previous) {
            throw new AssertionError("Pipeline rebound inside the same shader cache");
        }
        effect.render(0);
        CompiledRenderPipeline first = PhazePipelines.compiled(PhazePipelines.COLOR_CORRECTION);
        effect.render(0);
        CompiledRenderPipeline second = PhazePipelines.compiled(PhazePipelines.COLOR_CORRECTION);
        if (before != first || first != second) {
            throw new AssertionError("Expected one compiled pipeline binding per native shader cache");
        }
        previous = second;
        generation = reloads;
    }
}
