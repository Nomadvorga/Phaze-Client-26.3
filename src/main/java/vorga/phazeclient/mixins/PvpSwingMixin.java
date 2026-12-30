package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.hud.PvpMeleeHud;

@Mixin(Minecraft.class)
public abstract class PvpSwingMixin {
    // Ignore early returns, such as clicks discarded during the vanilla miss cooldown.
    @Inject(method = "startAttack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z"))
    private void phaze$observeSwing(CallbackInfoReturnable<Boolean> cir) {
        PvpMeleeHud.getInstance().onSwing((Minecraft) (Object) this);
    }
}
