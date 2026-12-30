package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.implement.features.modules.graphics.AspectRatio;

@Mixin(LevelExtractor.class)
public abstract class LevelExtractorAspectMixin {
    @Unique private float phaze$lastAspectOverride;

    @ModifyExpressionValue(method = "extract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;consumeFrustumUpdate()Z"))
    private boolean phaze$refreshVisibleSections(boolean dirty) {
        AspectRatio module = AspectRatio.getInstance();
        float ratio = module != null && module.isEnabled() ? module.getRatio() : 0.0F;
        if (ratio == phaze$lastAspectOverride) return dirty;
        phaze$lastAspectOverride = ratio;
        return true;
    }
}
