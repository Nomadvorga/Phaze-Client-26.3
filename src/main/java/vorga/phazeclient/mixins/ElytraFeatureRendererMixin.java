package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.WingsLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticsState;
import vorga.phazeclient.implement.cosmetics.CosmeticsSyncService;

/**
 * Prevents the vanilla elytra mesh from clipping through an equipped
 * client-side back cosmetic. The item and its gameplay remain untouched.
 */
@Mixin(WingsLayer.class)
public abstract class ElytraFeatureRendererMixin {
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$hideElytraBehindCosmetic(
            PoseStack matrices,
            SubmitNodeCollector collector,
            int light,
            HumanoidRenderState state,
            float limbAngle,
            float limbDistance,
            CallbackInfo ci
    ) {
        CosmeticsState cosmetics = CosmeticsState.getInstance();
        Minecraft client = Minecraft.getInstance();
        if (!(state instanceof AvatarRenderState playerState)
                || client.player == null || client.level == null
                || !cosmetics.isHideElytra()) return;
        if (playerState.id == client.player.getId()) {
            if (cosmetics.isEquipped() || CosmeticsRenderer.isRenderingPreview()) {
                ci.cancel();
            }
            return;
        }
        Entity entity = client.level.getEntity(playerState.id);
        if (entity instanceof Player player
                && CosmeticsRenderer.shouldRenderRemoteCosmetics(player)
                && CosmeticsSyncService.getInstance()
                .selectionFor(player.getUUID()) != null) {
            ci.cancel();
        }
    }
}
