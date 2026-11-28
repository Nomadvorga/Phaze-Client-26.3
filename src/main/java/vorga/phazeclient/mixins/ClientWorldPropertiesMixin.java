package vorga.phazeclient.mixins;

import vorga.phazeclient.implement.features.modules.other.TimeChanger;
import net.minecraft.client.ClientClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every client clock reads the chosen time while the override is on: the sky, the sun and time displays follow it. */
@Mixin(ClientClockManager.ClientClockInstance.class)
public class ClientWorldPropertiesMixin {
    @Inject(at = @At("TAIL"), method = "totalTicks", cancellable = true)
    private void getTimeOfDay(CallbackInfoReturnable<Long> ci) {
        if (TimeChanger.getInstance().isTimeOverrideActive()) {
            ci.setReturnValue((long) TimeChanger.getInstance().timeValue.getValue());
        }
    }
}
