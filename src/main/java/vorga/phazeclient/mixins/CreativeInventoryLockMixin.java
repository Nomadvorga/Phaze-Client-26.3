package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.LockSlot;

@Mixin(CreativeModeInventoryScreen.class)
public abstract class CreativeInventoryLockMixin {
    // Creative removes items locally before sending the drop to the server.
    @Inject(method = "slotClicked", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$protectDrop(Slot slot, int slotId, int button, ContainerInput action, CallbackInfo ci) {
        if (action != ContainerInput.THROW || slot == null) return;
        var player = Minecraft.getInstance().player;
        if (player == null || slot.container != player.getInventory()) return;
        LockSlot lock = LockSlot.getInstance();
        int index = slot.getContainerSlot();
        if (((CreativeModeInventoryScreen) (Object) this).isInventoryOpen()) {
            if (index == InventoryMenu.SHIELD_SLOT) {
                if (lock.isOffhandLocked()) ci.cancel();
                return;
            }
            index -= InventoryMenu.USE_ROW_SLOT_START;
        }
        if (lock.isHotbarSlotLocked(index)) ci.cancel();
    }
}
