package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.implement.features.modules.other.ChunkAnimator;

/**
 * Vanilla terrain path of the {@link ChunkAnimator} slide. Vanilla gives every section an integer block
 * position and one float, its fade-in visibility; the slide rides in that float and the mod's copy of
 * {@code minecraft:core/terrain.vsh} applies it on the GPU, for the per-section and the multidraw pipelines
 * alike. Not loaded with Sodium, which has its own terrain renderer (see {@link PhazeMixinPlugin}).
 */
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
