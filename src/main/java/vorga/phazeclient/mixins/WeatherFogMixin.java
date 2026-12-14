package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.implement.features.modules.other.WeatherChanger;

@Mixin(AtmosphericFogEnvironment.class)
public abstract class WeatherFogMixin {
    @ModifyExpressionValue(method = {"getBaseColor", "updateRainFogState"}, require = 2,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    private float phaze$rain(float original) {
        return WeatherChanger.visualRain(original);
    }

    @ModifyExpressionValue(method = "getBaseColor", require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getThunderLevel(F)F"))
    private float phaze$thunder(float original) {
        WeatherChanger weather = WeatherChanger.getInstance();
        return weather.isWeatherOverrideActive() ? weather.getThunderGradient() : original;
    }
}
