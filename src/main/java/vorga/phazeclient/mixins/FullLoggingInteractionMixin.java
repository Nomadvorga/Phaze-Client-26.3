package vorga.phazeclient.mixins;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.api.system.logging.FullLog;
import vorga.phazeclient.api.system.logging.FullLogRuntime;

@Mixin(MultiPlayerGameMode.class)
public abstract class FullLoggingInteractionMixin {
    @Inject(method = "attack", at = @At("HEAD"), require = 1)
    private void phaze$fullLogAttack(Player player, Entity target, CallbackInfo ci) {
        if (!FullLog.isEnabled()) return;
        FullLog.event("ATTACK_ENTITY", "BEGIN " + FullLogRuntime.entity(target)
                + " attackerPos=" + player.position() + " distance=" + player.distanceTo(target)
                + " weapon=" + FullLogRuntime.item(player.getMainHandItem()));
    }

    @Inject(method = "attack", at = @At("RETURN"), require = 1)
    private void phaze$fullLogAttackReturn(Player player, Entity target, CallbackInfo ci) {
        if (FullLog.isEnabled()) FullLog.event("ATTACK_ENTITY", "RETURN " + FullLogRuntime.entity(target)
                + "; local call completed; server damage is not yet confirmed");
    }

    @Inject(method = {"startDestroyBlock", "continueDestroyBlock"}, at = @At("HEAD"), require = 1)
    private void phaze$fullLogMine(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (FullLog.isEnabled()) FullLog.event("BLOCK_ACTION", "BEGIN method=" + cir.getId() + " "
                + FullLogRuntime.block(pos) + " side=" + direction);
    }

    @Inject(method = {"startDestroyBlock", "continueDestroyBlock"}, at = @At("RETURN"), require = 1)
    private void phaze$fullLogMineReturn(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (FullLog.isEnabled()) FullLog.event("BLOCK_ACTION", "RETURN method=" + cir.getId()
                + " result=" + cir.getReturnValue() + " " + FullLogRuntime.block(pos));
    }

    @Inject(method = "destroyBlock", at = @At("RETURN"), require = 1)
    private void phaze$fullLogBreak(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (FullLog.isEnabled()) FullLog.event("BREAK_BLOCK", FullLogRuntime.block(pos) + " result=" + cir.getReturnValue());
    }

    @Inject(method = "stopDestroyBlock", at = @At("HEAD"), require = 1)
    private void phaze$fullLogCancelBreak(CallbackInfo ci) {
        if (FullLog.isEnabled()) FullLog.event("CANCEL_BLOCK_BREAKING", "called");
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), require = 1)
    private void phaze$fullLogUseBlock(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                      CallbackInfoReturnable<InteractionResult> cir) {
        if (FullLog.isEnabled()) FullLog.event("INTERACT_BLOCK", "BEGIN hand=" + hand + " "
                + FullLogRuntime.target(hit) + " item=" + FullLogRuntime.item(player.getItemInHand(hand)));
    }

    @Inject(method = "useItemOn", at = @At("RETURN"), require = 1)
    private void phaze$fullLogUseBlockReturn(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                            CallbackInfoReturnable<InteractionResult> cir) {
        if (FullLog.isEnabled()) FullLog.event("INTERACT_BLOCK", "RETURN result=" + cir.getReturnValue()
                + " hand=" + hand + " " + FullLogRuntime.target(hit));
    }

    @Inject(method = "useItem", at = @At("HEAD"), require = 1)
    private void phaze$fullLogUseItem(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (FullLog.isEnabled()) FullLog.event("INTERACT_ITEM", "BEGIN hand=" + hand
                + " item=" + FullLogRuntime.item(player.getItemInHand(hand)));
    }

    @Inject(method = "useItem", at = @At("RETURN"), require = 1)
    private void phaze$fullLogUseItemReturn(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (FullLog.isEnabled()) FullLog.event("INTERACT_ITEM", "RETURN hand=" + hand + " result=" + cir.getReturnValue());
    }

    @Inject(method = "interact", at = @At("HEAD"), require = 1)
    private void phaze$fullLogUseEntityAt(Player player, Entity target, EntityHitResult hit, InteractionHand hand,
                                         CallbackInfoReturnable<InteractionResult> cir) {
        if (FullLog.isEnabled()) FullLog.event(hit == null ? "INTERACT_ENTITY" : "INTERACT_ENTITY_AT",
                "BEGIN hand=" + hand + " " + (hit == null ? FullLogRuntime.entity(target) : FullLogRuntime.target(hit)));
    }

    @Inject(method = "handleContainerInput", at = @At("HEAD"), require = 1)
    private void phaze$fullLogSlot(int syncId, int slotId, int button, ContainerInput action, Player player, CallbackInfo ci) {
        if (FullLog.isEnabled()) FullLog.event("INVENTORY_ACTION", "syncId=" + syncId + " slot=" + slotId
                + " button=" + button + " action=" + action + " cursor=" + FullLogRuntime.item(player.containerMenu.getCarried()));
    }

    @Inject(method = "releaseUsingItem", at = @At("HEAD"), require = 1)
    private void phaze$fullLogStopUse(Player player, CallbackInfo ci) {
        if (FullLog.isEnabled()) FullLog.event("STOP_USING_ITEM", "active=" + FullLogRuntime.item(player.getUseItem())
                + " using=" + player.isUsingItem());
    }
}
