package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.OldAnimations;

/** Third-person sword blocking of {@link OldAnimations}: turns the item in the blocking arm. */
@Mixin(ItemInHandLayer.class)
public abstract class HeldItemFeatureRendererMixin {
    @Inject(
            method = "submitArmWithItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"
            )
    )
    private void phaze$alignSwordBlockingThirdPerson(
            ArmedEntityRenderState entityState,
            ItemStackRenderState itemState,
            ItemStack itemStack,
            HumanoidArm arm,
            PoseStack matrices,
            SubmitNodeCollector collector,
            int light,
            CallbackInfo ci
    ) {
        if (entityState instanceof AvatarRenderState playerState) {
            OldAnimations mod = OldAnimations.getInstance();
            if (mod != null && mod.isEnabled() && mod.swordBlocking.isValue()) {
                boolean isMainArm = (arm == playerState.mainArm);
                boolean isBlockingArm = isMainArm && (playerState.rightArmPose == HumanoidModel.ArmPose.BLOCK
                        || playerState.leftArmPose == HumanoidModel.ArmPose.BLOCK);
                if (isBlockingArm) {
                    float sign = (arm == HumanoidArm.LEFT) ? -1.0F : 1.0F;
                    // Chosen optimal F5 sword blocking angles: X=5, Y=30, Z=25
                    matrices.rotate(Axis.XP.rotationDegrees(sign * 5.0F));
                    matrices.rotate(Axis.YP.rotationDegrees(sign * 30.0F));
                    matrices.rotate(Axis.ZP.rotationDegrees(sign * 25.0F));
                }
            }
        }
    }
}
