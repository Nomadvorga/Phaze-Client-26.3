package vorga.phazeclient.mixins;

import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.phase.FeatureRenderPhase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.hud.NametagWorldRenderer;

/** Has vanilla prepare the nametag texts that are drawn after their backdrops. */
@Mixin(SubmitNodeStorage.class)
public abstract class SubmitNodeStorageNametagMixin {
    @Inject(method = "drainPhases", at = @At("TAIL"))
    private void phaze$drainLateNametags(Consumer<FeatureRenderPhase<?>> consumer, CallbackInfo ci) {
        if (!NametagWorldRenderer.LATE_TEXTS.isEmpty()) {
            consumer.accept(NametagWorldRenderer.LATE_TEXTS);
        }
    }
}
