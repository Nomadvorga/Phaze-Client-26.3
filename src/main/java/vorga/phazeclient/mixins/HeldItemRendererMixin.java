package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.graphics.ChangeHand;
import vorga.phazeclient.implement.features.modules.graphics.NoRender;
import vorga.phazeclient.implement.features.modules.graphics.OldAnimations;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class HeldItemRendererMixin {
    @Unique private boolean phaze$replacedDefaultSwing;

    @Inject(
            method = "submitArmWithItem(Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/level/FirstPersonHandsAndItemsRenderState;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V",
                    ordinal = 0,
                    shift = At.Shift.AFTER
            ),
            require = 1
    )
    private void phaze$applyHandOffset(
            PlayerRenderState playerState,
            FirstPersonHandsAndItemsRenderState state,
            float tickDelta,
            float pitch,
            InteractionHand hand,
            float swingProgress,
            ItemStack item,
            float equipProgress,
            PoseStack matrices,
            SubmitNodeCollector collector,
            int light,
            CallbackInfo ci
    ) {
        AvatarRenderState player = playerState.avatarRenderState;
        ChangeHand mod = ChangeHand.getInstance();
        if (mod == null || !mod.isEnabled()) {
            return;
        }
        if (item.isEmpty() || item.has(DataComponents.MAP_ID)) {
            return;
        }
        mod.applyHandOffset(matrices, hand == InteractionHand.MAIN_HAND, player.mainArm);
    }

    @Inject(
            method = "submitArmWithItem(Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/level/FirstPersonHandsAndItemsRenderState;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"
            )
    , require = 1)
    private void phaze$applyHandTweaks(
            PlayerRenderState playerState,
            FirstPersonHandsAndItemsRenderState state,
            float tickDelta,
            float pitch,
            InteractionHand hand,
            float swingProgress,
            ItemStack item,
            float equipProgress,
            PoseStack matrices,
            SubmitNodeCollector collector,
            int light,
            CallbackInfo ci
    ) {
        AvatarRenderState player = playerState.avatarRenderState;
        float xSign = (player.mainArm == HumanoidArm.LEFT) ? -1.0f : 1.0f;
        boolean isMain = (hand == InteractionHand.MAIN_HAND);

        NoRender noRender = NoRender.getInstance();
        if (noRender != null && noRender.isEnabled() && !isMain && item.getItem() instanceof ShieldItem && noRender.lowerShield.isValue()) {
            matrices.translate(0.0F, -0.2F, 0.0F);
            matrices.scale(0.85F, 0.85F, 0.85F);
        }

        OldAnimations oldAnim = OldAnimations.getInstance();
        if (oldAnim != null && oldAnim.isEnabled()) {
            if (isMain && item.getItem() instanceof FishingRodItem && oldAnim.oldRod.isValue()) {
                matrices.translate(xSign * -0.05F, 0.05F, -0.05F);
                matrices.rotate(Axis.YP.rotationDegrees(xSign * 8.0F));
                matrices.rotate(Axis.XP.rotationDegrees(8.0F));
            }
            if (oldAnim.oldBow.isValue() && item.is(Items.BOW) && player.isUsingItem) {
                matrices.rotate(Axis.YP.rotationDegrees(xSign * 25.0F));
                matrices.translate(xSign * 0.02F, 0.0F, 0.0F);
            }
        }

        ChangeHand mod = ChangeHand.getInstance();
        if (mod == null || !mod.isEnabled()) {
            return;
        }
        mod.applyHandScale(matrices, isMain);
    }

    @ModifyExpressionValue(
            method = "submitArmWithItem(Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/level/FirstPersonHandsAndItemsRenderState;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;isUsingItem:Z"
            )
    , require = 2)
    private boolean phaze$suppressShieldUsing(
            boolean original,
            @Local(argsOnly = true) InteractionHand hand,
            @Local(argsOnly = true) ItemStack item
    ) {
        if (original && hand == InteractionHand.OFF_HAND && item.getItem() instanceof ShieldItem) {
            if (OldAnimations.isSwordBlockingActive(Minecraft.getInstance().player)) {
                return false;
            }
        }
        return original;
    }

    @WrapWithCondition(
            method = "submitHandsWithItems",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vertex/PoseStack;rotateDegrees(Lcom/mojang/math/Axis;F)V"
            )
    , require = 1)
    private boolean phaze$skipHandSway(PoseStack instance, Axis axis, float degrees) {
        ChangeHand mod = ChangeHand.getInstance();
        if (mod == null || !mod.isEnabled() || !mod.noHandSway.isValue()) {
            return true;
        }
        return false;
    }


    @WrapOperation(
            method = "submitArmWithItem(Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/level/FirstPersonHandsAndItemsRenderState;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;applyItemArmTransform(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/HumanoidArm;F)V",
                    ordinal = 4), require = 1)
    private void phaze$oldDefaultPose(FirstPersonHandsAndItemsRenderer instance, PoseStack matrices,
                                     HumanoidArm arm, float equipProgress, Operation<Void> original,
                                     @Local(argsOnly = true) PlayerRenderState playerState,
                                     @Local(argsOnly = true) InteractionHand hand,
                                     @Local(argsOnly = true, ordinal = 2) float swingProgress) {
        AvatarRenderState player = playerState.avatarRenderState;
        OldAnimations mod = OldAnimations.getInstance();
        boolean blocking = arm == player.mainArm && OldAnimations.isSwordBlockingActive(Minecraft.getInstance().player);
        boolean swingingThisHand = mod != null && mod.isEnabled() && mod.oldSwing.isValue()
                && swingProgress > 0.0F && player.currentSwing != null && hand == player.currentSwing.hand();
        if (blocking || swingingThisHand) {
            int armSign = arm == HumanoidArm.RIGHT ? 1 : -1;
            if (blocking) OldAnimations.renderSwordBlock(matrices, arm, armSign, equipProgress, swingProgress);
            else OldAnimations.renderOldSwing(matrices, arm, armSign, swingProgress, equipProgress);
            phaze$replacedDefaultSwing = true;
            return;
        }
        original.call(instance, matrices, arm, equipProgress);
    }

    @Inject(method = "swingArm", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$skipReplacedSwing(float swingProgress, PoseStack matrices, int armSign, HumanoidArm arm, CallbackInfo ci) {
        if (!phaze$replacedDefaultSwing) return;
        phaze$replacedDefaultSwing = false;
        ci.cancel();
    }

    @Inject(method = "submitArmWithItem", at = @At("TAIL"))
    private void phaze$clearReplacedSwing(CallbackInfo ci) {
        phaze$replacedDefaultSwing = false;
    }
}
