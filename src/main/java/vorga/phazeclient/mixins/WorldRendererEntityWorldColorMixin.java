package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.EntityTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import vorga.phazeclient.api.system.colorcorrection.TintingSubmitCollector;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;

@Mixin(LevelRenderer.class)
public abstract class WorldRendererEntityWorldColorMixin {
    @WrapOperation(
            method = "submitEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V"
            )
    )
    private void phaze$tintEntitySubmits(
            EntityRenderDispatcher dispatcher,
            EntityRenderState state,
            CameraRenderState camera,
            double x,
            double y,
            double z,
            PoseStack poseStack,
            SubmitNodeCollector output,
            Operation<Void> original,
            @Share("phazePlayerCollector") LocalRef<SubmitNodeCollector> players,
            @Share("phazeEntityCollector") LocalRef<SubmitNodeCollector> entities
    ) {
        boolean player = state.entityType == EntityTypes.PLAYER;
        LocalRef<SubmitNodeCollector> cache = player ? players : entities;
        SubmitNodeCollector collector = cache.get();
        if (collector == null) {
            collector = TintingSubmitCollector.wrap(
                    output,
                    player ? WorldColorCorrectionController.Target.PLAYERS : WorldColorCorrectionController.Target.ENTITIES
            );
            cache.set(collector);
        }
        original.call(dispatcher, state, camera, x, y, z, poseStack, collector);
    }

    @ModifyVariable(method = "submitBlockEntities", at = @At("HEAD"), argsOnly = true)
    private SubmitNodeCollector phaze$tintBlockEntitySubmits(SubmitNodeCollector original) {
        return TintingSubmitCollector.wrap(original, WorldColorCorrectionController.Target.BLOCKS);
    }
}
