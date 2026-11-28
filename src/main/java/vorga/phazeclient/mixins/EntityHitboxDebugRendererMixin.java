package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.render.IrisCompat;
import vorga.phazeclient.api.system.render.Render3DUtil;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.implement.features.modules.other.HitboxCustomizer;

/** HitboxCustomizer: replaces the F3+B boxes of an entity with the module's box, drawn with the late world overlays. */
@Mixin(EntityHitboxDebugRenderer.class)
public abstract class EntityHitboxDebugRendererMixin {

    @Inject(method = "showHitboxes", at = @At("HEAD"), cancellable = true)
    private void phaze$customHitbox(Entity entity, float tickDelta, boolean isServerEntity, CallbackInfo ci) {
        HitboxCustomizer module = HitboxCustomizer.getInstance();
        if (isServerEntity || !module.isEnabled()) return;
        if (IrisCompat.isShadowPass()) {
            ci.cancel();
            return;
        }
        if (!WorldOverlayRenderer.isRecording()) return;
        ci.cancel();

        int colorInt = module.getHitboxColor();
        if (module.redInReach.isValue() && phaze$isCrosshairTarget(entity)) {
            colorInt = module.reachColor.getColor();
        }

        // Overlay geometry is camera relative; the late pass supplies the view. Keep the box entity-local.
        Vec3 position = entity.getPosition(tickDelta);
        Vec3 cameraPos = Minecraft.getInstance().gameRenderer.mainCamera().position();
        PoseStack matrices = new PoseStack();
        matrices.translate(position.x - cameraPos.x, position.y - cameraPos.y, position.z - cameraPos.z);
        AABB box = entity.getBoundingBox().move(-entity.getX(), -entity.getY(), -entity.getZ());

        float thickness = Math.max(1.0f, module.outlineThickness.getValue());
        if (module.isFillEnabled()) {
            Render3DUtil.vertexBoxFill(matrices, WorldOverlayRenderer.quads(true), box, colorInt, module.getFillOpacity());
        }

        BufferBuilder lineConsumer = WorldOverlayRenderer.lines(true);
        Render3DUtil.vertexBoxLines(matrices, lineConsumer, box, colorInt, thickness);

        if (module.showLookLine.isValue()) {
            Vec3 eye = new Vec3(0.0, entity.getEyeHeight(), 0.0);
            Render3DUtil.vertexLine(matrices, lineConsumer, eye, eye.add(entity.getViewVector(tickDelta).scale(2.0)),
                    -16776961, thickness);
        }
    }

    private static boolean phaze$isCrosshairTarget(Entity entity) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return false;
        if (mc.hitResult instanceof EntityHitResult ehr) {
            return ehr.getEntity() == entity;
        }
        return false;
    }
}
