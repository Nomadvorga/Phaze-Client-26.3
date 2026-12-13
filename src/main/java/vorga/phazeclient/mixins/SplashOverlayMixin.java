package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.menu.loading.BootstrapLoadingRenderer;
import vorga.phazeclient.implement.menu.loading.StartupPreloader;
import vorga.phazeclient.implement.menu.MenuUiSettings;

import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.util.Mth;

/** Keeps vanilla reload ownership, but draws exclusively with our bootstrap shaders. */
@Mixin(LoadingOverlay.class)
public abstract class SplashOverlayMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private ReloadInstance reload;
    @Shadow private float currentProgress;
    @Shadow private long fadeOutStart;
    @Shadow private long fadeInStart;
    @Unique private boolean phaze$startupOverlay;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void phaze$captureInitialLoad(Minecraft client, ReloadInstance reload,
                                          Consumer<Optional<Throwable>> onFinish, boolean fadeIn, CallbackInfo ci) {
        phaze$startupOverlay = !fadeIn && !StartupPreloader.isComplete();
    }

    // In 26.3 tick can finish the reload before the next GUI extraction.
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$waitForStartup(CallbackInfo ci) {
        if (!phaze$startupOverlay || fadeOutStart != -1L || StartupPreloader.isComplete() || !reload.isDone()) return;
        try { reload.checkExceptions(); } catch (Throwable failure) { return; }
        ci.cancel();
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$renderLoadingScreen(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        boolean custom = MenuUiSettings.isCustomLoadingScreenEnabled();
        if (minecraft.gui.overlay() != (Object) this) {
            ci.cancel();
            return;
        }
        long now = Util.getMillis();
        if (fadeOutStart == -1L && reload.isDone()) {
            // Vanilla tick owns the callback, recovery and screen initialization.
            if (custom) fadeInStart = now - 1001L;
            if (phaze$startupOverlay && !StartupPreloader.isComplete()) {
                boolean failed = false;
                try { reload.checkExceptions(); } catch (Throwable failure) { failed = true; }
                if (!failed) {
                    StartupPreloader.advance(context);
                    if (custom) currentProgress = Math.max(currentProgress, 0.8F + 0.2F * StartupPreloader.progress());
                }
            }
        }
        if (!custom) return;
        ci.cancel();

        float alpha = 1.0F;
        if (fadeOutStart != -1L) {
            float elapsed = (now - fadeOutStart) / 1000.0F;
            if (minecraft.gui.screen() != null) {
                minecraft.gui.screen().extractRenderStateWithTooltipAndSubtitles(context, 0, 0, delta);
            } else {
                minecraft.gui.hud.extractDeferredSubtitles();
            }
            if (minecraft.gui.overlay() != (Object) this) return;
            context.nextStratum();
            // A short full-opacity hold shows the completed bar before fading.
            alpha = 1.0F - Mth.clamp((elapsed - 0.2F) / 0.4F, 0.0F, 1.0F);
            if (elapsed >= 0.6F) {
                if (minecraft.gui.overlay() == (Object) this) minecraft.gui.setOverlay(null);
                return;
            }
            currentProgress = 1.0F;
        } else if (!reload.isDone()) {
            float target = (phaze$startupOverlay ? 0.8F : 1.0F) * Mth.clamp(reload.getActualProgress(), 0.0F, 1.0F);
            currentProgress = Math.max(currentProgress, Mth.lerp(0.15F, currentProgress, target));
        }

        // No ResourceManager / Minecraft ShaderLoader / vanilla text or fills.
        // Bundled atlases and our own programs are available even at progress 0.
        int width = minecraft.getWindow().getWidth();
        int height = minecraft.getWindow().getHeight();
        if (phaze$startupOverlay) {
            String status = fadeOutStart != -1L ? "Ready" : reload.isDone() ? StartupPreloader.status()
                    : currentProgress < 0.01F ? "Starting Phaze Client" : "Resource Loading";
            BootstrapLoadingRenderer.render(width, height, currentProgress, alpha, status);
        } else {
            BootstrapLoadingRenderer.renderReload(width, height, currentProgress, alpha);
        }
    }
}
