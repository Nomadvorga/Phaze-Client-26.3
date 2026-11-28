package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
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
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.ChangeHand;
import vorga.phazeclient.implement.features.modules.other.NoRender;
import vorga.phazeclient.implement.features.modules.other.OldAnimations;

/**
 * Consolidated {@link FirstPersonHandsAndItemsRenderer} mixin:
 * <ul>
 *   <li><b>Hand tweaks:</b> offset + scale on first-person items (ChangeHand).</li>
 *   <li><b>No hand sway:</b> camera-following rotation suppression (ChangeHand).</li>
 *   <li><b>Old Animations:</b> 1.7 BlockHit, 1.7 Sword Blocking, 1.7/1.8 Swing,
 *       1.7 Eating, and offhand shield lowering.</li>
 * </ul>
 * No Re-Equip lives in {@link FirstPersonHandsAndItemsMixin}.
 */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class HeldItemRendererMixin {

    @Inject(
            method = "submitArmWithItem",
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
        // Keep the existing item-only behavior: maps and empty hands have separate render paths.
        if (item.isEmpty() || item.has(DataComponents.MAP_ID)) {
            return;
        }
        // Offset in view space, before swing/use rotations can rotate the slider axes.
        mod.applyHandOffset(matrices, hand == InteractionHand.MAIN_HAND, player.mainArm);
    }

    @Inject(
            method = "submitArmWithItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"
            )
    )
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

        // --- Render Tweaks: Lower Shield ---
        NoRender noRender = NoRender.getInstance();
        if (noRender != null && noRender.isEnabled() && !isMain && item.getItem() instanceof ShieldItem && noRender.lowerShield.isValue()) {
            matrices.translate(0.0F, -0.2F, 0.0F);
            matrices.scale(0.85F, 0.85F, 0.85F);
        }

        // --- Old Animations extras (1.7 Rod, 1.7 Bow) ---
        OldAnimations oldAnim = OldAnimations.getInstance();
        if (oldAnim != null && oldAnim.isEnabled()) {
            if (isMain && item.getItem() instanceof FishingRodItem && oldAnim.oldRod.isValue()) {
                matrices.translate(xSign * -0.05F, 0.05F, -0.05F);
                matrices.rotate(Axis.YP.rotationDegrees(xSign * 8.0F));
                matrices.rotate(Axis.XP.rotationDegrees(8.0F));
            }
            if (oldAnim.oldBow.isValue() && item.is(Items.BOW) && player.isUsingItem) {
                // Slightly turn bow outward to the right without pushing it too far off-screen
                matrices.rotate(Axis.YP.rotationDegrees(xSign * 25.0F));
                matrices.translate(xSign * 0.02F, 0.0F, 0.0F);
            }
        }

        // --- Change Hand Scale (item-local, after the animation pose) ---
        ChangeHand mod = ChangeHand.getInstance();
        if (mod == null || !mod.isEnabled()) {
            return;
        }
        mod.applyHandScale(matrices, isMain);
    }

    @ModifyExpressionValue(
            method = "submitArmWithItem",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;isUsingItem:Z"
            )
    )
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
    )
    private boolean phaze$skipHandSway(PoseStack instance, Axis axis, float degrees) {
        ChangeHand mod = ChangeHand.getInstance();
        if (mod == null || !mod.isEnabled() || !mod.noHandSway.isValue()) {
            return true;
        }
        return false;
    }

    // =========================================================================
    // Old Animations: 1.7 BlockHit, Sword Blocking, 1.7 Swing
    // =========================================================================

    // Vanilla only calls swingArm while a swing is running, so the block pose is applied where the idle item
    // reads the current swing; returning null skips the vanilla swing that would follow.
    @ModifyExpressionValue(
            method = "submitArmWithItem",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;currentSwing:Lnet/minecraft/world/entity/LivingEntity$SwingDescription;"
            )
    )
    private LivingEntity.SwingDescription phaze$applySwordBlock(
            LivingEntity.SwingDescription original,
            @Local(argsOnly = true) PlayerRenderState playerState,
            @Local(argsOnly = true) InteractionHand hand,
            @Local(argsOnly = true, ordinal = 2) float swingProgress,
            @Local(argsOnly = true) PoseStack matrices
    ) {
        if (hand != InteractionHand.MAIN_HAND || !OldAnimations.isSwordBlockingActive(Minecraft.getInstance().player)) {
            return original;
        }
        int armSign = playerState.avatarRenderState.mainArm == HumanoidArm.RIGHT ? 1 : -1;
        OldAnimations.renderSwordBlock(matrices, armSign, swingProgress);
        return null;
    }

    @Inject(method = "swingArm", at = @At("HEAD"), cancellable = true)
    private void phaze$handleOldSwing(
            float swingProgress,
            PoseStack matrices,
            int armSign,
            HumanoidArm arm,
            CallbackInfo ci
    ) {
        OldAnimations mod = OldAnimations.getInstance();
        if (mod == null || !mod.isEnabled()) {
            return;
        }

        if (mod.oldSwing.isValue() && swingProgress > 0.0F) {
            ci.cancel();
            OldAnimations.renderOldSwing(matrices, armSign, swingProgress);
        }
    }
}
