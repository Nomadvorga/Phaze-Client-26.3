package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.PlayerSkinRenderCache;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.PlayerHeadSpecialRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.appearance.ThreeDSkinsHelper;

@Mixin(PlayerHeadSpecialRenderer.class)
public abstract class ThreeDSkinsHeadItemMixin {
    @Inject(method = "submit(Lnet/minecraft/client/renderer/PlayerSkinRenderCache$RenderInfo;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IIZI)V",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$submitHead(PlayerSkinRenderCache.RenderInfo info, PoseStack matrices, SubmitNodeCollector output,
                                  int light, int overlay, boolean foil, int outline, CallbackInfo ci) {
        if (info != null && ThreeDSkinsHelper.submitHead(matrices, output, light, info.playerSkin().body().texturePath(),
                info.renderType(), outline, 0.0F)) ci.cancel();
    }
}
