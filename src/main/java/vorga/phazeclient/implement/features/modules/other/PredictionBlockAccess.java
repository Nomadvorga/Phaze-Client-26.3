package vorga.phazeclient.implement.features.modules.other;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Live block reads with a tiny per-simulation chunk cache, not a stale block/shape snapshot. */
final class PredictionBlockAccess {
    private static final int CHUNK_CACHE_SIZE = 16;
    private final BlockGetter view;
    private final Level world;
    private final CollisionContext shapeContext;
    private final LevelChunk[] chunks = new LevelChunk[CHUNK_CACHE_SIZE];
    private final long[] chunkKeys = new long[CHUNK_CACHE_SIZE];
    private Vec3 start, end;

    PredictionBlockAccess(BlockGetter view, CollisionContext shapeContext) {
        this.view = view;
        this.world = view instanceof Level realWorld ? realWorld : null;
        this.shapeContext = shapeContext;
    }

    BlockHitResult collision(Vec3 start, Vec3 end, WorldBorder border) {
        this.start = start;
        this.end = end;
        // Vanilla's voxel traversal, epsilon, tie ordering and raycast-shape normals are retained.
        // FluidHandling.NONE never needs the extra fluid lookup done by BlockView.raycast.
        BlockHitResult hit = BlockGetter.traverseBlocks(start, end, this,
                PredictionBlockAccess::raycastBlock, PredictionBlockAccess::miss);
        if (border != null && border.isWithinBounds(start) && !border.isWithinBounds(hit.getLocation())) {
            Vec3 position = border.clampVec3ToBound(hit.getLocation());
            Vec3 direction = hit.getLocation().subtract(start);
            return new BlockHitResult(position, Direction.getApproximateNearest(direction.x, direction.y, direction.z),
                    BlockPos.containing(position), false, true);
        }
        return hit;
    }

    private BlockHitResult raycastBlock(BlockPos pos) {
        BlockState state = blockState(pos);
        if (state.isAir()) return null;
        // Context-sensitive and neighbour-dependent shapes still see the REAL world and shooter.
        var shape = state.getCollisionShape(view, pos, shapeContext);
        return shape.isEmpty() ? null : view.clipWithInteractionOverride(start, end, pos, shape, state);
    }

    private BlockHitResult miss() {
        Vec3 direction = start.subtract(end);
        return BlockHitResult.miss(end, Direction.getApproximateNearest(direction.x, direction.y, direction.z),
                BlockPos.containing(end));
    }

    BlockState blockState(BlockPos pos) {
        return world == null || view.isOutsideBuildHeight(pos) ? view.getBlockState(pos) : chunk(pos).getBlockState(pos);
    }

    FluidState fluidState(BlockPos pos) {
        return world == null || view.isOutsideBuildHeight(pos) ? view.getFluidState(pos) : chunk(pos).getFluidState(pos);
    }

    private LevelChunk chunk(BlockPos pos) {
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        int index = (x * 31 + z) & (CHUNK_CACHE_SIZE - 1);
        long key = ChunkPos.asLong(x, z);
        LevelChunk chunk = chunks[index];
        if (chunk == null || chunkKeys[index] != key) {
            chunks[index] = chunk = world.getChunk(x, z);
            chunkKeys[index] = key;
        }
        return chunk;
    }
}
