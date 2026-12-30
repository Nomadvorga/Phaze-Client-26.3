package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.implement.features.modules.world.ChunkAnimator;

@Mixin(LevelRenderer.class)
public abstract class WorldRendererChunkAnimatorMixin {

    @WrapOperation(
            method = "extractSectionDrawGroups",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;getVisibility(JJ)F"
            )
    )
    private float phaze$chunkAnimatorSlide(
            SectionRenderDispatcher.RenderSection section, long now, long fadeDuration, Operation<Float> original) {
        float visibility = original.call(section, now, fadeDuration);
        return ChunkAnimator.getInstance().packVanillaVisibility(section.getRenderOrigin(), visibility);
    }
}
