package vorga.phazeclient.mixins.test;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.menu.HookParity;

@Mixin(LevelExtractor.class)
abstract class AspectVisibilityTestMixin {
    @Inject(method = "applyFrustum", at = @At("RETURN"), require = 0)
    private void verifyAspect(Frustum frustum, CallbackInfo ci) {
        if (HookParity.aspectProbe != null) HookParity.aspectProbe.accept(frustum);
    }
}
