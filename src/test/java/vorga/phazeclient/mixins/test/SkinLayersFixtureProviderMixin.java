package vorga.phazeclient.mixins.test;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.resources.SkinManager;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.testsupport.SkinLayersFixtureSkin;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

@Mixin(SkinManager.class)
public abstract class SkinLayersFixtureProviderMixin {
    private static boolean fixture(GameProfile profile) {
        return SkinLayersFixtureSkin.current != null && profile.id().equals(SkinLayersFixtureSkin.profileId);
    }

    @Inject(method = "createLookup", at = @At("HEAD"), cancellable = true, require = 1)
    private void phazeTest$supply(GameProfile profile, boolean secure, CallbackInfoReturnable<Supplier<PlayerSkin>> cir) {
        if (fixture(profile)) { PlayerSkin skin = SkinLayersFixtureSkin.current; cir.setReturnValue(() -> skin); }
    }

    @Inject(method = "get", at = @At("HEAD"), cancellable = true, require = 1)
    private void phazeTest$fetch(GameProfile profile, CallbackInfoReturnable<CompletableFuture<Optional<PlayerSkin>>> cir) {
        if (fixture(profile)) cir.setReturnValue(CompletableFuture.completedFuture(Optional.of(SkinLayersFixtureSkin.current)));
    }
}
