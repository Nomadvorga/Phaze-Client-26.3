package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;

@Mixin(ModelBlockRenderer.class)
public abstract class BlockModelRendererWorldColorMixin {

    @Inject(method = "tesselateBlock", at = @At("HEAD"))
    private void phaze$pushBlockWorldColor(
            BlockAndTintGetter world,
            BakedModel model,
            BlockState state,
            BlockPos pos,
            PoseStack matrices,
            VertexConsumer vertexConsumer,
            boolean cull,
            RandomSource random,
            long seed,
            int overlay,
            CallbackInfo ci
    ) {
        WorldColorCorrectionController.push(WorldColorCorrectionController.Target.BLOCKS);
    }

    @Inject(method = "tesselateBlock", at = @At("RETURN"))
    private void phaze$popBlockWorldColor(
            BlockAndTintGetter world,
            BakedModel model,
            BlockState state,
            BlockPos pos,
            PoseStack matrices,
            VertexConsumer vertexConsumer,
            boolean cull,
            RandomSource random,
            long seed,
            int overlay,
            CallbackInfo ci
    ) {
        WorldColorCorrectionController.pop();
    }
}
