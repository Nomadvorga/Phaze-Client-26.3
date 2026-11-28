package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.other.ChunkAnimator;

/**
 * Chests, shulker boxes and barrels are block entities, rendered in a separate
 * pass from their chunk mesh. While World Animator moves/fades/scales a chunk,
 * these containers otherwise remain at their final coordinates. Hide them for
 * the short animation window so they appear together with their terrain.
 * Vanilla and Sodium both extract block entities through this method.
 */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherChunkAnimatorMixin {
    @Inject(method = "tryExtractRenderState", at = @At("HEAD"), cancellable = true)
    private void phaze$hideContainersDuringChunkAnimation(
            BlockEntity blockEntity,
            float partialTicks,
            ModelFeatureRenderer.CrumblingOverlay breakProgress,
            boolean isGloballyRendered,
            CallbackInfoReturnable<BlockEntityRenderState> cir
    ) {
        if (phaze$shouldHideContainer(blockEntity)) {
            cir.setReturnValue(null);
        }
    }

    private static boolean phaze$shouldHideContainer(BlockEntity blockEntity) {
        if (!(blockEntity instanceof ChestBlockEntity
                || blockEntity instanceof ShulkerBoxBlockEntity
                || blockEntity instanceof BarrelBlockEntity)) {
            return false;
        }
        return ChunkAnimator.getInstance().isColumnAnimating(blockEntity.getBlockPos());
    }
}
