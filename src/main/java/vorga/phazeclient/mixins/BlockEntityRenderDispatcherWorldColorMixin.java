package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;
import vorga.phazeclient.api.system.colorcorrection.WorldColorRenderHelper;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherWorldColorMixin {
    @ModifyVariable(
            method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"),
            argsOnly = true,
            index = 4,
            require = 0
    )
    private MultiBufferSource phaze$wrapBlockEntityProvider(MultiBufferSource original) {
        return WorldColorRenderHelper.tintProvider(original, WorldColorCorrectionController.Target.BLOCKS);
    }

    @ModifyVariable(
            method = "setupAndRender(Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"),
            argsOnly = true,
            index = 4,
            require = 0
    )
    private static MultiBufferSource phaze$wrapStaticBlockEntityProvider(MultiBufferSource original) {
        return WorldColorRenderHelper.tintProvider(original, WorldColorCorrectionController.Target.BLOCKS);
    }
}
