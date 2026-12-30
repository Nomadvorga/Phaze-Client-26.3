package vorga.phazeclient.implement.features.modules.trajectory;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.DeltaTracker;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.animation.Animation;
import vorga.phazeclient.api.system.animation.Direction;
import vorga.phazeclient.api.system.animation.implement.DecelerateAnimation;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;

public final class PredictionsRenderer {
    private static PredictionRenderBatch batch;
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static final java.util.ArrayList<HeldPredictionView> TRAJECTORIES = new java.util.ArrayList<>(3);
    private static final java.util.ArrayList<HeldPredictionView> HELD_VIEWS = new java.util.ArrayList<>(3);
    private static final Matrix4f CENTER_FORWARD = new Matrix4f();
    private static final Matrix4f LINE_FORWARD = new Matrix4f();
    private static final Matrix4f CENTER_INVERSE = new Matrix4f();
    private static final HeldLaunchState HELD_LAUNCH = new HeldLaunchState();
    private static final HeldLineAnchor HELD_LINE_ANCHOR = new HeldLineAnchor();
    private static final Animation entityGrow;
    private static boolean diagnostics;
    private static long diagnosticFrame;
    private static FrameStats lastFrame;

    public static void setDiagnosticsEnabled(boolean enabled) {
        diagnostics = enabled;
        lastFrame = null;
    }

    public static FrameStats frameStats() { return lastFrame; }

    public record FrameStats(long frame, java.util.List<Integer> liveEntityIds, int liveTrailsVisited,
                             int livePaths, int livePathsWithLines, int heldPaths, int nearestSegmentsTested, int nearestGroupsRejected,
                             int lineSegments, int rejectedLineSegments, int spheres, int rings, int glows,
                             int drawSubmissions, int vertices, int indices, int uploadBytes, int linePositionTransforms) {
        public FrameStats { liveEntityIds = java.util.List.copyOf(liveEntityIds); }
    }

    static {
        entityGrow = new DecelerateAnimation().setMs(180).setValue(1);
        entityGrow.setDirection(Direction.BACKWARDS);
    }

    private PredictionsRenderer() {}

    private static void resetHeld() {
        TRAJECTORIES.clear();
        for (int i = 0; i < HELD_VIEWS.size(); i++) HELD_VIEWS.get(i).reset();
        HELD_LAUNCH.reset();
        HELD_LINE_ANCHOR.reset();
    }

    /** Client thread only. Do not allocate native memory for a disabled module or a resource reset. */
    public static void clear() {
        resetHeld();
        lastFrame = null;
        entityGrow.setDirectionAndFinish(Direction.BACKWARDS);
        PredictionRenderBatch previous = batch;
        batch = null;
        if (previous != null) previous.close();
    }

    private static Vec3 lerpedEyePos(Minecraft mc, DeltaTracker tickCounter) {
        return mc.player.getEyePosition(tickCounter.getGameTimeDeltaPartialTick(false));
    }

    public static void render(PoseStack matrices, Vec3 cameraPos, DeltaTracker tickCounter) {
        if (diagnostics) lastFrame = null;
        Predictions module = Predictions.getInstance();
        Minecraft mc = Minecraft.getInstance();
        if (module == null || !module.isEnabled() || mc == null || mc.player == null || mc.level == null) {
            if (!TRAJECTORIES.isEmpty()) resetHeld();
            return;
        }

        var trails = module.getTrails();
        boolean held = module.shouldPredictHeld();
        if (!held && trails.isEmpty() && !diagnostics) {
            if (!TRAJECTORIES.isEmpty()) resetHeld();
            entityGrow.setDirection(Direction.BACKWARDS);
            return;
        }
        Matrix4f projection = WorldOverlayRenderer.projectionMatrix(PROJECTION);
        CENTER_FORWARD.set(projection).mul(WorldOverlayRenderer.view()).mul(matrices.last().pose());
        TRAJECTORIES.clear();
        var trajectories = TRAJECTORIES;
        if (held) collectHeldHand(mc, module, tickCounter, matrices, cameraPos, trajectories);
        if (trajectories.isEmpty()) {
            resetHeld();
            entityGrow.setDirection(Direction.BACKWARDS);
            if (trails.isEmpty() && !diagnostics) return;
        }

        int accent = module.resolveAccentColor();
        int entityAccent = module.entityColorEnabled.isValue() ? module.resolveEntityHitColor() : accent;
        float tickDelta = tickCounter.getGameTimeDeltaPartialTick(false);
        float width = Math.max(1.0F, module.lineWidth.getInt());
        float fadeDistance = module.fadeTrail.isValue() ? module.fadeDistance.getValue() : 0;
        boolean showMarkers = module.showImpactSphere.isValue();
        boolean sphere = !"Circle".equalsIgnoreCase(module.impactMarkerStyle.getSelected());
        float baseRadius = module.impactSphereRadius.getValue();
        float yOffset = module.sphereYOffset.getValue();
        float thickness = module.circleThickness.getValue();
        int sphereAlpha = Math.max(0, Math.min(255, Math.round(module.sphereOpacity.getValue() * 2.55F)));
        float strength = module.glowStrength.getValue();
        float haloScale = 1.6F + strength * 1.4F;
        int haloAlpha = showMarkers && module.showGlow.isValue()
                ? Math.max(0, Math.min(255, Math.round(110.0F * Math.min(2.0F, strength) * phaze$pulseFactor(module)))) : 0;
        float focalPixels = Math.max(Math.abs(projection.m00()) * mc.getWindow().getWidth(),
                Math.abs(projection.m11()) * mc.getWindow().getHeight()) * 0.5F;

        boolean anyEntity = false;
        if (showMarkers) {
            for (HeldPredictionView view : trajectories) {
                if (view.result().type() == HitResult.Type.ENTITY) { anyEntity = true; break; }
            }
        }
        entityGrow.setDirection(anyEntity ? Direction.FORWARDS : Direction.BACKWARDS);
        float entityScale = 1.0F + 0.30F * entityGrow.getOutputFloat();

        if (batch == null) batch = new PredictionRenderBatch();
        batch.begin(matrices, mc.gameRenderer.mainCamera().rotation(), CENTER_FORWARD, focalPixels, width, sphere);
        LINE_FORWARD.set(projection).scale(PredictionLineCuller.VIEW_SHRINK)
                .mul(WorldOverlayRenderer.view()).mul(matrices.last().pose());
        batch.cullLines(LINE_FORWARD, Math.min(mc.getWindow().getWidth(), mc.gameRenderer.mainRenderTarget().width),
                Math.min(mc.getWindow().getHeight(), mc.gameRenderer.mainRenderTarget().height));
        java.util.List<Integer> liveIds = diagnostics ? new java.util.ArrayList<>() : null;
        int visited = 0, livePaths = 0, livePathsWithLines = 0, nearestSegments = 0, nearestGroups = 0;
        try {
            for (var trail : trails) {
                visited++;
                var result = trail.result;
                if (trail.entity != null) {
                    Vec3 position = new Vec3(
                            net.minecraft.util.Mth.lerp(tickDelta, trail.entity.xo, trail.entity.getX()),
                            net.minecraft.util.Mth.lerp(tickDelta, trail.entity.yo, trail.entity.getY()),
                            net.minecraft.util.Mth.lerp(tickDelta, trail.entity.zo, trail.entity.getZ()));
                    var points = trail.renderPath(position);
                    if (points != null && points.size() >= 2) {
                        int color = result != null && result.type() == HitResult.Type.ENTITY ? entityAccent : accent;
                        int before = batch.lineSegments();
                        batch.trail(points, cameraPos, color, fadeDistance);
                        livePaths++;
                        if (batch.lineSegments() > before) livePathsWithLines++;
                        if (liveIds != null) {
                            liveIds.add(trail.entity.getId());
                            nearestSegments += points.testedSegments();
                            nearestGroups += points.rejectedGroups();
                        }
                    }
                }
                if (showMarkers && result != null && result.type() != HitResult.Type.MISS && result.impact() != null) {
                    boolean entity = result.type() == HitResult.Type.ENTITY;
                    appendMarker(result.impact(), entity, result.face(), false, cameraPos, sphere, baseRadius,
                            yOffset, thickness, entity ? entityAccent : accent, sphereAlpha, haloScale, haloAlpha);
                }
            }
            for (HeldPredictionView view : trajectories) {
                batch.path(view, cameraPos, view.result().type() == HitResult.Type.ENTITY ? entityAccent : accent);
            }
            if (showMarkers) {
                for (HeldPredictionView view : trajectories) {
                    var result = view.result();
                    if (result.type() == HitResult.Type.MISS) continue;
                    boolean entity = result.type() == HitResult.Type.ENTITY;
                    appendMarker(view.impact(), entity, result.face(), true, cameraPos, sphere,
                            entity ? baseRadius * entityScale : baseRadius, yOffset, thickness,
                            entity ? entityAccent : accent, sphereAlpha, haloScale, haloAlpha);
                }
            }
            batch.draw();
            if (liveIds != null) {
                lastFrame = new FrameStats(++diagnosticFrame, liveIds, visited, livePaths, livePathsWithLines, trajectories.size(),
                        nearestSegments, nearestGroups, batch.lineSegments(), batch.rejectedLineSegments(), batch.spheres(),
                        batch.rings(), batch.glows(), batch.draws(), batch.vertices(), batch.indices(), batch.uploadBytes(), batch.linePositionTransforms());
            }
        } finally {
            batch.discard();
        }
    }

    private static void appendMarker(Vec3 impact, boolean entity, net.minecraft.core.Direction face,
                                     boolean held, Vec3 camera, boolean sphere, float radius, float yOffset,
                                     float thickness, int accent, int sphereAlpha, float haloScale, int haloAlpha) {
        double x = impact.x - camera.x, y = impact.y - camera.y, z = impact.z - camera.z;
        if (held && entity) {
            double distance = Math.sqrt(x * x + y * y + z * z);
            if (distance >= 1.0E-4) {
                double shift = radius * 1.05 / distance;
                x -= x * shift;
                y -= y * shift;
                z -= z * shift;
            }
        }
        float nx = entity ? 0 : face.getStepX(), ny = entity ? 1 : face.getStepY(), nz = entity ? 0 : face.getStepZ();
        if (!entity) {
            if (sphere) y += yOffset;
            else { x += nx * 0.02F; y += ny * 0.02F; z += nz * 0.02F; }
        }
        float cx = (float) x, cy = (float) y, cz = (float) z;
        float haloRadius = radius * haloScale;
        if (haloAlpha > 0 && batch.visible(cx, cy, cz, haloRadius * 1.415F)) {
            batch.glow(cx, cy, cz, haloRadius, (haloAlpha << 24) | (accent & 0x00FFFFFF));
        }
        if (sphere) {
            if (sphereAlpha > 0 && batch.visible(cx, cy, cz, radius)) {
                batch.sphere(cx, cy, cz, radius, (sphereAlpha << 24) | (accent & 0x00FFFFFF));
            }
        } else {
            float ringRadius = entity ? radius : radius * 1.35F;
            if (batch.visible(cx, cy, cz, ringRadius + thickness * 0.5F)) {
                batch.ring(cx, cy, cz, nx, ny, nz, ringRadius, thickness, accent);
            }
        }
    }

    private static void collectHeldHand(Minecraft mc, Predictions module,
                                        DeltaTracker tickCounter,
                                        PoseStack matrices, Vec3 cameraPos,
                                        java.util.List<HeldPredictionView> out) {
        Player p = mc.player;
        ItemStack main = p.getMainHandItem();
        ItemStack off = p.getOffhandItem();
        ItemStack chosen = pickThrowable(module, main, off);
        if (chosen == null) return;

        Predictions.HeldType type = module.classifyHeldStack(chosen);
        if (type == Predictions.HeldType.BOW || type == Predictions.HeldType.TRIDENT) {
            if (!p.isUsingItem()) return;
            ItemStack active = p.getUseItem();
            if (active == null || active.isEmpty()) return;
            if (!ItemStack.isSameItemSameComponents(active, chosen)) return;
        }
        double speed = module.initialVelocityFor(type, chosen, mc);
        if (speed <= 0.0) return;

        float delta = tickCounter.getGameTimeDeltaPartialTick(false);
        HELD_LAUNCH.update(mc.level, p, type, mc.level.getGameTime(), p.getYRot(), p.getXRot(),
                p.getDeltaMovement(), p.onGround(), speed);
        boolean aiming = HELD_LAUNCH.needsFrameSampling();
        Vec3 look = p.getViewVector(1.0F);
        Vec3 start = ProjectilePhysics.launchPosition(new Vec3(p.getX(), p.getEyeY(), p.getZ()));
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        Vec3 visualStart = ProjectilePhysics.launchPosition(firstPerson ? cameraPos : lerpedEyePos(mc, tickCounter));
        if (aiming) {
            start = visualStart;
            speed = HELD_LAUNCH.speed(delta);
        }
        Vec3 motion = Predictions.initialMotionFor(type, p.getYRot(), p.getXRot(), speed,
                aiming ? HELD_LAUNCH.movement(delta) : p.getDeltaMovement(), aiming ? false : p.onGround());
        if (firstPerson) CENTER_INVERSE.set(CENTER_FORWARD).invert();
        ProjectilePhysics.Profile profile = ProjectilePhysics.Profile.forHeld(type);

        int boltCount = type == Predictions.HeldType.CROSSBOW ? module.loadedCrossbowProjectileCount(chosen) : 1;
        if (boltCount > 1) {
            Vec3 up = p.getUpVector(1.0F);
            float spread = module.hasMultishot(chosen) ? 10.0F : 0.0F;
            for (int bolt = 0; bolt < boltCount; bolt++) {
                float angle = ProjectilePhysics.crossbowAngle(bolt, boltCount, spread);
                Vec3 fanMotion = ProjectilePhysics.crossbowMotion(look, up, angle, speed);
                Predictions.TrajectoryResult r = module.predictCached(start, fanMotion, profile, p);
                if (r == null || r.path() == null || r.path().size() < 2) continue;
                collectHeldView(mc, type, bolt, boltCount, angle, r, tickCounter, aiming, firstPerson, visualStart,
                        matrices, cameraPos, out);
            }
            return;
        }

        if (type == Predictions.HeldType.CROSSBOW) {
            motion = ProjectilePhysics.crossbowMotion(look, p.getUpVector(1.0F), 0.0F, speed);
        }
        Predictions.TrajectoryResult result = module.predictCached(start, motion, profile, p);
        if (result == null || result.path() == null || result.path().size() < 2) return;
        collectHeldView(mc, type, 0, 1, 0.0F, result, tickCounter, aiming, firstPerson, visualStart,
                matrices, cameraPos, out);
    }

    private static void collectHeldView(Minecraft mc, Predictions.HeldType type, int bolt, int boltCount,
                                        float angle, Predictions.TrajectoryResult result, DeltaTracker tickCounter,
                                        boolean immediate, boolean firstPerson, Vec3 visualStart,
                                        PoseStack matrices, Vec3 cameraPos, java.util.List<HeldPredictionView> out) {
        while (HELD_VIEWS.size() <= bolt) HELD_VIEWS.add(new HeldPredictionView());
        HeldPredictionView view = HELD_VIEWS.get(bolt);
        if (!immediate && (HELD_LAUNCH.isSamplingSurface()
                || view.needsSurfaceSampling(mc.level, mc.player, type, mc.level.getGameTime(), result))) {
            HELD_LAUNCH.sampleSurfaceTransition();
            immediate = true;
            float delta = tickCounter.getGameTimeDeltaPartialTick(false);
            double speed = HELD_LAUNCH.speed(delta);
            Vec3 motion = type == Predictions.HeldType.CROSSBOW
                    ? ProjectilePhysics.crossbowMotion(mc.player.getViewVector(1), mc.player.getUpVector(1), angle, speed)
                    : Predictions.initialMotionFor(type, mc.player.getYRot(), mc.player.getXRot(), speed,
                            HELD_LAUNCH.movement(delta), false);
            Predictions.TrajectoryResult sampled = Predictions.getInstance().predictCached(visualStart, motion,
                    ProjectilePhysics.Profile.forHeld(type), mc.player);
            if (sampled != null && sampled.path() != null && sampled.path().size() >= 2) result = sampled;
        }
        view.update(mc.level, mc.player, type, boltCount, angle, mc.level.getGameTime(),
                mc.player.getYRot(), mc.player.getXRot(), result);
        if (immediate) view.useImmediateResult();
        view.prepare(tickCounter.getGameTimeDeltaPartialTick(false));
        if (!firstPerson) {
            HELD_LINE_ANCHOR.reset();
            view.setWorldLaunchOrigin(visualStart);
        } else {
            Vec3 lineOrigin;
            if (out.isEmpty()) {
                float delta = tickCounter.getGameTimeDeltaPartialTick(false);
                double speed = HELD_LAUNCH.speed(delta);
                Vec3 movement = HELD_LAUNCH.movement(delta);
                Vec3 aimMotion = type == Predictions.HeldType.CROSSBOW
                        ? ProjectilePhysics.crossbowMotion(mc.player.getViewVector(1), mc.player.getUpVector(1), 0, speed)
                        : Predictions.initialMotionFor(type, mc.player.getYRot(), mc.player.getXRot(), speed,
                                Vec3.ZERO, false);
                lineOrigin = HELD_LINE_ANCHOR.updateForLaunch(mc.level, mc.player, type, mc.level.getGameTime(), System.nanoTime(),
                        PROJECTION, WorldOverlayRenderer.view(),
                        matrices.last().pose(), CENTER_INVERSE,
                        cameraPos, visualStart, aimMotion, movement, ProjectilePhysics.Profile.forHeld(type));
            } else {
                lineOrigin = HELD_LINE_ANCHOR.origin();
            }
            view.setLineOrigin(lineOrigin, CENTER_FORWARD, CENTER_INVERSE, cameraPos);
        }
        out.add(view);
    }

    private static float phaze$pulseFactor(Predictions module) {
        if (!module.glowPulsate.isValue()) return 1.0F;
        float speed = module.glowPulsateSpeed.getValue();
        if (speed <= 0.0F) speed = 0.0001F;
        double t = (System.nanoTime() / 1_000_000_000.0) * speed;
        float s = (float) (0.5 + 0.5 * Math.sin(t * Math.PI * 2.0));
        return 0.1F + s * 0.9F;
    }

    private static ItemStack pickThrowable(Predictions module, ItemStack main, ItemStack off) {
        if (module.classifyHeldStack(main) != Predictions.HeldType.NONE) return main;
        if (module.classifyHeldStack(off) != Predictions.HeldType.NONE) return off;
        return null;
    }
}
