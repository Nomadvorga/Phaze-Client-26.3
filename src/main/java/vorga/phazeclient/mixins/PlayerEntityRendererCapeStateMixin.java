package vorga.phazeclient.mixins;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticsState;

/**
 * Installs the selected Phaze cape into the vanilla player render state.
 * Doing this at state creation makes every later cape render path see the
 * custom texture, including shader/modded feature pipelines.
 */
@Mixin(AvatarRenderer.class)
public abstract class PlayerEntityRendererCapeStateMixin {
    @Inject(
            method = "extractRenderState(Lnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("RETURN")
    )
    private void phaze$installCapeState(
            AbstractClientPlayer player,
            AvatarRenderState state,
            float tickDelta,
            CallbackInfo ci
    ) {
        String selection = CosmeticsRenderer.capeSelectionFor(player);
        if (!state.showCape
                || !CosmeticsState.isCape(selection)
                || state.skin == null) return;
        Identifier texture = CosmeticsRenderer.capeTexture(selection);
        if (texture == null) return;

        PlayerSkin original = state.skin;
        state.skin = new PlayerSkin(
                original.texture(),
                original.textureUrl(),
                texture,
                original.elytraTexture(),
                original.model(),
                original.secure()
        );
    }

    @Inject(
            method = "extractRenderState(Lnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("RETURN")
    )
    private void phaze$applyOldAnimationsThirdPerson(
            AbstractClientPlayer player,
            AvatarRenderState state,
            float tickDelta,
            CallbackInfo ci
    ) {
        if (vorga.phazeclient.implement.features.modules.other.OldAnimations.isSwordBlockingActive(player)) {
            if (state.mainArm == net.minecraft.world.entity.HumanoidArm.RIGHT) {
                state.rightArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.BLOCK;
                if (state.leftArmPose == net.minecraft.client.model.HumanoidModel.ArmPose.BLOCK) {
                    state.leftArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.ITEM;
                }
            } else {
                state.leftArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.BLOCK;
                if (state.rightArmPose == net.minecraft.client.model.HumanoidModel.ArmPose.BLOCK) {
                    state.rightArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.ITEM;
                }
            }
        }
    }
}
