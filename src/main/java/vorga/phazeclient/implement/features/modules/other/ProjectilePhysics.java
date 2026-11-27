package vorga.phazeclient.implement.features.modules.other;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Deterministic Minecraft 1.21.4 flight, independent of rendering and world mutation. */
final class ProjectilePhysics {
    static final float HIT_MARGIN = 0.3F;

    enum Profile {
        THROWN(false, 0.03, 0.8F, 0.25F),
        EXPERIENCE_BOTTLE(false, 0.07, 0.8F, 0.25F),
        POTION(false, 0.05, 0.8F, 0.25F),
        ARROW(true, 0.05, 0.6F, 0.5F),
        TRIDENT(true, 0.05, 0.99F, 0.5F);

        final boolean persistent;
        final double gravity;
        final float waterDrag;
        final float size;

        Profile(boolean persistent, double gravity, float waterDrag, float size) {
            this.persistent = persistent;
            this.gravity = gravity;
            this.waterDrag = waterDrag;
            this.size = size;
        }

        static Profile forHeld(Predictions.HeldType type) {
            return switch (type) {
                case EXPERIENCE_BOTTLE -> EXPERIENCE_BOTTLE;
                case SPLASH_POTION -> POTION;
                case BOW, CROSSBOW -> ARROW;
                case TRIDENT -> TRIDENT;
                default -> THROWN;
            };
        }
    }

    interface Environment {
        BlockHitResult blockCollision(Vec3 start, Vec3 end);

        HitResult entityCollision(Vec3 start, Vec3 clippedEnd, AABB searchBox);

        /** Entity.baseTick updates fluid flags and pushes velocity AFTER flight integration. */
        FluidMotion fluids(AABB bounds, Vec3 motion);
    }

    record FluidMotion(boolean touchingWater, Vec3 motion) {
    }

    private ProjectilePhysics() {
    }

    static double bowSpeed(float pull) {
        return pull < 0.1F ? 0.0 : (double) (pull * 3.0F);
    }

    static Vec3 launchPosition(Vec3 eye) {
        return eye.add(0.0, -(double) 0.1F, 0.0);
    }

    /** CrossbowItem.shoot rotates around the shooter's local up vector, including at vertical aim. */
    static Vec3 crossbowMotion(Vec3 look, Vec3 up, float angle, double speed) {
        Quaternionf rotation = new Quaternionf().setAngleAxis(
                (double) (angle * ((float) Math.PI / 180.0F)), up.x, up.y, up.z);
        Vector3f direction = look.toVector3f().rotate(rotation);
        return new Vec3(direction.x, direction.y, direction.z).normalize().scale(speed);
    }

    static float crossbowAngle(int index, int count, float spread) {
        float step = count == 1 ? 0.0F : 2.0F * spread / (float) (count - 1);
        float offset = (float) ((count - 1) % 2) * step / 2.0F;
        float sign = index % 2 == 0 ? 1.0F : -1.0F;
        return offset + sign * (float) ((index + 1) / 2) * step;
    }

    static AABB bounds(Vec3 position, float width, float height) {
        double radius = (double) width / 2.0;
        return new AABB(position.x - radius, position.y, position.z - radius,
                position.x + radius, position.y + (double) height, position.z + radius);
    }

    /** Both vanilla projectile helpers clip entity queries to the first block/world-border hit. */
    static HitResult collision(Environment environment, Vec3 start, Vec3 end, AABB bounds) {
        BlockHitResult block = environment.blockCollision(start, end);
        Vec3 clippedEnd = block.getType() == HitResult.Type.MISS ? end : block.getLocation();
        HitResult entity = environment.entityCollision(start, clippedEnd,
                bounds.expandTowards(end.subtract(start)).inflate(1.0));
        return entity != null ? entity : block;
    }

    static HitResult simulate(Vec3 start, Vec3 velocity, Profile profile, double gravity,
                              float width, float height, boolean touchingWater,
                              Environment environment, List<Vec3> path, int maxTicks, double bottomY) {
        Vec3 pos = start;
        Vec3 motion = velocity;
        path.clear();
        path.add(pos);
        for (int tick = 0; tick < maxTicks; tick++) {
            Vec3 movement = motion;
            float drag = touchingWater ? profile.waterDrag : 0.99F;
            if (!profile.persistent) {
                // ThrownEntity: gravity, then drag, THEN collision and movement.
                motion = motion.add(0.0, -gravity, 0.0).scale(drag);
                movement = motion;
            } else {
                // PersistentProjectileEntity captures movement at tick start.
                motion = motion.scale(drag);
            }

            Vec3 next = pos.add(movement);
            HitResult hit = collision(environment, pos, next, bounds(pos, width, height));
            if (hit.getType() != HitResult.Type.MISS) {
                path.add(hit.getLocation());
                return hit;
            }
            pos = next;
            path.add(pos);
            if (profile.persistent) {
                motion = motion.add(0.0, -gravity, 0.0);
            }
            FluidMotion fluid = environment.fluids(bounds(pos, width, height), motion);
            touchingWater = fluid.touchingWater();
            motion = fluid.motion();
            if (pos.y < bottomY) break;
        }
        return BlockHitResult.miss(pos, Direction.UP, BlockPos.containing(pos));
    }
}
