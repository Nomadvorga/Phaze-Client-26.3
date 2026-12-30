package vorga.phazeclient.mixins.test;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.testsupport.SkinLayersFixtureSkin;

@Mixin(AbstractClientPlayer.class)
public abstract class SkinLayersFixtureSkinMixin {
    @Inject(method = "getSkin", at = @At("HEAD"), cancellable = true, require = 1)
    private void phazeTest$syntheticSkin(CallbackInfoReturnable<PlayerSkin> cir) {
        if ((Object)this == Minecraft.getInstance().player && SkinLayersFixtureSkin.current != null)
            cir.setReturnValue(SkinLayersFixtureSkin.current);
    }
}
