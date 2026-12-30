package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.implement.features.modules.graphics.Bright;

@Mixin(LightmapRenderStateExtractor.class)
public class LightmapTextureManagerBrightMixin {

    @ModifyExpressionValue(
            method = "extract(Lnet/minecraft/client/renderer/state/LightmapRenderState;F)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"
            )
    )
    private Object phaze$injectFullBright(Object original) {
        Bright bright = Bright.getInstance();
        if (bright == null || !bright.isEnabled()) {
            return original;
        }
        if (!(original instanceof Double vanilla)) {
            return original;
        }
        return Math.max(vanilla, bright.brightness.getValue() * 10.0);
    }
}
