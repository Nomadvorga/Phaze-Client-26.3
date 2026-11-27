package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShapeRenderer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.gen.Invoker;
import vorga.phazeclient.api.system.nametag.NametagBlurStorage;
import vorga.phazeclient.api.system.render.IrisCompat;
import vorga.phazeclient.api.system.render.Render3DUtil;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.implement.features.modules.other.HitboxCustomizer;

@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {

    @Inject(method = "render", at = @At("HEAD"))
    private void startNametagBatching(CallbackInfo ci) {
        // Start batching at the beginning of entity rendering
        NametagBlurStorage.setEnabled(true);
        NametagBlurStorage.clear();
    }

    @Redirect(
            method = "render(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/renderer/entity/EntityRenderer;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;renderHitbox(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/entity/Entity;FFFF)V"
            )
    )
    private <E extends Entity> void phaze$redirectHitboxRender(
            PoseStack matrices,
            VertexConsumer vertices,
            Entity entity,
            float tickDelta,
            float red,
            float green,
            float blue,
            E renderedEntity,
            double x,
            double y,
            double z,
            float renderTickDelta,
            PoseStack renderMatrices,
            MultiBufferSource vertexConsumers,
            int light,
            EntityRenderer<? super E, ?> renderer
    ) {
        HitboxCustomizer module = HitboxCustomizer.getInstance();
        if (module.isEnabled() && IrisCompat.isShadowPass()) return;
        if (!module.isEnabled() || !WorldOverlayRenderer.isRecording()) {
            phaze$invokeVanillaRenderHitbox(matrices, vertices, entity, tickDelta, red, green, blue);
            return;
        }

        int colorInt = module.getHitboxColor();
        if (module.redInReach.isValue() && phaze$isCrosshairTarget(entity)) {
            colorInt = module.reachColor.getColor();
        }

        float a = ((colorInt >>> 24) & 0xFF) / 255.0f;
        float r = ((colorInt >>> 16) & 0xFF) / 255.0f;
        float g = ((colorInt >>> 8) & 0xFF) / 255.0f;
        float b = (colorInt & 0xFF) / 255.0f;

        // The dispatcher already translated by the interpolated camera-relative
        // position. Keep this box entity-local; the late pass supplies the view.
        AABB box = entity.getBoundingBox().move(-entity.getX(), -entity.getY(), -entity.getZ());

        float thickness = Math.max(1.0f, module.outlineThickness.getValue());
        if (module.isFillEnabled()) {
            BufferBuilder fillConsumer = WorldOverlayRenderer.buffer(VertexFormat.Mode.QUADS,
                    DefaultVertexFormat.POSITION_COLOR, 1, true);
            Render3DUtil.vertexBoxFill(matrices, fillConsumer, box, colorInt, module.getFillOpacity());
        }

        BufferBuilder lineConsumer = WorldOverlayRenderer.buffer(VertexFormat.Mode.LINES,
                DefaultVertexFormat.POSITION_COLOR_NORMAL, thickness, true);
        ShapeRenderer.renderLineBox(matrices, lineConsumer, box, r, g, b, a);

        if (module.showLookLine.isValue()) {
            ShapeRenderer.renderVector(
                    matrices,
                    lineConsumer,
                    new Vector3f(0.0f, entity.getEyeHeight(), 0.0f),
                    entity.getViewVector(tickDelta).scale(2.0),
                    -16776961
            );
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

    @Invoker("renderHitbox")
    private static void phaze$invokeVanillaRenderHitbox(
            PoseStack matrices,
            VertexConsumer vertices,
            Entity entity,
            float tickDelta,
            float red,
            float green,
            float blue
    ) {
        throw new AssertionError();
    }
}
