package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.other.WeatherChanger;

@Mixin(Level.class)
public abstract class WorldMixin {
    @Shadow @Final public boolean isClientSide;
    @Shadow protected float rainLevel;
    @Shadow protected float thunderLevel;

    @ModifyReturnValue(method = "getRainLevel", at = @At("RETURN"))
    private float getRainGradient(float original) {
        if (!isClientSide) {
            return original;
        }
        WeatherChanger weatherChanger = WeatherChanger.getInstance();
        if (weatherChanger.isWeatherOverrideActive()) {
            String weatherType = weatherChanger.weatherType.getSelected();
            if (weatherType.equals("Clear")) {
                return 0.0f;
            }
            if (weatherType.equals("Rain") || weatherType.equals("Thunder") || weatherType.equals("Snow")) {
                return weatherChanger.getRainGradient();
            }
        }
        return original;
    }

    @ModifyReturnValue(method = "getThunderLevel", at = @At("RETURN"))
    private float getThunderGradient(float original) {
        if (!isClientSide) {
            return original;
        }
        WeatherChanger weatherChanger = WeatherChanger.getInstance();
        if (weatherChanger.isWeatherOverrideActive()) {
            return weatherChanger.weatherType.getSelected().equals("Thunder") ? weatherChanger.getThunderGradient() : 0.0f;
        }
        return original;
    }

    @Inject(method = "isRaining", at = @At("HEAD"), cancellable = true)
    private void isRaining(CallbackInfoReturnable<Boolean> cir) {
        if (!isClientSide) {
            return;
        }
        WeatherChanger weatherChanger = WeatherChanger.getInstance();
        if (weatherChanger.isWeatherOverrideActive()) {
            String weatherType = weatherChanger.weatherType.getSelected();
            cir.setReturnValue(weatherType.equals("Rain") || weatherType.equals("Thunder") || weatherType.equals("Snow"));
            cir.cancel();
        }
    }

    @Inject(method = "isThundering", at = @At("HEAD"), cancellable = true)
    private void isThundering(CallbackInfoReturnable<Boolean> cir) {
        if (!isClientSide) {
            return;
        }
        WeatherChanger weatherChanger = WeatherChanger.getInstance();
        if (weatherChanger.isWeatherOverrideActive()) {
            cir.setReturnValue(weatherChanger.weatherType.getSelected().equals("Thunder"));
            cir.cancel();
        }
    }
}
