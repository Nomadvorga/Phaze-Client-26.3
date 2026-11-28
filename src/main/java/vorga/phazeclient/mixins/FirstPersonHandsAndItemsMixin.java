package vorga.phazeclient.mixins;

import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.other.OldAnimations;

/**
 * Old Animations: No Re-Equip.
 */
@Mixin(FirstPersonHandsAndItems.class)
public abstract class FirstPersonHandsAndItemsMixin {

    @Inject(method = "shouldInstantlyReplaceVisibleItem", at = @At("HEAD"), cancellable = true)
    private void phaze$noReEquipOnSwap(ItemStack from, ItemStack to, LocalPlayer player, CallbackInfoReturnable<Boolean> cir) {
        OldAnimations mod = OldAnimations.getInstance();
        if (mod != null && mod.isEnabled() && mod.noReEquip.isValue()) {
            if (from.is(to.getItem())) {
                cir.setReturnValue(true);
            }
        }
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/player/LocalPlayer;getItemSwapScale(F)F"
            )
    )
    private float phaze$noReEquipOnAttackCooldown(LocalPlayer player, float baseTime) {
        OldAnimations mod = OldAnimations.getInstance();
        if (mod != null && mod.isEnabled() && mod.noReEquip.isValue()) {
            return 1.0F;
        }
        return player.getItemSwapScale(baseTime);
    }
}
