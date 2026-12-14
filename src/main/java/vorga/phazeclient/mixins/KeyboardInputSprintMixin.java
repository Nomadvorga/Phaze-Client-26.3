package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;
import vorga.phazeclient.implement.features.modules.other.AutoSprint;
import vorga.phazeclient.implement.features.modules.other.ShiftTap;

@Mixin(KeyboardInput.class)
public abstract class KeyboardInputSprintMixin {
    @ModifyExpressionValue(method = "tick", require = 1, allow = 1,
            slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;keyShift:Lnet/minecraft/client/KeyMapping;"),
                    to = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;keySprint:Lnet/minecraft/client/KeyMapping;")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z"))
    private boolean phaze$sneakInput(boolean held) {
        return ShiftTap.getInstance().sampleSneak() || held;
    }

    // Apply automatic sprint only to the movement sample. The key binding belongs to the player.
    @ModifyExpressionValue(method = "tick", require = 1, allow = 1,
            slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;keySprint:Lnet/minecraft/client/KeyMapping;")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z"))
    private boolean phaze$sprintInput(boolean held) {
        return held || AutoSprint.getInstance().isEnabled();
    }
}
