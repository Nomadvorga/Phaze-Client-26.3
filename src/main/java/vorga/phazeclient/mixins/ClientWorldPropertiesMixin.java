package vorga.phazeclient.mixins;

import vorga.phazeclient.implement.features.modules.world.TimeChanger;
import net.minecraft.client.ClientClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientClockManager.ClientClockInstance.class)
public class ClientWorldPropertiesMixin {
    @Inject(at = @At("TAIL"), method = "totalTicks", cancellable = true, require = 1)
    private void getTimeOfDay(CallbackInfoReturnable<Long> ci) {
        ci.setReturnValue(TimeChanger.getInstance().displayTime(ci.getReturnValue()));
    }
}
