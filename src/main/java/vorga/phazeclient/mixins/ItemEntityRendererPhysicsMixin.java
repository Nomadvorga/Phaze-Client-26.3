package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.itemphysics.ItemPhysicsManager;
import vorga.phazeclient.implement.features.modules.other.ItemPhysics;

@Mixin(ItemEntityRenderer.class)
public class ItemEntityRendererPhysicsMixin {

    @Shadow
    @Final
    private RandomSource random;

    @Unique
    private int phaze$currentEntityId = -1;

    @Unique
    private boolean phaze$currentIsBlock = false;

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;F)V", at = @At("TAIL"))
    private void captureEntityId(ItemEntity entity, ItemEntityRenderState state, float tickDelta, CallbackInfo ci) {
        if (ItemPhysics.getInstance().isEnabled()) {
            phaze$currentEntityId = entity.getId();
            phaze$currentIsBlock = !state.item.isEmpty() && state.item.isGui3d();
            ItemPhysicsManager.getInstance().updateRotation(entity, phaze$currentIsBlock);
        }
    }

    @Inject(method = "render(Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At("HEAD"), cancellable = true)
    private void applyPhysics(ItemEntityRenderState state, PoseStack matrixStack, MultiBufferSource vcp, int light, CallbackInfo ci) {
        if (!ItemPhysics.getInstance().isEnabled()) return;
        if (phaze$currentEntityId < 0) return;
        if (state.item.isEmpty()) return;

        ItemPhysicsManager.ItemPhysicsData data = ItemPhysicsManager.getInstance().getItemData(phaze$currentEntityId);
        if (data == null) return;

        matrixStack.pushPose();

        random.setSeed(state.seed);
        boolean isBlock = state.item.isGui3d();

        // Lay flat: rotate 90 degrees on X axis
        matrixStack.mulPose(Axis.XP.rotationDegrees(90.0f));
        // Apply Y rotation (entity yaw)
        matrixStack.mulPose(Axis.ZP.rotationDegrees(data.yRot));

        float scaleY = state.item.transform().scale.y();

        if (isBlock) {
            // Block items: offset down and apply rotation around center
            matrixStack.translate(0.0f, -0.2f, -0.08f);
            matrixStack.translate(0.0f, scaleY, 0.0f);
            matrixStack.mulPose(Axis.YP.rotationDegrees(data.xRot));
            matrixStack.translate(0.0f, -scaleY, 0.0f);
        } else {
            // Flat items: small offset
            matrixStack.translate(0.0f, 0.0f, -0.04f);
            matrixStack.mulPose(Axis.YP.rotationDegrees(data.xRot));
        }

        int renderedAmount = state.count;

        if (!isBlock) {
            float f7 = -0.0f * (renderedAmount - 1) * 0.5f;
            float f8 = -0.0f * (renderedAmount - 1) * 0.5f;
            float f9 = -0.09375f * (renderedAmount - 1) * 0.5f;
            matrixStack.translate(f7, f8, f9);
        }

        float sx = state.item.transform().scale.x();
        float sy = state.item.transform().scale.y();
        float sz = state.item.transform().scale.z();

        for (int k = 0; k < renderedAmount; k++) {
            matrixStack.pushPose();
            if (k > 0) {
                if (isBlock) {
                    float rx = (random.nextFloat() * 2.0f - 1.0f) * 0.15f;
                    float ry = (random.nextFloat() * 2.0f - 1.0f) * 0.15f;
                    float rz = (random.nextFloat() * 2.0f - 1.0f) * 0.15f;
                    matrixStack.translate(rx, ry, rz);
                } else {
                    float rx = (random.nextFloat() * 2.0f - 1.0f) * 0.15f * 0.5f;
                    float ry = (random.nextFloat() * 2.0f - 1.0f) * 0.15f * 0.5f;
                    matrixStack.translate(rx, ry, 0.0f);
                }
            }
            state.item.render(matrixStack, vcp, light, OverlayTexture.NO_OVERLAY);
            matrixStack.popPose();
            if (!isBlock) {
                matrixStack.translate(0.0f * sx, 0.0f * sy, 0.09375f * sz);
            }
        }

        matrixStack.popPose();

        ci.cancel();
    }

    @Unique
    private static int phaze$getRenderedAmount(int count) {
        if (count > 48) return 5;
        if (count > 32) return 4;
        if (count > 16) return 3;
        if (count > 1) return 2;
        return 1;
    }
}
