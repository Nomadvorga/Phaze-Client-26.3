package vorga.phazeclient.mixins;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.SubtitleOverlay;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.AudioSubtitlesHud;

import java.util.List;

@Mixin(SubtitleOverlay.class)
abstract class AudioSubtitlesMixin {
    @Shadow @Final private List<SubtitleEntryAccessor> audibleSubtitles;

    // Keep vanilla listener registration, distance filtering and lifetime management intact.
    @Inject(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;nextStratum()V"), cancellable = true)
    private void phaze$drawWithHud(GuiGraphicsExtractor context, CallbackInfo ci) {
        AudioSubtitlesHud panel = AudioSubtitlesHud.getInstance();
        if (panel.isEnabled()) {
            panel.setAudibleEntries(audibleSubtitles);
            ci.cancel();
        }
    }
}
