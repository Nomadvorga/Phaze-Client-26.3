package vorga.phazeclient.implement.features.modules.integration;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;

import java.util.Objects;

/** Checks the helpers' collision queries without creating a client world or issuing GPU commands. */
public final class HelperProjectionChecks {
    private static int checks;

    public static void main(String[] args) {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        groundQueries();
        snowballFlight();
        System.out.println("Helper projection checks passed: " + checks);
    }

    private static void groundQueries() {
        TestWorld ground = new TestWorld(63);
        AABB feet = new AABB(0.8, 64, 0.8, 1.4, 65.8, 1.4);
        check(!HolyWorldHelperRenderer.isAtLeastTwoBlocksAboveGround(ground, feet, 0), "touching solid ground");
        check(ground.reads == 1, "a single near surface rules out the above-ground shape");
        check(!HolyWorldHelperRenderer.isAtLeastTwoBlocksAboveGround(ground, feet, 0) && ground.reads == 1,
                "unchanged footprint is cached within the tick");
        ground.floor = 61;
        check(HolyWorldHelperRenderer.isAtLeastTwoBlocksAboveGround(ground, feet, 1), "exactly two blocks of air");
        ground.extra = new BlockPos(2, 62, 1);
        check(!HolyWorldHelperRenderer.isAtLeastTwoBlocksAboveGround(ground, feet.move(1, 0, 0), 1),
                "moving to another column invalidates a cached clear footprint");
        check(HolyWorldHelperRenderer.isAtLeastTwoBlocksAboveGround(new TestWorld(-65), feet.move(1, 0, 0), 1),
                "a different world at the same tick and coordinates cannot reuse the old surface");
    }

    private static void snowballFlight() {
        for (int floor : new int[]{63, -64, -65}) {
            TestWorld world = new TestWorld(floor);
            for (double origin : new double[]{0.375, -29_999_890.5, 29_999_890.25}) {
                Vec3 eye = new Vec3(origin, 65.62, -origin);
                for (int pitch = -5; pitch <= 5; pitch++) {
                    Vec3 look = new Vec3(0.5, pitch * 0.3, -0.875).normalize();
                    world.segments = 0;
                    Vec3 expected = previousFlight(world, eye, look);
                    int steps = world.segments;
                    world.segments = 0;
                    Vec3 actual = FTHelperRenderer.resolveSnezhokHit(world, CollisionContext.empty(), eye, look);
                    check(Objects.equals(expected, actual), "unchanged hit point or miss");
                    check(world.segments == steps, "unchanged distance, bottom and first-collision cutoffs");
                }
            }
        }
    }

    private static Vec3 previousFlight(BlockGetter world, Vec3 eye, Vec3 look) {
        Vec3 motion = look.scale(1.5), pos = eye;
        for (int i = 0; i < 200; i++) {
            Vec3 next = pos.add(motion);
            HitResult hit = world.clip(new ClipContext(pos, next, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (hit.getType() != HitResult.Type.MISS) return hit.getLocation();
            motion = motion.scale(0.99).add(0.0, -0.03, 0.0);
            pos = next;
            if (next.y < -64 || next.distanceTo(eye) > 100) break;
        }
        return null;
    }

    private static final class TestWorld implements BlockGetter {
        int floor, reads, segments;
        BlockPos extra;

        TestWorld(int floor) { this.floor = floor; }

        @Override public BlockHitResult clip(ClipContext context) {
            segments++;
            return BlockGetter.super.clip(context);
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            reads++;
            return (pos.getY() == floor || pos.equals(extra) ? Blocks.STONE : Blocks.AIR).defaultBlockState();
        }

        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public FluidState getFluidState(BlockPos pos) { return Fluids.EMPTY.defaultFluidState(); }
        @Override public int getMinY() { return -64; }
        @Override public int getHeight() { return 384; }
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }
}
