package vorga.phazeclient.mixins;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.implement.features.modules.other.CustomFog;

/**
 * Custom Fog with "affect sky": vanilla's sky shader only knows a fog end, so the sky disc and the dark disc
 * are drawn with a pipeline that fogs them over the module's own start..end range.
 */
@Mixin(SkyRenderer.class)
public class SkyRendererCustomFogMixin {

    @ModifyArg(
            method = {"renderSkyDisc", "renderDarkDisc"},
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;getCompiledPipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;"
            )
    )
    private RenderPipeline phaze$customFogSky(RenderPipeline pipeline) {
        if (CustomFog.isSkyFogActive() && PhazePipelines.compiled(PhazePipelines.SKY_CUSTOM_FOG) != null) {
            return PhazePipelines.SKY_CUSTOM_FOG;
        }
        return pipeline;
    }
}
