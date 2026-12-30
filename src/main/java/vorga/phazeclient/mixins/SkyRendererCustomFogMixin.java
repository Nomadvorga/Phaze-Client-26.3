package vorga.phazeclient.mixins;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.implement.features.modules.world.CustomFog;

@Mixin(SkyRenderer.class)
public class SkyRendererCustomFogMixin {
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "extractRenderState", require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    private float phaze$skyRain(float original) {
        return vorga.phazeclient.implement.features.modules.world.WeatherChanger.visualRain(original);
    }

    @Inject(method = "renderSunriseAndSunset", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$suppressSunriseGlow(CallbackInfo callback) {
        if (CustomFog.isSkyFogActive()) {
            callback.cancel();
        }
    }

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
