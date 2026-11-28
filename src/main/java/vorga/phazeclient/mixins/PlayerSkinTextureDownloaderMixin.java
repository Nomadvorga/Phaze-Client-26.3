package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.other.ThreeDSkinsVoxelizer;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import net.minecraft.core.ClientAsset;

@Mixin(SkinTextureDownloader.class)
public abstract class PlayerSkinTextureDownloaderMixin {

    @Inject(
            method = "registerTextureInManager(Lnet/minecraft/core/ClientAsset$Texture;Lcom/mojang/blaze3d/platform/NativeImage;)Ljava/util/concurrent/CompletableFuture;",
            at = @At("HEAD")
    )
    private void phaze$onRegisterSkinTexture(ClientAsset.Texture texture, NativeImage image,
                                             CallbackInfoReturnable<CompletableFuture<ClientAsset.Texture>> cir) {
        // registerTexture transfers ownership to the texture upload path. Snapshot only
        // alpha here, while the image is live; geometry is built lazily on the client.
        ThreeDSkinsVoxelizer.capture(texture.texturePath(), image);
    }
}
