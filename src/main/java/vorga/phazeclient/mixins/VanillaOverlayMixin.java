package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.world.scores.Objective;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.PotionHud;
import vorga.phazeclient.implement.features.modules.hud.ScoreboardHud;
import vorga.phazeclient.implement.features.modules.overlay.Crosshair;
import vorga.phazeclient.implement.features.modules.chat.NickHider;
import vorga.phazeclient.implement.features.modules.graphics.NoRender;
import vorga.phazeclient.implement.menu.MenuScreen;

@Mixin(Hud.class)
public class VanillaOverlayMixin {
    @Shadow @Final private Minecraft minecraft;

    @Inject(method = "extractEffects", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void phaze$suppressVanillaStatusEffectOverlay(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        if (PotionHud.getInstance().isEnabled() && PotionHud.getInstance().hideModernIcons.isValue()) {
            ci.cancel();
        }
    }

    @Inject(method = "displayScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/scores/Objective;)V", at = @At("HEAD"), cancellable = true)
    private void phaze$suppressVanillaScoreboardSidebar(GuiGraphicsExtractor context, Objective objective, CallbackInfo ci) {
        NoRender noRender = NoRender.getInstance();
        boolean hideByNoRender = noRender != null && noRender.isEnabled() && noRender.scoreboard.isValue();
        if (ScoreboardHud.getInstance().isEnabled() || hideByNoRender) {
            ci.cancel();
        }
    }

    @Inject(method = "extractBossOverlay", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$suppressVanillaBossBar(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        NoRender noRender = NoRender.getInstance();
        if (noRender != null && noRender.isEnabled() && noRender.bossBar.isValue()) {
            ci.cancel();
        }
    }

    // Observe the actual left edge, including decorated names and the score column.
    @ModifyArg(method = "displayScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/scores/Objective;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V", ordinal = 0), index = 0)
    private int phaze$rememberSidebarEdge(int left) {
        var window = minecraft.getWindow();
        ScoreboardHud.getInstance().setSidebarWidth(window.getWidth() - left * (float) window.getGuiScale());
        return left;
    }

    @ModifyArg(
            method = "displayScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/scores/Objective;)V",
            at = @At(value = "INVOKE",

                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V")
    )
    private Component phaze$hideOwnNickInSidebar(Component original) {
        NickHider hider = NickHider.getInstance();
        if (hider == null || !hider.isEnabled()) return original;
        return hider.rewrite(original);
    }

    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
    private void phaze$hideCrosshairInPhazeGui(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.gui.screen() instanceof MenuScreen) {
            ci.cancel();
        }
    }

    @Redirect(
            method = "extractCrosshair", require = 1, allow = 1,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z")
    )
    private boolean phaze$forceFirstPersonForCrosshair(CameraType perspective) {
        Crosshair module = Crosshair.getInstance();
        if (module != null && module.isEnabled() && module.showInThirdPerson.isValue()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.options != null && mc.gui.hud.isHidden()) {
                return perspective.isFirstPerson();
            }
            return true;
        }
        return perspective.isFirstPerson();
    }
}
