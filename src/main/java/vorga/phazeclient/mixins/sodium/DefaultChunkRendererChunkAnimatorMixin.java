package vorga.phazeclient.mixins.sodium;

import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.iterator.ByteIterator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.chunkanimator.SodiumSectionAnimBuffer;
import vorga.phazeclient.implement.features.modules.other.ChunkAnimator;

import java.util.Iterator;

/**
 * Sodium terrain path of the {@link ChunkAnimator}. Once per frame, before any terrain pass, the animation
 * value of every section in the render lists goes into {@link SodiumSectionAnimBuffer}; the patched terrain
 * shader does the rest. {@code prepare} runs outside a render pass, which the buffer upload needs.
 */
@Mixin(value = DefaultChunkRenderer.class, remap = false)
public abstract class DefaultChunkRendererChunkAnimatorMixin {
    @Unique
    private static final int[] PHAZE$SLOTS = new int[SodiumSectionAnimBuffer.SECTIONS_PER_REGION];
    @Unique
    private static final float[] PHAZE$VALUES = new float[SodiumSectionAnimBuffer.SECTIONS_PER_REGION];

    @Inject(method = "prepare", at = @At("HEAD"), remap = false)
    private void phaze$updateSectionAnimation(
            ChunkRenderListIterable renderLists, CameraTransform cameraTransform, boolean indexedRenderingEnabled,
            CallbackInfo ci) {
        ChunkAnimator animator = ChunkAnimator.getInstance();
        if (!animator.needsSectionUpdate()) {
            SodiumSectionAnimBuffer.clear();
            SodiumSectionAnimBuffer.flush();
            return;
        }

        Iterator<ChunkRenderList> lists = renderLists.iterator(false);
        while (lists.hasNext()) {
            ChunkRenderList list = lists.next();
            RenderRegion region = list.getRegion();
            ByteIterator sections = list.sectionsWithGeometryIterator(false);
            int count = 0;
            if (sections != null) {
                while (sections.hasNext() && count < PHAZE$SLOTS.length) {
                    PHAZE$SLOTS[count++] = sections.nextByteAsInt();
                }
            }
            boolean animating = count > 0 && animator.writeRegionSectionAnimation(
                    region.getOriginX(), region.getOriginZ(), PHAZE$SLOTS, count, PHAZE$VALUES);
            SodiumSectionAnimBuffer.setRow(region.getId(), animating ? PHAZE$VALUES : null);
        }
        SodiumSectionAnimBuffer.flush();
    }
}
