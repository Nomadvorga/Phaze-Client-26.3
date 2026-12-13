package vorga.phazeclient.mixins;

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
import vorga.phazeclient.implement.features.modules.other.TotemTracker;
import vorga.phazeclient.implement.hud.NametagWorldRenderer;
import vorga.phazeclient.implement.messenger.ChatWorld;

/**
 * What an entity's labels say and whether they are shown: the {@link NametagHud} visibility and own-name
 * colour, the teammate colour, the {@link TotemTracker} loss suffix and the Phaze badge. How a label is drawn
 * (shadow, background, backdrop) is {@link SubmitNodeCollectionNametagMixin}.
 */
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

        // Never render the camera entity's label in first person. Its
        // billboard sits on the near plane, so even a tiny 10px backdrop is
        // projected into a giant rounded-looking shape over most of the
        // screen. The option controls the useful case only: the local label
        // while the player model is visible in third person.
        boolean firstPerson = client.options.getCameraType().isFirstPerson();
        cir.setReturnValue(!firstPerson && module.thirdPersonNametag.isValue());
    }

    @Inject(method = SUBMIT_NAME_DISPLAY, at = @At("HEAD"), cancellable = true)
    private void phaze$controlNametagVisibility(EntityRenderState state, PoseStack matrices, SubmitNodeCollector collector,
                                                CameraRenderState camera, int offset, CallbackInfo ci) {
        if (CosmeticsRenderer.isRenderingPreview()) return;
        NametagHud module = NametagHud.getInstance();
        if (!module.isEnabled()) return;

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.options == null) return;

        if ((module.hideInF1.isValue() && client.gui.hud.isHidden()) || state.distanceToCameraSq > 4096.0) {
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
        // The cosmetics preview applies its yaw to everything the entity renderer submits, including the labels.
        // Undoing it here keeps them facing the GUI camera when the player is viewed from behind.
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
    private Component phaze$decorateNametag(Component text) {
        if (text == null) return null;
        return phaze$withBadge(phaze$withTotemSuffix(phaze$withTeammateColor(phaze$withOwnNameColor(text))));
    }

    private static Component phaze$withOwnNameColor(Component original) {
        NametagHud module = NametagHud.getInstance();
        if (!module.isEnabled()) return original;

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null) return original;

        String selfName = client.player.getName().getString();
        int textColor = 0xFFFFFF;
        if (module.replaceOwnNameColor.isValue() && selfName.equals(original.getString())) {
            textColor = 0x55FFFF;
        }

        MutableComponent styled = original.copy();
        styled.setStyle(styled.getStyle().withColor(textColor));
        return styled;
    }

    /** Group mates on this server get the teammate colour; ranks and suffixes with their own colour keep it. */
    private Component phaze$withTeammateColor(Component original) {
        if (!((Object) this instanceof AvatarRenderer)) return original;
        if (MessengerService.getInstance().getTeammates().isEmpty()) return original;
        String identity = PhazeBadgeUtil.extractNametagIdentity(original.getString());
        if (!ChatWorld.isTeammate(identity)) return original;
        MutableComponent styled = original.copy();
        styled.setStyle(styled.getStyle().withColor(ChatWorld.TEAMMATE_COLOR));
        return styled;
    }

    private static Component phaze$withTotemSuffix(Component original) {
        TotemTracker tracker = TotemTracker.getInstance();
        if (tracker == null || !tracker.isEnabled() || !tracker.nametagSuffix.isValue()) {
            return original;
        }
        int count = tracker.getLossCountFromText(original.getString());
        if (count <= 0) {
            return original;
        }
        MutableComponent decorated = original.copy();
        decorated.append(Component.literal(" | ").withStyle(ChatFormatting.GRAY));
        decorated.append(Component.literal("-" + count).withStyle(ChatFormatting.RED));
        return decorated;
    }

    private Component phaze$withBadge(Component original) {
        // Server holograms and armor-stand labels often contain a player's
        // name, but they are not that player's nametag. Badge only the label
        // emitted by the real player renderer.
        if (!((Object) this instanceof AvatarRenderer)) {
            return original;
        }
        String identity = PhazeBadgeUtil.extractNametagIdentity(original.getString());
        if (identity == null || !PhazeBadgeUtil.isPhazeUser(identity)) {
            return original;
        }
        return PhazeBadgeUtil.withWorldBadge(original, PhazeBadgeUtil.isCodeBadgeUser(identity));
    }
}
