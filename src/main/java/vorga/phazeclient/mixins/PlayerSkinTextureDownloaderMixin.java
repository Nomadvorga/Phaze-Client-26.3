package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.other.ThreeDSkinsVoxelizer;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import net.minecraft.resources.Identifier;

@Mixin(SkinTextureDownloader.class)
public abstract class PlayerSkinTextureDownloaderMixin {

    @Inject(
            method = "registerTextureInManager(Lnet/minecraft/resources/Identifier;Lcom/mojang/blaze3d/platform/NativeImage;)Ljava/util/concurrent/CompletableFuture;",
            at = @At("HEAD")
    )
    private static void phaze$onRegisterSkinTexture(Identifier id, NativeImage image, CallbackInfoReturnable<CompletableFuture<Identifier>> cir) {
        // registerTexture transfers ownership to the texture upload path. Snapshot only
        // alpha here, while the image is live; geometry is built lazily on the client.
        ThreeDSkinsVoxelizer.capture(id, image);
    }
}
