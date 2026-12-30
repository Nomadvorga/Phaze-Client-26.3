package vorga.phazeclient.mixins;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.TitlesHud;

@Mixin(Hud.class)
abstract class TitlesHudMixin implements TitlesHud.Source {
    @Shadow private Component title;
    @Shadow private Component subtitle;
    @Shadow private int titleTime;
    @Shadow private int titleFadeInTime;
    @Shadow private int titleStayTime;
    @Shadow private int titleFadeOutTime;

    @Override public TitlesHud.Frame phaze$currentTitle() {
        if (title == null || titleTime <= 0) return null;
        return new TitlesHud.Frame(title, subtitle, titleTime, titleFadeInTime, titleStayTime, titleFadeOutTime);
    }

    @Inject(method = "extractTitle", at = @At("HEAD"), cancellable = true)
    private void phaze$moveTitle(GuiGraphicsExtractor ctx, DeltaTracker counter, CallbackInfo ci) {
        if (TitlesHud.getInstance().isEnabled()) ci.cancel();
    }
}
