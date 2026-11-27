package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;

@Mixin(LiquidBlockRenderer.class)
public abstract class FluidRendererWorldColorMixin {

    @Inject(method = "tesselate", at = @At("HEAD"))
    private void phaze$pushFluidWorldColor(
            BlockAndTintGetter world,
            BlockPos pos,
            VertexConsumer vertexConsumer,
            BlockState blockState,
            FluidState fluidState,
            CallbackInfo ci
    ) {
        WorldColorCorrectionController.push(WorldColorCorrectionController.Target.FLUIDS);
    }

    @Inject(method = "tesselate", at = @At("RETURN"))
    private void phaze$popFluidWorldColor(
            BlockAndTintGetter world,
            BlockPos pos,
            VertexConsumer vertexConsumer,
            BlockState blockState,
            FluidState fluidState,
            CallbackInfo ci
    ) {
        WorldColorCorrectionController.pop();
    }
}
