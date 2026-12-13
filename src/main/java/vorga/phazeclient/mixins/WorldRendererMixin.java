package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.render.Render3DUtil;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.api.system.shape.implement.Blur;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.implement.features.modules.other.BlockOverlay;
import vorga.phazeclient.implement.features.modules.other.HitRange;
import vorga.phazeclient.implement.hitrange.HitRangeCircleRenderer;
import vorga.phazeclient.implement.hud.NametagWorldRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;

/**
 * Consolidated mixin for {@link LevelRenderer}, merging:
 * <ul>
 *   <li>HitRange (self-circle after the entities are submitted) -
 *       ported from <a href="https://github.com/uku3lig/hitrange">uku's
 *       hitrange</a> mod (MIT)</li>
 *   <li>Nametag backdrops: frame setup, world capture and the late draw</li>
 *   <li>BlockOverlay (outline tint + filled face draw)</li>
 * </ul>
 * The frame's matrices for the world overlays and MotionBlur are taken in
 * {@link GameRendererMixin}, the weather toggle is {@link WeatherEffectRendererMixin}.
 * The Sodium-incompatible {@code WorldRendererChunkAnimatorMixin} stays
 * in its own file because PhazeMixinPlugin gates it on the absence of
 * Sodium; merging it here would either disable Phaze's other features
 * under Sodium or fail to apply at all.
 */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererMixin {
    @WrapMethod(method = "submitEntities(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/state/level/LevelRenderState;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V", require = 1)
    private void phaze$worldCosmetics(PoseStack matrices, LevelRenderState frame, SubmitNodeCollector output,
                                      Operation<Void> original) {
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        var view = frame.cameraRenderState;
        CosmeticsRenderer.beginWorldFrame(view.viewRotationMatrix, view.projectionMatrix, camera, frame.worldPartialTicks);
        try {
            original.call(matrices, frame, output);
            CosmeticsRenderer.renderWorldCosmetics(matrices, output, camera, frame.worldPartialTicks);
        } finally {
            CosmeticsRenderer.endWorldFrame();
        }
    }

    private static final String PHAZE_SUBMIT_HIT_OUTLINE =
            "Lnet/minecraft/client/renderer/LevelRenderer;submitHitOutline(Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/rendertype/RenderType;"
                    + "Lnet/minecraft/client/renderer/state/level/BlockOutlineRenderState;IFZ)V";

    // ---------------------------------------------------------------
    // HitRange (self-circle) — ported from uku's hitrange mod (MIT).
    // ---------------------------------------------------------------

    @Inject(method = "submitEntities", at = @At("HEAD"))
    private void phaze$prepareNametagBlurFrame(
            PoseStack matrices,
            LevelRenderState levelRenderState,
            SubmitNodeCollector output,
            CallbackInfo ci
    ) {
        NametagHud module = NametagHud.getInstance();
        Minecraft client = Minecraft.getInstance();
        boolean hidden = client != null
                && client.options != null
                && module.hideInF1.isValue()
                && client.gui.hud.isHidden();
        boolean capture = !levelRenderState.entityRenderStates.isEmpty()
                && module.isEnabled()
                && module.background.isValue()
                && module.backgroundBlurRadius.getValue() > 0.0f
                && !hidden;
        Blur.INSTANCE.beginWorldSpaceFrame(capture);
        NametagWorldRenderer.beginFrame();
    }

    @Inject(method = "executeOutline", at = @At("HEAD"))
    private void phaze$captureNametagBlurInput(FeatureRenderDispatcher.PreparedFrame featureFrame, CallbackInfo ci) {
        NametagWorldRenderer.capture();
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4fStack;popMatrix()Lorg/joml/Matrix4fStack;"))
    private void phaze$drawNametagBackdrops(CallbackInfo ci, @Local FeatureRenderDispatcher.PreparedFrame featureFrame) {
        NametagWorldRenderer.draw(featureFrame);
    }

    @Inject(method = "submitEntities", at = @At(value = "TAIL"))
    private void phaze$drawHitRangeSelf(
            PoseStack matrices,
            LevelRenderState levelRenderState,
            SubmitNodeCollector output,
            CallbackInfo ci
    ) {
        HitRange config = HitRange.getInstance();
        if (!config.isEnabled() || !config.showSelf.isValue()) {
            return;
        }

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        float tickDelta = levelRenderState.worldPartialTicks;
        double px = Mth.lerp(tickDelta, player.xOld, player.getX());
        double py = Mth.lerp(tickDelta, player.yOld, player.getY());
        double pz = Mth.lerp(tickDelta, player.zOld, player.getZ());

        matrices.pushPose();
        try {
            Vec3 cameraPos = levelRenderState.cameraRenderState.pos;
            matrices.translate(px - cameraPos.x, py - cameraPos.y, pz - cameraPos.z);
            HitRangeCircleRenderer.drawCircle(matrices, px, py, pz, player.getId(),
                    player.getGameProfile().name(), 0.0F);
        } finally {
            matrices.popPose();
        }
    }

    // ---------------------------------------------------------------
    // BlockOverlay: outline tint + filled face draw
    // ---------------------------------------------------------------

    @ModifyArg(method = "submitBlockOutline",
            at = @At(value = "INVOKE", target = PHAZE_SUBMIT_HIT_OUTLINE),
            index = 4)
    private int phaze$tintOutline(int original) {
        BlockOverlay module = BlockOverlay.getInstance();
        if (module == null || !module.isEnabled()) {
            return original;
        }
        return module.outlineColor.getColor();
    }

    /** With BlockOverlay on, the outline joins the late world overlays as one pixel wide lines. */
    @WrapOperation(method = "submitBlockOutline", at = @At(value = "INVOKE", target = PHAZE_SUBMIT_HIT_OUTLINE), require = 1)
    private void phaze$bufferBlockOutline(LevelRenderer renderer, PoseStack matrices, SubmitNodeCollector collector,
                                         RenderType renderType, BlockOutlineRenderState state, int color, float width,
                                         boolean afterTerrain, Operation<Void> original) {
        BlockOverlay module = BlockOverlay.getInstance();
        if (module == null || !module.isEnabled()) {
            original.call(renderer, matrices, collector, renderType, state, color, width, afterTerrain);
            return;
        }
        BufferBuilder lines = WorldOverlayRenderer.lines(true);
        PoseStack.Pose pose = matrices.last();
        Vector3f normal = new Vector3f();
        state.shape().forAllEdges((x1, y1, z1, x2, y2, z2) -> {
            normal.set((float) (x2 - x1), (float) (y2 - y1), (float) (z2 - z1)).normalize();
            lines.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(color).setNormal(pose, normal).setLineWidth(1.0F);
            lines.addVertex(pose, (float) x2, (float) y2, (float) z2).setColor(color).setNormal(pose, normal).setLineWidth(1.0F);
        });
    }

    @Inject(method = "submitBlockOutline", at = @At("HEAD"))
    private void phaze$drawFill(PoseStack matrices,
                                SubmitNodeCollector collector,
                                LevelRenderState levelRenderState,
                                CallbackInfo ci) {
        BlockOverlay module = BlockOverlay.getInstance();
        if (module == null || !module.isEnabled()) return;
        if (!"Filled".equalsIgnoreCase(module.style.getSelected())) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;
        if (!(mc.hitResult instanceof BlockHitResult bhr)
                || bhr.getType() != HitResult.Type.BLOCK) {
            return;
        }
        BlockPos pos = bhr.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir()) return;

        VoxelShape shape = state.getShape(mc.level, pos,
                net.minecraft.world.phys.shapes.CollisionContext.of(mc.gameRenderer.mainCamera().entity()));
        if (shape.isEmpty()) return;

        Vec3 cameraPos = levelRenderState.cameraRenderState.pos;
        int fillColor = module.fillColor.getColor();
        float fillAlphaScale = ((fillColor >>> 24) & 0xFF) / 255.0F;
        int opaqueRgb = 0xFF000000 | (fillColor & 0x00FFFFFF);

        // Match Predictions: subtract the camera while still in double
        // precision, then emit small camera-relative float vertices.
        // Casting absolute world coordinates first breaks the fill far
        // from spawn.
        shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) ->
                Render3DUtil.vertexBoxFill(matrices,
                        WorldOverlayRenderer.quads(true),
                        new AABB(pos.getX() + minX - cameraPos.x,
                                pos.getY() + minY - cameraPos.y,
                                pos.getZ() + minZ - cameraPos.z,
                                pos.getX() + maxX - cameraPos.x,
                                pos.getY() + maxY - cameraPos.y,
                                pos.getZ() + maxZ - cameraPos.z),
                        opaqueRgb, fillAlphaScale)
        );
    }
}
