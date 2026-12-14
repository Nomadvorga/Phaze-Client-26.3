package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.implement.features.modules.other.WeatherChanger;

/** Limit overrides to weather columns and local splash particles/sounds. Biomes are shared with the integrated server. */
@Mixin({WeatherEffectRenderer.class, ClientLevel.class})
public abstract class WeatherVisualsMixin {
    @ModifyExpressionValue(method = {"extractRenderState", "tickWeatherEffects"}, require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    private float phaze$intensity(float original) {
        return WeatherChanger.visualRain(original);
    }

    @ModifyExpressionValue(method = {"extractRenderState", "tickWeatherEffects"}, require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation phaze$precipitation(Biome.Precipitation original) {
        WeatherChanger weather = WeatherChanger.getInstance();
        if (!weather.isWeatherOverrideActive()) return original;
        return switch (weather.weatherType.getSelected()) {
            case "Snow" -> Biome.Precipitation.SNOW;
            case "Rain", "Thunder" -> Biome.Precipitation.RAIN;
            case "Clear" -> Biome.Precipitation.NONE;
            default -> original;
        };
    }
}
