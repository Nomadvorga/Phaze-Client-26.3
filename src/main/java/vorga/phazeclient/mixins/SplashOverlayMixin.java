package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.menu.loading.BootstrapLoadingRenderer;
import vorga.phazeclient.implement.menu.MenuUiSettings;

import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.util.Mth;

/** Keeps vanilla reload ownership, but draws exclusively with our bootstrap shaders. */
@Mixin(LoadingOverlay.class)
public abstract class SplashOverlayMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private ReloadInstance reload;
    @Shadow @Final private Consumer<Optional<Throwable>> onFinish;
    @Shadow private float currentProgress;
    @Shadow private long fadeOutStart;

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$renderLoadingScreen(GuiGraphics context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!MenuUiSettings.isCustomLoadingScreenEnabled()) return;
        ci.cancel();
        long now = Util.getMillis();
        if (fadeOutStart == -1L && reload.isDone()) {
            // Mark first so a callback can never be repeated by the next frame.
            fadeOutStart = now;
            Optional<Throwable> failure = Optional.empty();
            try {
                reload.checkExceptions();
            } catch (Throwable throwable) {
                failure = Optional.of(throwable);
            }
            onFinish.accept(failure);
            // Failure recovery can install a different reload overlay. Do not
            // draw over it or later clear it on behalf of this completed one.
            if (minecraft.getOverlay() != (Object) this) return;
            if (minecraft.screen != null) {
                minecraft.screen.init(minecraft, context.guiWidth(), context.guiHeight());
            }
        }

        float alpha = 1.0F;
        if (fadeOutStart != -1L) {
            float elapsed = (now - fadeOutStart) / 1000.0F;
            if (minecraft.screen != null) {
                minecraft.screen.render(context, 0, 0, delta);
            }
            // A short full-opacity hold shows the completed bar before fading.
            alpha = 1.0F - Mth.clamp((elapsed - 0.2F) / 0.4F, 0.0F, 1.0F);
            if (elapsed >= 0.6F) {
                if (minecraft.getOverlay() == (Object) this) minecraft.setOverlay(null);
                return;
            }
            currentProgress = 1.0F;
        } else {
            float target = Mth.clamp(reload.getActualProgress(), 0.0F, 1.0F);
            currentProgress = Math.max(currentProgress, Mth.lerp(0.15F, currentProgress, target));
        }

        // No ResourceManager / Minecraft ShaderLoader / vanilla text or fills.
        // Bundled atlases and our own programs are available even at progress 0.
        context.flush();
        BootstrapLoadingRenderer.render(minecraft.getWindow().getWidth(),
                minecraft.getWindow().getHeight(), currentProgress, alpha);
    }
}
