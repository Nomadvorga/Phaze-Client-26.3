package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;

@Mixin(CloudRenderer.class)
public abstract class CloudRendererWorldColorMixin {
    @ModifyVariable(
            method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At("HEAD"),
            argsOnly = true,
            index = 1
    )
    private int phaze$applyCloudWorldColor(int color) {
        return WorldColorCorrectionController.applyToArgb(WorldColorCorrectionController.Target.CLOUDS, color);
    }
}
