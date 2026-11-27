package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.ChunkAnimator;

/**
 * Chests, shulker boxes and barrels are block entities, rendered in a separate
 * pass from their chunk mesh. While World Animator moves/fades/scales a chunk,
 * these containers otherwise remain at their final coordinates. Hide them for
 * the short animation window so they appear together with their terrain.
 */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherChunkAnimatorMixin {
    @Inject(
            method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private <E extends BlockEntity> void phaze$hideContainersDuringChunkAnimation(
            E blockEntity,
            float tickDelta,
            PoseStack matrices,
            MultiBufferSource vertexConsumers,
            CallbackInfo ci
    ) {
        if (phaze$shouldHideContainer(blockEntity)) {
            ci.cancel();
        }
    }

    // Some renderer paths invoke the dispatcher helper directly. Cover it as
    // well, so the rule works with vanilla, Sodium and Iris render pipelines.
    @Inject(
            method = "setupAndRender(Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private static <E extends BlockEntity> void phaze$hideContainersDuringDirectRender(
            BlockEntityRenderer<E> renderer,
            E blockEntity,
            float tickDelta,
            PoseStack matrices,
            MultiBufferSource vertexConsumers,
            CallbackInfo ci
    ) {
        if (phaze$shouldHideContainer(blockEntity)) {
            ci.cancel();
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
