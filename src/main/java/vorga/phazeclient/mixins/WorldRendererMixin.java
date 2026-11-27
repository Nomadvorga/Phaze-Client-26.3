/*
 * Includes ported logic from the "hitrange" mod by uku3lig (uku),
 * https://github.com/uku3lig/hitrange, MIT License. See per-method
 * comments below for attribution.
 */
package vorga.phazeclient.mixins;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.render.Render3DUtil;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.api.system.shape.implement.Blur;
import vorga.phazeclient.implement.features.modules.hud.NametagHud;
import vorga.phazeclient.implement.features.modules.other.BlockOverlay;
import vorga.phazeclient.implement.features.modules.other.HitRange;
import vorga.phazeclient.implement.features.modules.other.MotionBlur;
import vorga.phazeclient.implement.features.modules.other.NoRender;
import vorga.phazeclient.implement.features.modules.other.WeatherChanger;
import vorga.phazeclient.implement.hitrange.HitRangeCircleRenderer;

import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.FogParameters;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.resource.ResourceHandle;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.vertex.VertexFormat;

/**
 * Consolidated mixin for {@link LevelRenderer}, merging:
 * <ul>
 *   <li>WeatherChanger ({@code renderWeather} cancel)</li>
 *   <li>MotionBlur (frame-pair matrix capture on {@code render})</li>
 *   <li>HitRange (self-circle on {@code renderEntities} TAIL) -
 *       ported from <a href="https://github.com/uku3lig/hitrange">uku's
 *       hitrange</a> mod (MIT)</li>
 *   <li>World-overlay frame capture (drawn after the world pass)</li>
 *   <li>BlockOverlay (outline tint + filled face draw)</li>
 * </ul>
 * The Sodium-incompatible {@code WorldRendererChunkAnimatorMixin} stays
 * in its own file because PhazeMixinPlugin gates it on the absence of
 * Sodium; merging it here would either disable Phaze's other features
 * under Sodium or fail to apply at all.
 */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererMixin {

    // ---------------------------------------------------------------
    // HitRange shadows
    // ---------------------------------------------------------------

    @Shadow @Final private EntityRenderDispatcher entityRenderDispatcher;

    // ---------------------------------------------------------------
    // MotionBlur unique state
    // ---------------------------------------------------------------

    @Unique private final Matrix4f phaze$prevModelView = new Matrix4f();
    @Unique private final Matrix4f phaze$prevProjection = new Matrix4f();
    @Unique private final Matrix4f phaze$currentProjection = new Matrix4f();
    @Unique private final Vector3f phaze$prevCameraPos = new Vector3f();
    @Unique private final Vector3f phaze$currentCameraPos = new Vector3f();
    @Unique private boolean phaze$motionHistoryValid;
    @Unique private Object phaze$lastScreen;

    // ---------------------------------------------------------------
    // WeatherChanger: cancel weather render when Clear is forced
    // ---------------------------------------------------------------

    @Inject(method = "addWeatherPass", at = @At("HEAD"), cancellable = true)
    private void phaze$cancelWeatherIfClear(FrameGraphBuilder builder, Vec3 cameraPos, float tickDelta, FogParameters fog, CallbackInfo ci) {
        NoRender noRender = NoRender.getInstance();
        if (noRender != null && noRender.isEnabled() && noRender.rain.isValue()) {
            ci.cancel();
            return;
        }
        WeatherChanger weatherChanger = WeatherChanger.getInstance();
        if (weatherChanger.isWeatherOverrideActive() && weatherChanger.weatherType.getSelected().equals("Clear")) {
            ci.cancel();
        }
    }

    // ---------------------------------------------------------------
    // MotionBlur: capture matrix pair around the render frame
    // ---------------------------------------------------------------

    @Inject(method = "renderLevel", at = @At("HEAD"), require = 1)
    private void phaze$motionBlurSetMatrices(GraphicsResourceAllocator allocator, DeltaTracker tickCounter, boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer, Matrix4f positionMatrix, Matrix4f projectionMatrix, CallbackInfo ci) {
        WorldOverlayRenderer.beginFrame(positionMatrix, projectionMatrix, camera, tickCounter);
        Minecraft client = Minecraft.getInstance();
        Object currentScreen = client == null ? null : client.screen;
        if (currentScreen != phaze$lastScreen) {
            // Opening/closing a Screen can change the camera/FOV and the
            // framebuffer path without rendering a comparable world frame.
            // Do not use the pre-GUI matrix pair for the first frame after the
            // transition: that produces a full-screen motion streak over
            // world-space text and HUD-adjacent overlays until F3+T rebuilds
            // the post-effect state.
            phaze$lastScreen = currentScreen;
            phaze$motionHistoryValid = false;
        }
        if (!MotionBlur.getInstance().isEnabled()) {
            phaze$motionHistoryValid = false;
            return;
        }
        float tickDelta = tickCounter.getGameTimeDeltaPartialTick(true);
        float fov = ((GameRendererAccessor) gameRenderer).invokeGetFov(camera, tickDelta, true);
        phaze$currentProjection.set(gameRenderer.getProjectionMatrix(fov));
        Vec3 cameraPosition = camera.getPosition();
        phaze$currentCameraPos.set(
                (float) (cameraPosition.x % 30000f),
                (float) (cameraPosition.y % 30000f),
                (float) (cameraPosition.z % 30000f)
        );
        if (!phaze$motionHistoryValid) {
            phaze$prevModelView.set(positionMatrix);
            phaze$prevProjection.set(phaze$currentProjection);
            phaze$prevCameraPos.set(phaze$currentCameraPos);
            phaze$motionHistoryValid = true;
        }
        MotionBlur.getInstance().shader.setFrameMotionBlur(positionMatrix, phaze$prevModelView,
                phaze$currentProjection,
                phaze$prevProjection,
                phaze$currentCameraPos,
                phaze$prevCameraPos
        );
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void phaze$motionBlurSetOldMatrices(GraphicsResourceAllocator allocator, DeltaTracker tickCounter, boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer, Matrix4f positionMatrix, Matrix4f projectionMatrix, CallbackInfo ci) {
        if (!MotionBlur.getInstance().isEnabled()) return;
        phaze$prevModelView.set(positionMatrix);
        phaze$prevProjection.set(phaze$currentProjection);
        phaze$prevCameraPos.set(phaze$currentCameraPos);
    }

    // ---------------------------------------------------------------
    // HitRange (self-circle) — ported from uku's hitrange mod (MIT).
    // ---------------------------------------------------------------

    @Inject(method = "renderEntities", at = @At("HEAD"))
    private void phaze$prepareNametagBlurFrame(
            PoseStack matrices,
            MultiBufferSource.BufferSource immediate,
            Camera camera,
            DeltaTracker tickCounter,
            List<Entity> entities,
            CallbackInfo ci
    ) {
        NametagHud module = NametagHud.getInstance();
        Minecraft client = Minecraft.getInstance();
        boolean hidden = client != null
                && client.options != null
                && module.hideInF1.isValue()
                && client.options.hideGui;
        boolean capture = !entities.isEmpty()
                && module.isEnabled()
                && module.background.isValue()
                && module.backgroundBlurRadius.getValue() > 0.0f
                && !hidden;
        Blur.INSTANCE.beginWorldSpaceFrame(capture);
    }

    @Inject(method = "renderEntities", at = @At(value = "TAIL"))
    private void phaze$drawHitRangeSelf(
            PoseStack matrices,
            MultiBufferSource.BufferSource immediate,
            Camera camera,
            DeltaTracker tickCounter,
            List<Entity> entities,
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

        float tickDelta = tickCounter.getGameTimeDeltaPartialTick(false);
        double px = Mth.lerp(tickDelta, player.xOld, player.getX());
        double py = Mth.lerp(tickDelta, player.yOld, player.getY());
        double pz = Mth.lerp(tickDelta, player.zOld, player.getZ());

        matrices.pushPose();
        try {
            Vec3 cameraPos = camera.getPosition();
            matrices.translate(px - cameraPos.x, py - cameraPos.y, pz - cameraPos.z);
            HitRangeCircleRenderer.drawCircle(matrices, px, py, pz, player.getId(),
                    player.getGameProfile().getName(), 0.0F);
        } finally {
            matrices.popPose();
        }
    }

    // ---------------------------------------------------------------
    // FT helper / Snowball / Predictions overlay layers
    // ---------------------------------------------------------------

    @Redirect(
            method = {
                    "entityOutlineTarget",
                    "getTranslucentTarget",
                    "getItemEntityTarget",
                    "getParticlesTarget",
                    "getWeatherTarget",
                    "getCloudsTarget"
            },
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/resource/ResourceHandle;get()Ljava/lang/Object;"
            ),
            require = 0
    )
    private Object phaze$safeFabulousFramebufferHandle(ResourceHandle<?> handle) {
        try {
            return handle.get();
        } catch (NullPointerException ignored) {
            // A deferred third-party buffer may outlive its FrameGraph pass.
            // Falling back to the currently bound target is safe and matches
            // the null-handle behavior used by vanilla's render phases.
            return null;
        }
    }

    // ---------------------------------------------------------------
    // BlockOverlay: outline tint + filled face draw
    // ---------------------------------------------------------------

    @ModifyArg(method = "renderBlockOutline",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;renderHitOutline(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)V"),
            index = 8)
    private int phaze$tintOutline(int original) {
        BlockOverlay module = BlockOverlay.getInstance();
        if (module == null || !module.isEnabled()) {
            return original;
        }
        return module.outlineColor.getColor();
    }

    @WrapOperation(method = "renderBlockOutline", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderHitOutline(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)V"), require = 1)
    private void phaze$bufferBlockOutline(LevelRenderer renderer, PoseStack matrices, VertexConsumer vanilla,
                                         Entity entity, double x, double y, double z, BlockPos pos, BlockState state,
                                         int color, Operation<Void> original) {
        BlockOverlay module = BlockOverlay.getInstance();
        VertexConsumer output = module != null && module.isEnabled()
                ? WorldOverlayRenderer.buffer(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL, 1, true) : vanilla;
        original.call(renderer, matrices, output, entity, x, y, z, pos, state, color);
    }

    @Inject(method = "renderBlockOutline", at = @At("HEAD"))
    private void phaze$drawFill(Camera camera,
                                MultiBufferSource.BufferSource vertexConsumers,
                                PoseStack matrices,
                                boolean translucent,
                                CallbackInfo ci) {
        BlockOverlay module = BlockOverlay.getInstance();
        if (module == null || !module.isEnabled()) return;
        if (!"Filled".equalsIgnoreCase(module.style.getSelected())) return;

        if (!translucent) return;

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
                net.minecraft.world.phys.shapes.CollisionContext.of(camera.getEntity()));
        if (shape.isEmpty()) return;

        Vec3 cameraPos = camera.getPosition();
        int fillColor = module.fillColor.getColor();
        float fillAlphaScale = ((fillColor >>> 24) & 0xFF) / 255.0F;
        int opaqueRgb = 0xFF000000 | (fillColor & 0x00FFFFFF);

        // Match Predictions: subtract the camera while still in double
        // precision, then emit small camera-relative float vertices.
        // Casting absolute world coordinates first breaks the fill far
        // from spawn.
        shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) ->
                Render3DUtil.vertexBoxFill(matrices,
                        WorldOverlayRenderer.buffer(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR, 1, true),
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
