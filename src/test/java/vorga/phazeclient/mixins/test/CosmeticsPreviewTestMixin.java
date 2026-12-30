package vorga.phazeclient.mixins.test;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.cosmetics.CosmeticsPreviewCacheClientTest;
import vorga.phazeclient.implement.cosmetics.PreviewMarker;
import vorga.phazeclient.implement.menu.MenuFrameCache;

@Mixin(Minecraft.class)
public abstract class CosmeticsPreviewTestMixin {
    @Inject(method = "runTick(Z)V", at = @At("HEAD"))
    private void phaze$cosmeticsFrame(boolean tick, CallbackInfo ci) {
        var sampler = CosmeticsPreviewCacheClientTest.sampler;
        if (sampler != null) sampler.frameStart(System.nanoTime());
    }
}

@Mixin(GuiRenderer.class)
abstract class CosmeticsPreviewGuiTestMixin {
    @Inject(method = "preparePictureInPictureState", at = @At("HEAD"))
    private void phaze$countPreviewPreparations(PictureInPictureRenderState state, int scale, CallbackInfo ci) {
        if (state instanceof GuiEntityRenderState entity
                && entity.renderState() instanceof PreviewMarker marker && marker.phaze$previewFrame() != null) {
            CosmeticsPreviewCacheClientTest.specialPreparations++;
        }
    }
}

/** Only the test client has this clock. Game ticks, animations and GPU work still use the real paths. */
@Mixin(value = MenuFrameCache.class, remap = false)
abstract class CosmeticsMenuClockTestMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Ljava/lang/System;nanoTime()J"),
            require = 1, allow = 1)
    private long phaze$menuTime() {
        return CosmeticsPreviewCacheClientTest.menuTime();
    }
}
