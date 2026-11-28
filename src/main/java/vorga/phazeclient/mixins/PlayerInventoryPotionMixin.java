package vorga.phazeclient.mixins;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.other.AutoEat;
import vorga.phazeclient.implement.features.modules.other.LockSlot;
import vorga.phazeclient.implement.features.modules.other.PotionAuto;

@Mixin(Inventory.class)
public class PlayerInventoryPotionMixin {

    @Shadow
    private int selected;

    @Inject(method = "setSelectedSlot", at = @At("HEAD"), cancellable = true)
    private void phaze$onSetSelectedSlot(int slot, CallbackInfo ci) {
        PotionAuto potionAuto = PotionAuto.getInstance();
        if (potionAuto != null && potionAuto.isEnabled() && potionAuto.isDrinking()) {
            int lockedSlot = potionAuto.getLockedHotbarSlot();
            if (lockedSlot >= 0 && slot != lockedSlot) {
                this.selected = lockedSlot;
                ci.cancel();
                return;
            }
        }

        // Auto Eat lock: while we're mid-bite the player isn't allowed to
        // swap hotbar slots (number keys / scroll wheel both end up here).
        // AutoEat itself sidesteps this guard because it writes the field
        // directly via inventory.selectedSlot = slot, so internal swaps to
        // the food slot still go through.
        AutoEat autoEat = AutoEat.getInstance();
        if (autoEat != null && autoEat.isAutoEating()) {
            ci.cancel();
        }
    }

    @Inject(method = "removeFromSelected", at = @At("HEAD"), cancellable = true)
    private void phaze$onDropSelectedItem(boolean entireStack, CallbackInfoReturnable<ItemStack> cir) {
        LockSlot lockSlot = LockSlot.getInstance();
        if (lockSlot != null && lockSlot.isHotbarSlotLocked(this.selected)) {
            cir.setReturnValue(ItemStack.EMPTY);
        }
    }
}
