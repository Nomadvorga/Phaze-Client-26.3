package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.GizmoProperties;
import vorga.phazeclient.util.HitboxRenderStats;
import vorga.phazeclient.api.system.render.IrisCompat;
import vorga.phazeclient.api.system.render.Render3DUtil;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.implement.features.modules.overlay.HitboxCustomizer;

@Mixin(EntityHitboxDebugRenderer.class)
public abstract class EntityHitboxDebugRendererMixin {

    // Only ordinal0 is the main box; mount, eye, dragon and server debug flow remain native.
    @WrapOperation(method = "showHitboxes", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/gizmos/Gizmos;cuboid(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/gizmos/GizmoStyle;)Lnet/minecraft/gizmos/GizmoProperties;"), require = 1)
    private GizmoProperties phaze$customHitbox(AABB nativeBox, GizmoStyle style, Operation<GizmoProperties> original,
            @Local(argsOnly = true) Entity entity, @Local(argsOnly = true) float tickDelta,
            @Local(argsOnly = true) boolean isServerEntity) {
        HitboxCustomizer module = HitboxCustomizer.getInstance();
        if (module == null || !module.isEnabled() || !WorldOverlayRenderer.isRecording()) return original.call(nativeBox, style);
        if (IrisCompat.isShadowPass()) return null;
        int colorInt = module.getHitboxColor();
        if (module.redInReach.isValue() && phaze$isCrosshairTarget(entity)) {
            colorInt = module.reachColor.getColor();
        }

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.gameRenderer == null || client.gameRenderer.mainCamera() == null)
            return original.call(nativeBox, style);
        Vec3 cameraPos = client.gameRenderer.mainCamera().position();
        Render3DUtil.drawBox(nativeBox, cameraPos, colorInt,
                module.isFillEnabled() ? module.getFillOpacity() : 0, module.outlineThickness.getValue(), true);

        HitboxRenderStats.recordCustomStyle();
        HitboxRenderStats.recordMainBox(entity.getId(), isServerEntity);
        // The selected native invocation's result is discarded immediately.
        return null;
    }

    @WrapOperation(method = "showHitboxes", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/gizmos/Gizmos;arrow(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;I)Lnet/minecraft/gizmos/GizmoProperties;"), require = 1)
    private static GizmoProperties phaze$hideVanillaLookLine(Vec3 from, Vec3 to, int color,
            Operation<GizmoProperties> original) {
        HitboxCustomizer module = HitboxCustomizer.getInstance();
        if (module != null && module.isEnabled() && !module.showLookLine.isValue()) return null;
        return original.call(from, to, color);
    }

    @WrapOperation(method = "showHitboxes", at = @At(value = "INVOKE", ordinal = 2,
            target = "Lnet/minecraft/gizmos/Gizmos;cuboid(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/gizmos/GizmoStyle;)Lnet/minecraft/gizmos/GizmoProperties;"), require = 1)
    private static GizmoProperties phaze$hideVanillaEyeLineBox(AABB box, GizmoStyle style,
            Operation<GizmoProperties> original) {
        HitboxCustomizer module = HitboxCustomizer.getInstance();
        if (module != null && module.isEnabled() && !module.showLookLine.isValue()) return null;
        return original.call(box, style);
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
