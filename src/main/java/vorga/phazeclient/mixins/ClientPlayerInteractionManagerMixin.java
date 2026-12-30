package vorga.phazeclient.mixins;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import vorga.phazeclient.implement.features.modules.hud.ReachHud;
import vorga.phazeclient.implement.features.modules.chat.AutoGG;
import vorga.phazeclient.implement.features.modules.graphics.ChangeHand;
import vorga.phazeclient.implement.features.modules.hud.HealthIndicator;
import vorga.phazeclient.implement.features.modules.inventory.LockSlot;
import vorga.phazeclient.implement.features.modules.input.ShiftTap;

@Mixin(MultiPlayerGameMode.class)
public class ClientPlayerInteractionManagerMixin {
    @Inject(method = "attack", at = @At("HEAD"))
    private void phaze$recordReach(Player player, Entity target, CallbackInfo ci) {
        ReachHud reachHud = ReachHud.getInstance();
        if (reachHud.isEnabled()) {
            reachHud.recordHitDistance(player, target);
        }

        if (target != player) ShiftTap.getInstance().triggerShiftTap();

        if (target instanceof Player victim && !victim.equals(player)) {
            AutoGG autoGG = AutoGG.getInstance();
            if (autoGG != null) {
                autoGG.recordAttack(victim);
            }
            HealthIndicator healthIndicator = HealthIndicator.getInstance();
            if (healthIndicator != null) {
                healthIndicator.recordAttack(victim);
            }
        }

        ChangeHand changeHand = ChangeHand.getInstance();
        if (changeHand != null) {
            changeHand.onAttackEntity();
        }
    }


    @Inject(method = "useItem", at = @At("HEAD"))
    private void phaze$onInteractItem(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        vorga.phazeclient.implement.features.modules.hud.TrapTimer trapTimer =
                vorga.phazeclient.implement.features.modules.hud.TrapTimer.getInstance();
        if (trapTimer != null) {
            trapTimer.onItemUse(player, hand);
        }
    }

    @Inject(method = "startDestroyBlock", at = @At("HEAD"))
    private void phaze$onAttackBlock(net.minecraft.core.BlockPos pos, net.minecraft.core.Direction direction, CallbackInfoReturnable<Boolean> cir) {
        vorga.phazeclient.implement.features.modules.inventory.PickaxeNotifier notifications =
                vorga.phazeclient.implement.features.modules.inventory.PickaxeNotifier.getInstance();
        if (notifications != null) {
            notifications.onAttackBlock();
        }
    }

    @Inject(method = "handleContainerInput", at = @At("HEAD"), cancellable = true)
    private void phaze$onClickSlot(int syncId, int slotId, int button, ContainerInput actionType, Player player, CallbackInfo ci) {
        if (actionType != ContainerInput.THROW) {
            return;
        }

        LockSlot lockSlot = LockSlot.getInstance();
        if (lockSlot == null || !lockSlot.isEnabled()) {
            return;
        }

        if (slotId >= 36 && slotId <= 44) {
            int hotbarIndex = slotId - 36;
            if (lockSlot.isHotbarSlotLocked(hotbarIndex)) {
                ci.cancel();
            }
        } else if (slotId == 45) {
            if (lockSlot.isOffhandLocked()) {
                ci.cancel();
            }
        }
    }

    @Inject(method = "dropItem", at = @At("HEAD"), cancellable = true)
    private void phaze$onDropSelectedItem(LocalPlayer player, boolean entireStack, CallbackInfo ci) {
        LockSlot lockSlot = LockSlot.getInstance();
        if (lockSlot == null || !lockSlot.isEnabled()) {
            return;
        }
        if (lockSlot.isHotbarSlotLocked(player.getInventory().getSelectedSlot())) {
            ci.cancel();
        }
    }
}
