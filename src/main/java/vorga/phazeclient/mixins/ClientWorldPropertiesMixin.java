package vorga.phazeclient.mixins;

import vorga.phazeclient.implement.features.modules.other.TimeChanger;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLevel.ClientLevelData.class)
public class ClientWorldPropertiesMixin {
    @Inject(at = @At("TAIL"), method = "getDayTime", cancellable = true)
    private void getTimeOfDay(CallbackInfoReturnable<Long> ci) {
        if (TimeChanger.getInstance().isTimeOverrideActive()) {
            ci.setReturnValue((long) TimeChanger.getInstance().timeValue.getValue());
        }
    }
}
