package vorga.phazeclient.mixins;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.NoRender;
import vorga.phazeclient.implement.features.modules.other.WeatherChanger;

/** Suppress rain and snow columns for NoRender Particles, Rain or WeatherChanger Clear. */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void phaze$cancelWeatherIfClear(ClientLevel level, float partialTicks, Vec3 cameraPos, WeatherRenderState renderState,
                                            CallbackInfo ci) {
        NoRender noRender = NoRender.getInstance();
        boolean hide = noRender != null && noRender.shouldHidePrecipitation();
        if (!hide) {
            WeatherChanger weatherChanger = WeatherChanger.getInstance();
            hide = weatherChanger.isWeatherOverrideActive() && weatherChanger.weatherType.getSelected().equals("Clear");
        }
        if (hide) {
            renderState.reset();
            ci.cancel();
        }
    }
}
