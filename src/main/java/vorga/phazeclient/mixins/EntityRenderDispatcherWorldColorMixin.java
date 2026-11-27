package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;
import vorga.phazeclient.api.system.colorcorrection.WorldColorRenderHelper;

@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherWorldColorMixin {

    @Inject(
            method = "render(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/renderer/entity/EntityRenderer;)V",
            at = @At("HEAD")
    )
    private <E extends Entity> void phaze$pushEntityWorldColor(
            E entity,
            double x,
            double y,
            double z,
            float tickDelta,
            PoseStack matrices,
            MultiBufferSource vertexConsumers,
            int light,
            EntityRenderer<? super E, ?> renderer,
            CallbackInfo ci
    ) {
        WorldColorCorrectionController.Target target =
                entity instanceof Player
                        ? WorldColorCorrectionController.Target.PLAYERS
                        : WorldColorCorrectionController.Target.ENTITIES;
        WorldColorCorrectionController.push(target);
        WorldColorRenderHelper.beginEntityShaderAlpha(target);
    }

    @Inject(
            method = "render(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/renderer/entity/EntityRenderer;)V",
            at = @At("RETURN")
    )
    private <E extends Entity> void phaze$popEntityWorldColor(
            E entity,
            double x,
            double y,
            double z,
            float tickDelta,
            PoseStack matrices,
            MultiBufferSource vertexConsumers,
            int light,
            EntityRenderer<? super E, ?> renderer,
            CallbackInfo ci
    ) {
        WorldColorRenderHelper.endEntityShaderAlpha();
        WorldColorCorrectionController.pop();
    }
}
