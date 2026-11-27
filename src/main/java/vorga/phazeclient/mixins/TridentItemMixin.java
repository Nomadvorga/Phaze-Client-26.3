package vorga.phazeclient.mixins;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.other.WeatherChanger;

@Mixin(TridentItem.class)
public class TridentItemMixin {
    @Inject(method = "releaseUsing", at = @At("HEAD"), cancellable = true)
    private void onStoppedUsing(ItemStack stack, Level world, LivingEntity user, int remainingUseTicks, CallbackInfoReturnable<Boolean> cir) {
        if (user instanceof Player) {
            WeatherChanger weatherChanger = WeatherChanger.getInstance();
            if (weatherChanger.isWeatherOverrideActive()) {
                String weatherType = weatherChanger.weatherType.getSelected();
                if (weatherType.equals("Thunder") || weatherType.equals("Rain")) {
                    cir.setReturnValue(false);
                }
            }
        }
    }
}
