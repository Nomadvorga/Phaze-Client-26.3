package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PlayerSkinRenderCache;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.SkullBlockRenderer;
import net.minecraft.client.renderer.blockentity.state.SkullBlockRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.appearance.ThreeDSkins;
import vorga.phazeclient.implement.features.modules.appearance.ThreeDSkinsHelper;

@Mixin(SkullBlockRenderer.class)
public abstract class ThreeDSkinsHeadMixin {
    @Shadow @Final private PlayerSkinRenderCache playerSkinRenderCache;

    @Inject(method = "submit(Lnet/minecraft/client/renderer/blockentity/state/SkullBlockRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$submitHead(SkullBlockRenderState state, PoseStack matrices, SubmitNodeCollector output,
                                  CameraRenderState camera, CallbackInfo ci) {
        if (state.skullType != SkullBlock.Types.PLAYER || state.breakProgress != null) return;
        ThreeDSkins module = ThreeDSkins.getInstance();
        if (!module.isEnabled() || !module.hat3D.isValue()) return;
        var client = Minecraft.getInstance();
        double range = module.maxDistance.getValue();
        if (client.level == null || client.player == null || state.blockPos.distSqr(client.player.blockPosition()) >= range * range
                || !(client.level.getBlockEntity(state.blockPos) instanceof SkullBlockEntity skull)
                || skull.getOwnerProfile() == null) return;
        var info = playerSkinRenderCache.getOrDefault(skull.getOwnerProfile());
        matrices.pushPose();
        try {
            matrices.mulPose(state.transformation);
            if (ThreeDSkinsHelper.submitHead(matrices, output, state.lightCoords, info.playerSkin().body().texturePath(),
                    state.renderType, 0, state.animationProgress)) ci.cancel();
        } finally {
            matrices.popPose();
        }
    }
}
