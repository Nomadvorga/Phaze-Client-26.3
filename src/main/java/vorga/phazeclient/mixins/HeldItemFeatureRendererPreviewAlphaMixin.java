package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.HumanoidArm;
import com.mojang.math.Axis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.graphics.OldAnimations;

@Mixin(ItemInHandLayer.class)
public abstract class HeldItemFeatureRendererPreviewAlphaMixin {
    @Inject(
            method = "submitArmWithItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"
            ),
            require = 1
    )
    private void phaze$alignSwordBlockingThirdPerson(
            ArmedEntityRenderState entityState,
            ItemStackRenderState itemState,
            ItemStack stack,
            HumanoidArm arm,
            PoseStack matrices,
            SubmitNodeCollector queue,
            int light,
            CallbackInfo ci
    ) {
        if (entityState instanceof AvatarRenderState playerState) {
            OldAnimations mod = OldAnimations.getInstance();
            if (mod != null && mod.isEnabled() && mod.swordBlocking.isValue()) {
                boolean isMainArm = arm == playerState.mainArm;
                boolean isBlockingArm = isMainArm && (playerState.rightArmPose == HumanoidModel.ArmPose.BLOCK
                        || playerState.leftArmPose == HumanoidModel.ArmPose.BLOCK);
                if (isBlockingArm) {
                    float sign = arm == HumanoidArm.LEFT ? -1.0F : 1.0F;
                    matrices.rotate(Axis.XP.rotationDegrees(sign * 5.0F));
                    matrices.rotate(Axis.YP.rotationDegrees(sign * 30.0F));
                    matrices.rotate(Axis.ZP.rotationDegrees(sign * 25.0F));
                }
            }
        }
    }
}
