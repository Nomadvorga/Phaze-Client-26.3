package vorga.phazeclient.implement.cosmetics;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * Generic client-side spring simulation for hierarchical back cosmetics.
 * It consumes player motion only; no packets or server state are required.
 */
final class CosmeticsPhysics {
    private static final CosmeticsPhysics INSTANCE = new CosmeticsPhysics();
    private static final long PREVIEW_EPOCH_NANOS = System.nanoTime();

    /** One tiny spring state per rendered player; never shared across entities. */
    private final Map<Player, Simulation> simulations = new java.util.WeakHashMap<>();
    /** Independent root-position springs for companion pets. */
    private final Map<Integer, CompanionSimulation> companionSimulations = new HashMap<>();

    private CosmeticsPhysics() {
    }

    static CosmeticsPhysics getInstance() {
        return INSTANCE;
    }

    Pose sample(Player player, AvatarRenderState state,
                boolean preview, float idleAmplitude) {
        return sample(player, state, preview, idleAmplitude, 0.0D);
    }

    Pose sample(Player player, AvatarRenderState state,
                boolean preview, float idleAmplitude, double distanceSq) {
        if (preview) {
            // Keep the phase close to zero. Converting the JVM's absolute
            // nano time to float loses enough precision after a long session
            // to make this advance in visible ~5 FPS steps.
            double time = (System.nanoTime() - PREVIEW_EPOCH_NANOS) / 1_000_000_000.0D;
            return new Pose((float) Math.sin(time * 1.7D) * idleAmplitude * 0.38F, 0.0F);
        }

        return sampleWorld(player, state, idleAmplitude, distanceSq, System.nanoTime());
    }

    Pose sampleWorld(Player player, AvatarRenderState state, float idleAmplitude, double distanceSq, long now) {
        double updatePeriod = CosmeticsLod.physicsInterval(distanceSq);
        Simulation simulation = simulations.get(player);
        if (simulation == null) {
            simulation = new Simulation(state.bodyRot, now);
            simulations.put(player, simulation);
        }
        if (updatePeriod > 0 && simulation.poseReady
                && now - simulation.lastUpdateNanos < simulation.poseIntervalNanos) {
            return simulation.interpolatedPose(now);
        }
        Vec3 velocity = player.getDeltaMovement();
        boolean resting = updatePeriod > 0 && velocity.lengthSqr() < 1.0E-6
                && !player.isFallFlying() && !player.isCrouching() && !player.isSprinting()
                && state.walkAnimationSpeed < 0.001F;
        if (!resting || simulation.lastYaw != state.bodyRot) simulation.lastMotion = now;
        else if (simulation.lastMotion == 0 || now - simulation.lastMotion > 1_500_000_000L) {
            simulation.poseReady = false;
            return CosmeticsRenderer.STATIC_POSE;
        }
        long periodNanos = updatePeriod > 0.0D ? (long) (updatePeriod * 1_000_000_000.0D) : 0L;

        float dt = simulation.lastUpdateNanos == 0L
                ? 1.0F / 60.0F
                : Math.min(Math.max(0.05F, (float) updatePeriod), Math.max(1.0F / 1000.0F,
                (now - simulation.lastUpdateNanos) / 1_000_000_000.0F));
        if (periodNanos > 0L) simulation.capturePoseBeforeUpdate();
        simulation.lastUpdateNanos = now;

        float horizontalSpeed = (float) Math.sqrt(
                velocity.x * velocity.x + velocity.z * velocity.z
        );
        float rawMovement = Mth.clamp(horizontalSpeed / 0.28F, 0.0F, 1.65F);
        if (updatePeriod > 0) rawMovement = Math.max(rawMovement, state.walkAnimationSpeed);
        float sprint = player.isSprinting() ? 1.0F : 0.0F;

        // bodyYaw is already interpolated for this render frame. Sampling the
        // entity's tick yaw here produced a 20 Hz staircase during fast turns.
        float yaw = state.bodyRot;
        float yawDelta = Mth.wrapDegrees(yaw - simulation.lastYaw);
        simulation.lastYaw = yaw;
        float rawTurnLag = Mth.clamp(-yawDelta * 0.82F, -13.0F, 13.0F);

        // Velocity is still updated by game ticks. These input springs remove
        // the 20 Hz target steps before they reach the visible wing springs.
        simulation.movementInput.update(rawMovement, dt, 58.0F, 13.0F);
        simulation.verticalInput.update((float) velocity.y, dt, 62.0F, 14.0F);
        simulation.turnInput.update(rawTurnLag, dt, 74.0F, 15.0F);
        float movement = simulation.movementInput.value;
        float vertical = simulation.verticalInput.value;
        float turnLag = simulation.turnInput.value;

        float airborneFlex = 0.0F;
        if (!player.onGround()) {
            if (vertical > 0.0F) {
                airborneFlex = -Mth.clamp(vertical * 13.0F, 1.0F, 6.0F);
            } else {
                airborneFlex = Mth.clamp(-vertical * 12.0F, 1.0F, 7.0F);
            }
        }

        // Render-state age already contains the interpolated tick age.
        float age = state.ageInTicks;
        float stepPulse = Mth.sin(age * 0.72F) * movement * 1.8F;
        float idle = updatePeriod > 0 ? 0 : Mth.sin(age * 0.12F) * idleAmplitude;

        // Springs act on articulated segments. The mount follows the vanilla torso exactly.
        simulation.segmentPitch.update(
                idle + movement * 2.4F + sprint * 4.5F + airborneFlex + stepPulse,
                dt, 72.0F, 11.0F
        );
        simulation.segmentYaw.update(turnLag * 0.82F, dt, 86.0F, 12.0F);

        boolean airborne = !player.onGround() && !player.isInWater() && !player.isInLava()
                && !player.isPassenger() && !player.onClimbable();
        boolean glide = player.isFallFlying() || (airborne && vertical < -.16F);
        boolean flap = airborne && !glide && vertical > .05F;
        boolean fold = !airborne && !glide && player.isCrouching();
        // One time constant keeps the three weights plus the remaining idle weight normalized.
        float blend = (float) -Math.expm1(-dt * 8.0F);
        simulation.flap = Mth.lerp(blend, simulation.flap, flap ? 1 : 0);
        simulation.glide = Mth.lerp(blend, simulation.glide, glide ? 1 : 0);
        simulation.fold = Mth.lerp(blend, simulation.fold, fold ? 1 : 0);
        Pose result = new Pose(simulation.segmentPitch.value, simulation.segmentYaw.value,
                simulation.flap, simulation.glide, simulation.fold);
        if (periodNanos <= 0L) {
            simulation.poseReady = false;
            return result;
        }
        simulation.capturePoseAfterUpdate(result, now, periodNanos);
        return simulation.interpolatedPose(now);
    }

    CompanionPose sampleCompanion(
            Player player,
            AvatarRenderState state,
            boolean preview,
            float intensity
    ) {
        double time = (System.nanoTime() - PREVIEW_EPOCH_NANOS)
                / 1_000_000_000.0D;
        if (preview) {
            return new CompanionPose(
                    0.72F,
                    -0.40F + (float) Math.sin(time * 2.1D) * 0.025F,
                    0.08F
            );
        }

        long now = System.nanoTime();
        if (companionSimulations.size() > 256) {
            companionSimulations.clear();
        }
        CompanionSimulation simulation = companionSimulations.computeIfAbsent(
                player.getId(), ignored -> new CompanionSimulation(now)
        );
        float dt = Math.min(0.05F, Math.max(
                1.0F / 1000.0F,
                (now - simulation.lastUpdateNanos) / 1_000_000_000.0F
        ));
        simulation.lastUpdateNanos = now;

        Vec3 velocity = player.getDeltaMovement();
        float yawRadians = (float) Math.toRadians(state.bodyRot);
        float sin = Mth.sin(yawRadians);
        float cos = Mth.cos(yawRadians);

        // Convert world velocity to the already-rotated body coordinate
        // system. The target moves opposite to velocity, so the companion
        // visibly trails behind walking, strafing and creative flight.
        float localSide = (float) velocity.x * cos
                + (float) velocity.z * sin;
        float localForward = -(float) velocity.x * sin
                + (float) velocity.z * cos;
        float strength = Mth.clamp(intensity, 0.0F, 1.0F);
        float targetX = 0.72F - Mth.clamp(
                localSide * 1.25F * strength, -0.34F, 0.34F
        );
        float targetY = -0.40F - Mth.clamp(
                (float) velocity.y * 0.72F * strength, -0.34F, 0.34F
        );
        // Positive body-local Z is the player's back. Forward movement must
        // therefore increase Z so the companion visibly trails behind.
        float targetZ = 0.08F + Mth.clamp(
                localForward * 1.55F * strength, -0.48F, 0.48F
        );

        // Slightly softer than the wing springs: this gives pets a readable
        // delayed follow without tick-rate stepping and costs three scalar
        // spring updates per rendered pet.
        float stiffness = Mth.lerp(strength, 55.0F, 27.0F);
        float damping = Mth.lerp(strength, 11.0F, 7.0F);
        simulation.x.update(targetX, dt, stiffness, damping);
        simulation.y.update(targetY, dt, stiffness * 0.88F, damping * 0.94F);
        simulation.z.update(targetZ, dt, stiffness, damping);

        return new CompanionPose(
                simulation.x.value,
                simulation.y.value
                        + (float) Math.sin(time * 2.1D) * 0.025F,
                simulation.z.value
        );
    }

    record Pose(float segmentPitch, float segmentYaw, float flap, float glide, float fold) {
        Pose(float segmentPitch, float segmentYaw) {
            this(segmentPitch, segmentYaw, 0, 0, 0);
        }
    }

    record CompanionPose(float x, float y, float z) {
    }

    private static final class Simulation {
        private float flap, glide, fold;
        private final Spring segmentPitch = new Spring();
        private final Spring segmentYaw = new Spring();
        private final Spring movementInput = new Spring();
        private final Spring verticalInput = new Spring();
        private final Spring turnInput = new Spring();
        private long lastUpdateNanos;
        private float lastYaw;
        private long poseStartNanos, poseIntervalNanos, lastMotion;
        private boolean poseReady;
        private float fromPitch, fromYaw, fromFlap, fromGlide, fromFold;
        private float toPitch, toYaw, toFlap, toGlide, toFold;

        private Simulation(float lastYaw, long lastUpdateNanos) {
            this.lastYaw = lastYaw;
            this.lastUpdateNanos = lastUpdateNanos;
        }

        private void capturePoseBeforeUpdate() {
            fromPitch = poseReady ? toPitch : segmentPitch.value;
            fromYaw = poseReady ? toYaw : segmentYaw.value;
            fromFlap = poseReady ? toFlap : flap;
            fromGlide = poseReady ? toGlide : glide;
            fromFold = poseReady ? toFold : fold;
        }

        private void capturePoseAfterUpdate(Pose pose, long now, long intervalNanos) {
            toPitch = pose.segmentPitch();
            toYaw = pose.segmentYaw();
            toFlap = pose.flap();
            toGlide = pose.glide();
            toFold = pose.fold();
            poseStartNanos = now;
            poseIntervalNanos = intervalNanos;
            poseReady = true;
        }

        private Pose interpolatedPose(long now) {
            float alpha = poseIntervalNanos <= 0L ? 1.0F
                    : Mth.clamp((float) ((now - poseStartNanos) / (double) poseIntervalNanos), 0.0F, 1.0F);
            return new Pose(
                    Mth.lerp(alpha, fromPitch, toPitch),
                    Mth.lerp(alpha, fromYaw, toYaw),
                    Mth.lerp(alpha, fromFlap, toFlap),
                    Mth.lerp(alpha, fromGlide, toGlide),
                    Mth.lerp(alpha, fromFold, toFold));
        }
    }

    private static final class CompanionSimulation {
        private final Spring x = new Spring(0.72F);
        private final Spring y = new Spring(-0.40F);
        private final Spring z = new Spring(0.08F);
        private long lastUpdateNanos;

        private CompanionSimulation(long lastUpdateNanos) {
            this.lastUpdateNanos = lastUpdateNanos;
        }
    }

    private static final class Spring {
        private float value;
        private float velocity;

        private Spring() {
        }

        private Spring(float value) {
            this.value = value;
        }

        void update(float target, float dt, float stiffness, float damping) {
            velocity += (target - value) * stiffness * dt;
            velocity *= (float) Math.exp(-damping * dt);
            value += velocity * dt;
        }

        void reset() {
            value = 0.0F;
            velocity = 0.0F;
        }
    }
}
