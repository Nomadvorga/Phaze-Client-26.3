package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.implement.features.modules.hud.ReachHud;
import vorga.phazeclient.implement.features.modules.overlay.HitColor;
import vorga.phazeclient.implement.features.modules.overlay.HitRange;
import vorga.phazeclient.implement.hitcolor.ArmorOverlay;
import vorga.phazeclient.implement.hitcolor.OverlayRendered;
import vorga.phazeclient.implement.hitcolor.OverlayReloadListener;
import vorga.phazeclient.implement.hitrange.HitRangeCircleRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.cosmetics.PreviewMarker;

@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin<
        T extends LivingEntity,
        S extends LivingEntityRenderState,
        M extends EntityModel<? super S>
        > {

    private static final String SUBMIT =
            "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";

    @Shadow
    protected M model;

    @Shadow
    protected abstract float getWhiteOverlayProgress(S state);


    @Inject(method = SUBMIT, at = @At("HEAD"))
    private void phaze$clearArmorOverlay(S state, PoseStack matrices, SubmitNodeCollector collector, CameraRenderState camera,
                                         CallbackInfo ci) {
        ArmorOverlay.current = OverlayTexture.NO_OVERLAY;
    }

    @ModifyExpressionValue(method = SUBMIT,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getModelTint(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)I"),
            require = 1)
    private int phaze$reachTint(int color, S state) {
        if (!(state instanceof AvatarRenderState player) || player.isInvisibleToPlayer
                || CosmeticsRenderer.isRenderingPreview()
                || (player instanceof PreviewMarker marker && marker.phaze$previewSelection() != null)) return color;
        return ReachHud.getInstance().playerTint(Minecraft.getInstance(), player.id, color);
    }

    @WrapOperation(
            method = SUBMIT,
            at = {@At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/EntityRenderState;FF)V"
            )},
            require = 1
    )
    private void phaze$renderFeatureWithHitColorOverlay(
            RenderLayer<?, ?> featureRenderer,
            PoseStack matrices,
            SubmitNodeCollector collector,
            int light,
            EntityRenderState entityRenderState,
            float limbAngle,
            float limbDistance,
            Operation<Void> original
    ) {
        if (HitColor.getInstance().isEnabled() && featureRenderer instanceof OverlayRendered rendered) {
            @SuppressWarnings("unchecked")
            S livingEntityRenderState = (S) entityRenderState;
            int overlay = LivingEntityRenderer.getOverlayCoords(livingEntityRenderState, this.getWhiteOverlayProgress(livingEntityRenderState));
            rendered.setOverlay(overlay);
            OverlayReloadListener.event();
        }

        original.call(featureRenderer, matrices, collector, light, entityRenderState, limbAngle, limbDistance);
    }


    @Inject(
            method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;D)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void phaze$forceOwnNametagVisibility(LivingEntity entity, double squaredDistanceToCamera, CallbackInfoReturnable<Boolean> cir) {
        NametagHud module = NametagHud.getInstance();
        if (!module.isEnabled()) {
            return;
        }

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null || client.options == null) {
            return;
        }

        boolean isSelf = entity == client.player || entity == client.getCameraEntity();
        if (!isSelf) {
            return;
        }

        if (module.hideInF1.isValue() && client.gui.hud.isHidden()) {
            cir.setReturnValue(false);
            return;
        }

        if (!module.thirdPersonNametag.isValue() && !client.options.getCameraType().isFirstPerson()) {
            cir.setReturnValue(false);
            return;
        }

        cir.setReturnValue(true);
    }


    @Inject(
            method = SUBMIT,
            at = @At("TAIL")
    , require = 1)
    private void phaze$drawHitRange(
            S state,
            PoseStack matrices,
            SubmitNodeCollector collector,
            CameraRenderState camera,
            CallbackInfo ci
    ) {
        HitRange config = HitRange.getInstance();
        if (!config.isEnabled()) {
            return;
        }

        if (!(state instanceof AvatarRenderState playerState)) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        if (player.getId() == playerState.id) {
            return;
        }

        if (!HitRangeCircleRenderer.isInRange(state.x, state.y, state.z,
                player.getX(), player.getY(), player.getZ(), config.maxDistance.getInt())) {
            return;
        }

        if (config.nearestOnly.isValue()) {
            if (config.getNearest() == null || config.getNearest().getId() != playerState.id) {
                return;
            }
        }

        if (playerState.deathTime > 0.0f || playerState.isInvisibleToPlayer || playerState.bedOrientation != null) {
            return;
        }

        vorga.phazeclient.api.system.render.WorldOverlayRenderer.queuePlayerCircle(playerState);
    }

    @Inject(
            method = SUBMIT,
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V",
                    shift = At.Shift.BEFORE
            )
    )
    private void phaze$renderCosmeticInBodySpace(
            S state,
            PoseStack matrices,
            SubmitNodeCollector collector,
            CameraRenderState camera,
            CallbackInfo ci
    ) {
        if (state instanceof AvatarRenderState playerState) {
            if (this.model instanceof PlayerModel playerModel) {
                PoseStack.Pose stableLightingEntry = matrices.last();
                matrices.pushPose();
                playerModel.body.translateAndRotate(matrices);
                CosmeticsRenderer.renderLocalPlayer(
                        matrices, collector, playerState, state.lightCoords,
                        stableLightingEntry
                );
                matrices.popPose();

                matrices.pushPose();
                playerModel.head.translateAndRotate(matrices);
                CosmeticsRenderer.renderHeadCosmetic(
                        matrices, collector, playerState, state.lightCoords,
                        stableLightingEntry
                );
                matrices.popPose();
                CosmeticsRenderer.renderLimbCosmetics(matrices, collector, playerState, playerModel, state.lightCoords);
            } else {
                CosmeticsRenderer.renderLocalPlayer(
                        matrices, collector, playerState, state.lightCoords,
                        matrices.last()
                );
            }
        }
    }

    @Inject(method = SUBMIT,
            at = @At("HEAD"), require = 1)
    private void phaze$applyThreeDSkins(
            S state,
            PoseStack matrices,
            SubmitNodeCollector collector,
            CameraRenderState camera,
            CallbackInfo ci
    ) {
        if (state instanceof AvatarRenderState playerState && this.model instanceof PlayerModel playerModel) {
            vorga.phazeclient.implement.features.modules.appearance.ThreeDSkinsHelper.preRender(playerModel, playerState);
        }
    }

    @Inject(method = SUBMIT,
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V", shift = At.Shift.BEFORE), require = 1)
    private void phaze$restoreThreeDSkins(
            S state,
            PoseStack matrices,
            SubmitNodeCollector collector,
            CameraRenderState camera,
            CallbackInfo ci
    ) {
        if (this.model instanceof PlayerModel playerModel) {
            if (state instanceof AvatarRenderState playerState) {
                vorga.phazeclient.implement.features.modules.appearance.ThreeDSkinsHelper.postRender(
                        playerModel, playerState, matrices, collector, state.lightCoords,
                        LivingEntityRenderer.getOverlayCoords(playerState, this.getWhiteOverlayProgress((S) playerState)));
            }
        }
    }
}
