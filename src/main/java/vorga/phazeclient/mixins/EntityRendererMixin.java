package vorga.phazeclient.mixins;

import vorga.phazeclient.integration.render.WorldNametagText;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.base.util.MessengerService;
import vorga.phazeclient.base.util.PhazeBadgeUtil;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.implement.features.modules.overlay.TotemTracker;
import vorga.phazeclient.implement.hud.NametagWorldRenderer;
import vorga.phazeclient.implement.messenger.ChatWorld;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    private static final String SUBMIT_NAME_DISPLAY =
            "submitNameDisplay(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;"
                    + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;I)V";

    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/Entity;D)Z", at = @At("HEAD"), cancellable = true)
    private void phaze$allowOwnNametagInFirstPerson(Entity entity, double squaredDistanceToCamera, CallbackInfoReturnable<Boolean> cir) {
        NametagHud module = NametagHud.getInstance();
        if (!module.isEnabled()) return;

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.options == null || client.player == null) return;

        if (module.hideInF1.isValue() && client.gui.hud.isHidden()) {
            cir.setReturnValue(false);
            return;
        }

        boolean isSelf = entity == client.getCameraEntity() || entity == client.player;
        if (!isSelf) return;

        boolean firstPerson = client.options.getCameraType().isFirstPerson();
        cir.setReturnValue(!firstPerson && module.thirdPersonNametag.isValue());
    }

    @Inject(method = SUBMIT_NAME_DISPLAY, at = @At("HEAD"), cancellable = true)
    private void phaze$controlNametagVisibility(EntityRenderState state, PoseStack matrices, SubmitNodeCollector collector,
                                                CameraRenderState camera, int offset, CallbackInfo ci) {
        if (state instanceof vorga.phazeclient.implement.cosmetics.PreviewMarker marker && marker.phaze$previewSelection() != null) { ci.cancel(); return; }
        NametagHud module = NametagHud.getInstance();
        if (!module.isEnabled()) return;

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.options == null) return;

        if (module.shouldHide(false) || state.distanceToCameraSq > 4096.0) {
            ci.cancel();
            return;
        }
        NametagWorldRenderer.beginEntity((float) Math.sqrt(Math.max(0.0, state.distanceToCameraSq)));
    }

    @Inject(method = SUBMIT_NAME_DISPLAY, at = @At("RETURN"))
    private void phaze$endNametags(EntityRenderState state, PoseStack matrices, SubmitNodeCollector collector,
                                   CameraRenderState camera, int offset, CallbackInfo ci) {
        NametagWorldRenderer.endEntity();
    }

    @Inject(
            method = SUBMIT_NAME_DISPLAY,
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", shift = At.Shift.AFTER)
    )
    private void phaze$faceNametagToPreviewCamera(EntityRenderState state, PoseStack matrices, SubmitNodeCollector collector,
                                                  CameraRenderState camera, int offset, CallbackInfo ci) {
        Float previewBodyYaw = CosmeticsRenderer.previewBodyYaw();
        if (previewBodyYaw != null) {
            matrices.rotate(Axis.YP.rotationDegrees(-previewBodyYaw));
        }
    }

    @ModifyArg(
            method = SUBMIT_NAME_DISPLAY,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitNameTag(Lcom/mojang/blaze3d/vertex/PoseStack;"
                            + "Lnet/minecraft/world/phys/Vec3;ILnet/minecraft/network/chat/Component;ZI"
                            + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"
            ),
            index = 3
    )
    private Component phaze$decorateNametag(Component original) {
        // Player-specific self color and totem lines belong to PlayerEntityRendererMixin.
        Component decorated = vorga.phazeclient.base.util.NametagTextDecorator.decorate(original,
                (Object) this instanceof AvatarRenderer);
        if (decorated == null) return null;
        if ((Object) this instanceof AvatarRenderer && !MessengerService.getInstance().getTeammates().isEmpty()) {
            String identity = PhazeBadgeUtil.extractNametagIdentity(decorated.getString());
            if (ChatWorld.isTeammate(identity)) {
                MutableComponent styled = decorated.copy();
                styled.setStyle(styled.getStyle().withColor(ChatWorld.TEAMMATE_COLOR));
                decorated = styled;
            }
        }
        return WorldNametagText.glyphs(decorated);
    }
}
