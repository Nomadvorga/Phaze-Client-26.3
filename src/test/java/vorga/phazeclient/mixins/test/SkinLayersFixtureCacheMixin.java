package vorga.phazeclient.mixins.test;

import net.minecraft.client.renderer.PlayerSkinRenderCache;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.testsupport.SkinLayersFixtureSkin;

@Mixin(PlayerSkinRenderCache.class)
public abstract class SkinLayersFixtureCacheMixin {
    @Inject(method = "getOrDefault", at = @At("HEAD"), cancellable = true, require = 1)
    private void phazeTest$profileSkin(ResolvableProfile profile, CallbackInfoReturnable<PlayerSkinRenderCache.RenderInfo> cir) {
        if (SkinLayersFixtureSkin.current != null && profile.partialProfile().id().equals(SkinLayersFixtureSkin.profileId)) {
            cir.setReturnValue(((PlayerSkinRenderCache)(Object)this).new RenderInfo(profile.partialProfile(),
                    SkinLayersFixtureSkin.current, profile.skinPatch()));
        }
    }
}
