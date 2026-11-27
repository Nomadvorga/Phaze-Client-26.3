package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.features.modules.other.OldAnimations;

/**
 * Vanilla held-item features write their own vertex colors and therefore
 * ignore the shader alpha used by the cosmetics player preview. Wrapping only
 * that feature's consumer keeps the item on the exact same fade curve as the
 * player without touching normal world rendering.
 */
@Mixin(ItemInHandLayer.class)
public abstract class HeldItemFeatureRendererPreviewAlphaMixin {
    @ModifyVariable(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;FF)V",
            at = @At("HEAD"),
            argsOnly = true
    )
    private MultiBufferSource phaze$fadePreviewHeldItem(MultiBufferSource original) {
        if (!CosmeticsRenderer.isRenderingPreview()) return original;
        float alpha = CosmeticsRenderer.previewAlpha();
        if (alpha >= 0.999F) return original;
        return layer -> new AlphaVertexConsumer(original.getBuffer(layer), alpha);
    }

    @Inject(
            method = "renderArmWithItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V"
            )
    )
    private void phaze$alignSwordBlockingThirdPerson(
            ArmedEntityRenderState entityState,
            ItemStackRenderState itemState,
            HumanoidArm arm,
            PoseStack matrices,
            MultiBufferSource vertexConsumers,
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
                    matrices.mulPose(Axis.XP.rotationDegrees(sign * 5.0F));
                    matrices.mulPose(Axis.YP.rotationDegrees(sign * 30.0F));
                    matrices.mulPose(Axis.ZP.rotationDegrees(sign * 25.0F));
                }
            }
        }
    }

    private static final class AlphaVertexConsumer implements VertexConsumer {
        private final VertexConsumer delegate;
        private final float alpha;

        private AlphaVertexConsumer(VertexConsumer delegate, float alpha) {
            this.delegate = delegate;
            this.alpha = alpha;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            delegate.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            delegate.setColor(red, green, blue, Math.round(alpha * this.alpha));
            return this;
        }

        @Override
        public VertexConsumer setColor(int argb) {
            int sourceAlpha = argb >>> 24;
            int fadedAlpha = Math.round(sourceAlpha * alpha);
            delegate.setColor((argb & 0x00FFFFFF) | (fadedAlpha << 24));
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            delegate.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            delegate.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            delegate.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            delegate.setNormal(x, y, z);
            return this;
        }
    }
}
