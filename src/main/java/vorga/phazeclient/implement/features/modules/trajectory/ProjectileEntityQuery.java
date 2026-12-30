package vorga.phazeclient.implement.features.modules.trajectory;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

final class ProjectileEntityQuery<T> {
    private static final double QUERY_PADDING = 8.0;

    interface Source<T> {
        List<T> collect(AABB bounds);
        AABB bounds(T entity);
        boolean canHit(T entity);
    }

    record Contact<T>(T entity, Vec3 position) {}

    private final Source<T> source;
    private AABB queryBounds;
    private List<T> candidates = List.of();

    ProjectileEntityQuery(Source<T> source) {
        this.source = source;
    }

    Contact<T> collision(Vec3 start, Vec3 end, AABB search) {
        if (queryBounds == null || !contains(queryBounds, search)) {
            queryBounds = search.inflate(QUERY_PADDING);
            candidates = source.collect(queryBounds);
        }
        T nearest = null;
        Vec3 position = null;
        double distance = Double.MAX_VALUE;
        for (int i = 0, size = candidates.size(); i < size; i++) {
            T entity = candidates.get(i);
            AABB bounds = source.bounds(entity);
            if (!bounds.intersects(search) || !source.canHit(entity)) continue;
            var hit = bounds.inflate(ProjectilePhysics.HIT_MARGIN).clip(start, end);
            if (hit.isEmpty()) continue;
            Vec3 point = hit.get();
            double nextDistance = start.distanceToSqr(point);
            if (nextDistance < distance) {
                nearest = entity;
                position = point;
                distance = nextDistance;
            }
        }
        return nearest == null ? null : new Contact<>(nearest, position);
    }

    private static boolean contains(AABB outer, AABB inner) {
        return outer.minX <= inner.minX && outer.minY <= inner.minY && outer.minZ <= inner.minZ
                && outer.maxX >= inner.maxX && outer.maxY >= inner.maxY && outer.maxZ >= inner.maxZ;
    }
}
