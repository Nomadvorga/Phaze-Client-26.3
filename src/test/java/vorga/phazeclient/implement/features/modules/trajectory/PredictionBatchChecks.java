package vorga.phazeclient.implement.features.modules.trajectory;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.HitResult;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class PredictionBatchChecks {
    private static final Object WORLD = new Object(), OWNER = new Object();
    private static final float[][] OLD_COS = new float[65][], OLD_SIN = new float[65][];
    private static final float[][] OLD_LAT_COS = new float[13][], OLD_LAT_SIN = new float[13][];
    private static int checks;

    public static void main(String[] args) throws Exception {
        lineParity();
        trailFade();
        sphereMeshes();
        faceRings();
        billboards();
        visibilityAndDetail();
        preparedGeometryCaching();
        bufferReuse();
        rendererCleanup();
        System.out.println("Prediction batch checks passed: " + checks);
    }

    private static void lineParity() {
        Random random = new Random(90214);
        try (PredictionRenderBatch batch = new PredictionRenderBatch(); ByteBufferBuilder allocator = new ByteBufferBuilder(4096)) {
            for (int frame = 0; frame < 200; frame++) {
                PoseStack matrices = new PoseStack();
                matrices.mulPose(new Matrix4f().rotateXYZ(random.nextFloat(), random.nextFloat(), random.nextFloat()));
                if ((frame & 1) == 0) matrices.scale(0.75F, 1.3F, 2.0F);
                float width = new float[]{1, 1.5F, 2, 4, 8}[frame % 5];
                batch.begin(matrices, new Quaternionf(), projection(), 800, width, true);
                BufferBuilder reference = new BufferBuilder(allocator, PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH);
                for (int line = 0; line < 20; line++) {
                    double x = random.nextDouble() * 300 - 150, y = random.nextDouble() * 300 - 150, z = random.nextDouble() * 300 - 150;
                    double ex = x + random.nextDouble() * 3, ey = y - random.nextDouble() * 3, ez = z + random.nextDouble() * 3;
                    int a = random.nextInt(), b = random.nextInt();
                    emitReferenceLine(matrices, reference, x, y, z, ex, ey, ez, a, b, width);
                    batch.line(x, y, z, ex, ey, ez, a, b);
                }
                try (MeshData old = reference.buildOrThrow(); MeshData current = batch.endLines()) {
                    compare(old, current, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH.getVertexSize(), 0, true);
                    ByteBuffer data = current.vertexBuffer();
                    int stride = DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH.getVertexSize();
                    for (int vertex = 0; vertex < current.drawState().vertexCount(); vertex++)
                        check(data.getFloat(vertex * stride + stride - Float.BYTES) == width,
                                "every duplicated line vertex carries the selected GPU width");
                }
                allocator.clear();
                batch.begin(matrices, new Quaternionf(), projection(), 800, 2, true);
                batch.line(1, 2, 3, 1, 2, 3, -1, -1);
                batch.line(Double.NaN, 0, 0, 1, 2, 3, -1, -1);
                check(batch.endLines() == null, "zero-length/non-finite segments never reach the line shader");
            }
        }
    }

    private static void trailFade() {
        for (Vec3 camera : new Vec3[]{new Vec3(5, 65, -9), new Vec3(29_999_000.25, 110, -29_999_000.125)}) {
            List<Vec3> points = new ArrayList<>();
            points.add(camera.add(0.125, -0.4, -2));
            points.add(points.getFirst());
            points.add(camera.add(0.2, -0.45, -2.2));
            points.add(camera.add(0.7, -0.9, -5.7));
            points.add(camera.add(1.3, -1.7, -10.8));
            for (float fade : new float[]{0, 0.5F, 2, 8, 20}) {
                for (int color : new int[]{0xFF3162D9, 0x8015A4F3, 0x00010203}) {
                    PoseStack matrices = new PoseStack();
                    matrices.mulPose(new Matrix4f().rotateXYZ(0.1F, -0.5F, 0.03F));
                    try (PredictionRenderBatch batch = new PredictionRenderBatch(); ByteBufferBuilder allocator = new ByteBufferBuilder(4096)) {
                        batch.begin(matrices, new Quaternionf(), projection(), 800, 2, true);
                        batch.trail(points, camera, color, fade);
                        BufferBuilder old = new BufferBuilder(allocator, PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH);
                        emitOldTrail(matrices, old, points, camera, color, fade);
                        try (MeshData reference = old.buildOrThrow(); MeshData current = batch.endLines()) {
                            compare(reference, current, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH.getVertexSize(), 0.000002F, true);
                        }
                    }
                }
            }
        }
    }

    static void emitOldTrail(PoseStack matrices, BufferBuilder buffer, List<Vec3> points, Vec3 camera, int color, float fade) {
        Vec3 origin = points.getFirst();
        matrices.pushPose();
        matrices.translate(origin.x - camera.x, origin.y - camera.y, origin.z - camera.z);
        float maxAlpha = (color >>> 24) / 255.0F;
        double accumulated = 0;
        for (int i = 0; i < points.size() - 1; i++) {
            Vec3 a = points.get(i), b = points.get(i + 1);
            double sx = a.x - origin.x, sy = a.y - origin.y, sz = a.z - origin.z;
            double ex = b.x - origin.x, ey = b.y - origin.y, ez = b.z - origin.z;
            double dx = ex - sx, dy = ey - sy, dz = ez - sz;
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (!Double.isFinite(length) || length < 1E-7) continue;
            double end = accumulated + length;
            int aColor = fade <= 0 ? color : fadeColor(color, maxAlpha, accumulated, fade);
            int bColor = fade <= 0 ? color : fadeColor(color, maxAlpha, end, fade);
            if (accumulated < fade && end > fade) {
                double t = (fade - accumulated) / length;
                double mx = sx + dx * t, my = sy + dy * t, mz = sz + dz * t;
                emitReferenceLine(matrices, buffer, sx, sy, sz, mx, my, mz, aColor, color, 2);
                emitReferenceLine(matrices, buffer, mx, my, mz, ex, ey, ez, color, color, 2);
            } else emitReferenceLine(matrices, buffer, sx, sy, sz, ex, ey, ez, aColor, bColor, 2);
            accumulated = end;
        }
        matrices.popPose();
    }

    private static int fadeColor(int color, float alpha, double distance, float fade) {
        return ((int) ((float) Math.min(1, Math.max(0, distance / fade)) * alpha * 255) << 24) | (color & 0xFFFFFF);
    }

    private static void emitReferenceLine(PoseStack matrices, BufferBuilder buffer,
                                          double sx, double sy, double sz, double ex, double ey, double ez,
                                          int startColor, int endColor, float width) {
        double dx = ex - sx, dy = ey - sy, dz = ez - sz;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!Double.isFinite(length) || length < 1E-7) return;
        float nx = (float) (dx / length), ny = (float) (dy / length), nz = (float) (dz / length);
        Matrix4f matrix = matrices.last().pose();
        buffer.addVertex(matrix, (float) sx, (float) sy, (float) sz)
                .setColor(((startColor >>> 16) & 255) / 255F, ((startColor >>> 8) & 255) / 255F,
                        (startColor & 255) / 255F, (startColor >>> 24) / 255F)
                .setNormal(matrices.last(), nx, ny, nz).setLineWidth(width);
        buffer.addVertex(matrix, (float) ex, (float) ey, (float) ez)
                .setColor(((endColor >>> 16) & 255) / 255F, ((endColor >>> 8) & 255) / 255F,
                        (endColor & 255) / 255F, (endColor >>> 24) / 255F)
                .setNormal(matrices.last(), nx, ny, nz).setLineWidth(width);
    }

    private static void sphereMeshes() throws Exception {
        int[] stacks = {6, 8, 10, 12}, segments = {10, 12, 16, 18};
        try (PredictionRenderBatch batch = new PredictionRenderBatch(); ByteBufferBuilder allocator = new ByteBufferBuilder(65_536)) {
            for (float depth : new float[]{100, 50, 20, 3}) {
                PoseStack matrices = new PoseStack();
                batch.begin(matrices, new Quaternionf(), projection(), 800, 2, true);
                int level = PredictionRenderBatch.sphereLevel(batch.projectedRadius(0, 0, -depth, 0.35F));
                batch.sphere(0, 0, -depth, 0.35F, 0x803377DD);
                BufferBuilder old = new BufferBuilder(allocator, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);
                emitOldSphere(matrices.last().pose(), old, 0, 0, -depth, 0.35F, 0x803377DD, stacks[level], segments[level]);
                try (MeshData reference = old.buildOrThrow(); MeshData current = batch.endMarkers()) {
                    compare(reference, current, 16, 0.000008F, false);
                    check(current.drawState().vertexCount() == stacks[level] * segments[level] * 4,
                            "sphere level keeps a complete outward-wound UV mesh");
                    ByteBuffer data = current.vertexBuffer();
                    for (int quad = 0; quad < stacks[level] * segments[level]; quad++) {
                        Vector3f a = position(data, quad * 4, 16), b = position(data, quad * 4 + 1, 16), c = position(data, quad * 4 + 2, 16);
                        Vector3f normal = new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a));
                        check(normal.dot(new Vector3f(a).add(b).add(c).mul(1F / 3).add(0, 0, depth)) >= -0.0000001F,
                                "back-face culling keeps the outside, not a two-tone rear hemisphere");
                    }
                }
                allocator.clear();
                Object mesh = ((Object[]) field(PredictionRenderBatch.class, "SPHERES").get(null))[level];
                batch.begin(matrices, new Quaternionf(), projection(), 800, 2, true);
                batch.sphere(0, 0, -depth, 0.35F, -1);
                batch.discard();
                check(((Object[]) field(PredictionRenderBatch.class, "SPHERES").get(null))[level] == mesh,
                        "unchanged sphere detail reuses the immutable mesh");
            }
        }
    }

    static void emitOldSphere(Matrix4f matrix, BufferBuilder buffer, float x, float y, float z, float radius,
                              int color, int stacks, int segments) {
        float red = ((color >>> 16) & 255) / 255F, green = ((color >>> 8) & 255) / 255F;
        float blue = (color & 255) / 255F, alpha = (color >>> 24) / 255F;
        float[] cos = OLD_COS[segments], sin = OLD_SIN[segments];
        if (cos == null) {
            OLD_COS[segments] = cos = new float[segments + 1];
            OLD_SIN[segments] = sin = new float[segments + 1];
            for (int j = 0; j <= segments; j++) {
                double angle = Math.PI * 2 * j / segments;
                cos[j] = (float) Math.cos(angle);
                sin[j] = (float) Math.sin(angle);
            }
        }
        float[] latCos = OLD_LAT_COS[stacks], latSin = OLD_LAT_SIN[stacks];
        if (latCos == null) {
            OLD_LAT_COS[stacks] = latCos = new float[stacks + 1];
            OLD_LAT_SIN[stacks] = latSin = new float[stacks + 1];
            for (int i = 0; i <= stacks; i++) {
                double angle = Math.PI * i / stacks - Math.PI / 2;
                latCos[i] = (float) Math.cos(angle);
                latSin[i] = (float) Math.sin(angle);
            }
        }
        for (int i = 0; i < stacks; i++) {
            float y1 = latSin[i] * radius, y2 = latSin[i + 1] * radius;
            float r1 = latCos[i] * radius, r2 = latCos[i + 1] * radius;
            for (int j = 0; j < segments; j++) {
                buffer.addVertex(matrix, x + r1 * cos[j], y + y1, z + r1 * sin[j]).setColor(red, green, blue, alpha);
                buffer.addVertex(matrix, x + r2 * cos[j], y + y2, z + r2 * sin[j]).setColor(red, green, blue, alpha);
                buffer.addVertex(matrix, x + r2 * cos[j + 1], y + y2, z + r2 * sin[j + 1]).setColor(red, green, blue, alpha);
                buffer.addVertex(matrix, x + r1 * cos[j + 1], y + y1, z + r1 * sin[j + 1]).setColor(red, green, blue, alpha);
            }
        }
    }

    private static void faceRings() {
        try (PredictionRenderBatch batch = new PredictionRenderBatch(); ByteBufferBuilder allocator = new ByteBufferBuilder(4096)) {
            for (Direction face : Direction.values()) {
                for (float depth : new float[]{100, 25, 8, 1}) {
                    PoseStack matrices = new PoseStack();
                    batch.begin(matrices, new Quaternionf(), projection(), 800, 2, false);
                    float radius = 0.35F, inner = radius - 0.01F, outer = radius + 0.01F;
                    int segments = PredictionRenderBatch.ringSegments(batch.projectedRadius(0, 0, -depth, outer));
                    float nx = face.getStepX(), ny = face.getStepY(), nz = face.getStepZ();
                    batch.ring(0, 0, -depth, nx, ny, nz, radius, 0.02F, -1);
                    Vector3f normal = new Vector3f(nx, ny, nz);
                    Vector3f helper = Math.abs(nx) <= Math.abs(ny) && Math.abs(nx) <= Math.abs(nz) ? new Vector3f(1, 0, 0)
                            : Math.abs(ny) <= Math.abs(nz) ? new Vector3f(0, 1, 0) : new Vector3f(0, 0, 1);
                    Vector3f u = helper.cross(normal, new Vector3f()).normalize(), v = normal.cross(u, new Vector3f());
                    BufferBuilder old = new BufferBuilder(allocator, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);
                    for (int i = 0; i < segments; i++) {
                        Vector3f a = new Vector3f(u).mul((float) Math.cos(2 * Math.PI * i / segments))
                                .fma((float) Math.sin(2 * Math.PI * i / segments), v);
                        Vector3f b = new Vector3f(u).mul((float) Math.cos(2 * Math.PI * (i + 1) / segments))
                                .fma((float) Math.sin(2 * Math.PI * (i + 1) / segments), v);
                        for (Vector3f p : new Vector3f[]{new Vector3f(a).mul(inner), new Vector3f(b).mul(inner),
                                new Vector3f(b).mul(outer), new Vector3f(a).mul(outer)}) old.addVertex(p.x, p.y, p.z - depth).setColor(-1);
                    }
                    try (MeshData reference = old.buildOrThrow(); MeshData current = batch.endMarkers()) {
                        compare(reference, current, 16, 0.000001F, false);
                    }
                    allocator.clear();
                }
            }
        }
    }

    private static void billboards() {
        try (PredictionRenderBatch batch = new PredictionRenderBatch(); ByteBufferBuilder allocator = new ByteBufferBuilder(4096)) {
            for (int i = 0; i < 30; i++) {
                Quaternionf rotation = new Quaternionf().rotateXYZ(i * 0.03F, i * 0.15F, i * 0.01F);
                PoseStack matrices = new PoseStack();
                matrices.mulPose(new Matrix4f().rotate(rotation.conjugate(new Quaternionf())));
                batch.begin(matrices, rotation, new Matrix4f(projection()).mul(matrices.last().pose()), 800, 2, true);
                batch.glow(3, 2, -10, 1.3F, 0x701345DE);
                Vector3f right = rotation.transform(new Vector3f(1.3F, 0, 0)), up = rotation.transform(new Vector3f(0, 1.3F, 0));
                BufferBuilder old = new BufferBuilder(allocator, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                for (int vertex = 0; vertex < 4; vertex++) {
                    float r = vertex == 0 || vertex == 3 ? -1 : 1, u = vertex < 2 ? -1 : 1;
                    old.addVertex(matrices.last().pose(), 3 + r * right.x + u * up.x,
                            2 + r * right.y + u * up.y, -10 + r * right.z + u * up.z)
                            .setUv(r < 0 ? 0 : 1, u < 0 ? 1 : 0).setColor(0x701345DE);
                }
                try (MeshData reference = old.buildOrThrow(); MeshData current = batch.endGlows()) {
                    compare(reference, current, DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize(), 0.000003F, false);
                }
                allocator.clear();
            }
        }
    }

    private static void visibilityAndDetail() {
        int[] stacks = {6, 8, 10, 12}, segments = {10, 12, 16, 18};
        for (float pixels : new float[]{0.5F, 4, 8, 18, 20, 100}) {
            int level = PredictionRenderBatch.sphereLevel(pixels);
            if (level < 3) check(pixels * (2 - Math.cos(Math.PI / (2 * stacks[level])) - Math.cos(Math.PI / segments[level])) < 0.65,
                    "sphere silhouette simplification is bounded to a subpixel at reduced detail");
            int ring = PredictionRenderBatch.ringSegments(pixels);
            if (ring < 64) check(pixels * (1 - Math.cos(Math.PI / ring)) < 0.32,
                    "reduced ring detail changes the silhouette by less than one third of a pixel");
        }
        check(PredictionRenderBatch.sphereLevel(19) == 3 && PredictionRenderBatch.ringSegments(65) == 64,
                "large nearby markers retain the original 12x18 sphere and 64-segment ring");
        try (PredictionRenderBatch batch = new PredictionRenderBatch()) {
            for (float fov : new float[]{30, 70, 110}) {
                for (float aspect : new float[]{1, 16F / 9, 21F / 9}) {
                    Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, 0.05F, 1024);
                    float focal = projection.m11() * 540;
                    PoseStack matrices = new PoseStack();
                    batch.begin(matrices, new Quaternionf(), projection, focal, 2, true);
                    check(batch.visible(0, 0, -5, 0.35F), "visible markers survive culling");
                    check(!batch.visible(0, 0, 5, 0.35F) && !batch.visible(0, 0, -2000, 0.35F),
                            "markers wholly behind the camera/far plane emit no geometry");
                    for (float depth : new float[]{0.5F, 3, 20, 100}) {
                        for (float ndcX : new float[]{0, 0.95F, 1.02F, -1.02F}) {
                            float x = ndcX * depth / projection.m00(), radius = 0.35F;
                            Vector3f center = projection.transformProject(new Vector3f(x, 0, -depth));
                            float bound = batch.projectedRadius(x, 0, -depth, radius);
                            for (int angle = 0; angle < 160; angle++) {
                                float a = angle * (float) Math.PI / 80;
                                Vector3f point = projection.transformProject(new Vector3f(x + radius * (float) Math.cos(a), 0,
                                        -depth + radius * (float) Math.sin(a)));
                                check(Math.abs(point.x - center.x) * aspect * 540 <= bound + 0.1F,
                                        "wide-FOV screen edges cannot underestimate marker detail");
                                if (Math.abs(point.x) <= 1 && Math.abs(point.y) <= 1 && Math.abs(point.z) <= 1)
                                    check(batch.visible(x, 0, -depth, radius), "culling cannot discard a partially visible sphere");
                            }
                        }
                    }
                }
            }
        }
    }

    private static void preparedGeometryCaching() throws Exception {
        HeldPredictionView view = new HeldPredictionView();
        Predictions.TrajectoryResult first = trajectory(0, 80);
        update(view, 1, 0, first);
        view.prepare(0.1F);
        Vec3 origin = new Vec3(0.01, 1.6, -0.052);
        view.setLineOrigin(origin);
        Field version = field(HeldPredictionView.class, "physicalVersion");
        long initialVersion = version.getLong(view);
        for (int frame = 0; frame < 100; frame++) {
            view.prepare(frame / 100F);
            view.setLineOrigin(new Vec3(origin.x, origin.y, origin.z));
            check(version.getLong(view) == initialVersion, "immediate/cached results are not re-copied for irrelevant tick alpha");
            vector(view.impact(), first.impact(), 0, "cache never shifts the exact landing point");
        }
        Vec3 camera = new Vec3(0, 1.6, 0);
        Matrix4f forward = projection(), inverse = new Matrix4f(forward).invert();
        for (int frame = 0; frame < 40; frame++) {
            if (frame % 4 == 0) { forward.rotateY(0.01F); inverse.set(forward).invert(); }
            if (frame % 4 == 1) camera = camera.add(0.002, 0, 0);
            if (frame % 4 == 2) origin = origin.add(0.0001, -0.0001, 0);
            view.prepare(0.5F);
            view.setLineOrigin(origin, forward, inverse, camera);
            HeldPredictionView fresh = new HeldPredictionView();
            update(fresh, 1, 0, first);
            fresh.prepare(0.5F);
            fresh.setLineOrigin(origin, forward, inverse, camera);
            check(view.size() == fresh.size(), "origin caches restore the full point count after prepare");
            for (int i = 0; i < view.size(); i++) vector(point(view, i), point(fresh, i), 0,
                    "projection/camera/origin changes invalidate geometry, including in-place matrix edits");
        }
        Predictions.TrajectoryResult next = trajectory(0.3, 80);
        update(view, 2, 0, next);
        view.prepare(0.25F);
        view.setWorldLaunchOrigin(first.path().getFirst().lerp(next.path().getFirst(), 0.25));
        long quarterVersion = version.getLong(view);
        for (int i = 2; i < view.size(); i++) vector(point(view, i), first.path().get(i).lerp(next.path().get(i), 0.25), 1E-12,
                "same-size interpolation fast path preserves every physical tail coordinate");
        view.prepare(0.25F);
        view.setWorldLaunchOrigin(first.path().getFirst().lerp(next.path().getFirst(), 0.25));
        check(version.getLong(view) == quarterVersion, "unchanged interpolated alpha reuses prepared geometry");
        view.prepare(0.75F);
        check(version.getLong(view) > quarterVersion, "changed interpolation alpha cannot return stale geometry");
        update(view, 2, 20, next);
        view.useImmediateResult();
        view.prepare(0);
        vector(view.impact(), next.impact(), 0, "aim changes bypass interpolation immediately");
        view.reset();
        update(view, 10, 0, first);
        view.prepare(0);
        view.setLineOrigin(origin);
        vector(view.impact(), first.impact(), 0, "context reset/reappearance invalidates every cache");
    }

    private static void bufferReuse() throws Exception {
        try (PredictionRenderBatch batch = new PredictionRenderBatch()) {
            PoseStack matrices = new PoseStack();
            Field pointer = field(ByteBufferBuilder.class, "pointer");
            String[] names = {"lineAllocator", "markerAllocator", "glowAllocator"};
            long[] pointers = new long[3];
            for (int frame = 0; frame < 80; frame++) {
                batch.begin(matrices, new Quaternionf(), projection(), 800, 2, true);
                for (int line = 0; line < 1000; line++) batch.line(line * 0.001, 0, -3, line * 0.001, 1, -4, -1, -1);
                for (int marker = 0; marker < 8; marker++) batch.sphere(marker * 0.1F, 0, -3, 0.35F, -1);
                for (int glow = 0; glow < 300; glow++) batch.glow(glow * 0.001F, 0, -3, 0.7F, -1);
                try (MeshData lines = batch.endLines(); MeshData markers = batch.endMarkers(); MeshData glows = batch.endGlows()) {
                    check(lines.drawState().vertexCount() == 4000, "all lines occupy one buffer without cross-path bridges");
                    check(markers.drawState().vertexCount() == 8 * 12 * 18 * 4, "all marker bodies share one independent quad buffer");
                    check(glows.drawState().vertexCount() == 1200, "all original bloom billboards share one additive buffer");
                }
                for (int i = 0; i < names.length; i++) {
                    long address = pointer.getLong(field(PredictionRenderBatch.class, names[i]).get(batch));
                    if (frame == 0) pointers[i] = address;
                    check(pointers[i] == address, "grown native buffers are reused, not allocated each frame");
                }
            }
            batch.begin(matrices, new Quaternionf(), projection(), 800, 2, false);
            batch.sphere(0, 0, -3, 1, 0x003377DD);
            batch.ring(0, 0, -3, 0, 1, 0, 1, 0.02F, 0x003377DD);
            batch.glow(0, 0, -3, 1, 0x003377DD);
            check(batch.endLines() == null && batch.endMarkers() == null && batch.endGlows() == null,
                    "empty/zero-opacity frames contain no preceding-frame geometry");
            batch.line(0, 0, -3, 1, 0, -3, -1, -1);
            batch.discard();
            batch.begin(matrices, new Quaternionf(), projection(), 800, 2, false);
            check(batch.endLines() == null, "unfinished frames are discarded without a draw or ghost line");
        }
    }

    private static void rendererCleanup() throws Exception {
        Field current = field(PredictionsRenderer.class, "batch");
        Field pointer = field(ByteBufferBuilder.class, "pointer");
        check(current.get(null) == null, "loading the renderer alone reserves no native buffers");
        for (int cycle = 0; cycle < 2; cycle++) {
            PredictionRenderBatch batch = new PredictionRenderBatch();
            current.set(null, batch);
            try {
                batch.begin(new PoseStack(), new Quaternionf(), projection(), 800, 2, true);
                batch.line(0, 0, -3, 1, 0, -3, -1, -1);
                batch.sphere(0, 0, -3, 1, -1);
                batch.glow(0, 0, -3, 1, -1);
            } finally {
                PredictionsRenderer.clear();
            }
            PredictionsRenderer.clear();
            check(current.get(null) == null, "consecutive reloads leave the next frame free to allocate a new batch");
            for (String name : List.of("lineAllocator", "markerAllocator", "glowAllocator")) {
                check(pointer.getLong(field(PredictionRenderBatch.class, name).get(batch)) == 0,
                        "renderer frees the pending native allocation for " + name);
            }
        }
    }

    private static void compare(MeshData reference, MeshData current, int stride, float epsilon, boolean lines) {
        check(current != null && reference.drawState().vertexCount() == current.drawState().vertexCount(),
                "batch keeps the original primitive count at the selected detail");
        check(reference.drawState().format().equals(current.drawState().format())
                        && reference.drawState().primitiveTopology() == current.drawState().primitiveTopology(),
                "batch retains the selected GPU vertex format and primitive topology");
        ByteBuffer a = reference.vertexBuffer(), b = current.vertexBuffer();
        for (int vertex = 0; vertex < reference.drawState().vertexCount(); vertex++) {
            int offset = vertex * stride;
            for (int coordinate = 0; coordinate < 12; coordinate += 4)
                check(Math.abs(a.getFloat(offset + coordinate) - b.getFloat(offset + coordinate)) <= epsilon,
                        "batch preserves transformed vertex positions");
            for (int attribute = 12; attribute < stride; attribute++) {
                if (lines && attribute == 19) continue;
                check(a.get(offset + attribute) == b.get(offset + attribute), "batch preserves colour, UV, packed line tangents and width");
            }
        }
    }

    private static Matrix4f projection() { return new Matrix4f().perspective((float) Math.toRadians(70), 16F / 9, 0.05F, 1024); }
    private static Field field(Class<?> owner, String name) throws Exception { Field field = owner.getDeclaredField(name); field.setAccessible(true); return field; }
    private static Vector3f position(ByteBuffer data, int vertex, int stride) { int offset = vertex * stride; return new Vector3f(data.getFloat(offset), data.getFloat(offset + 4), data.getFloat(offset + 8)); }
    private static Vec3 point(HeldPredictionView view, int i) { return new Vec3(view.x(i), view.y(i), view.z(i)); }
    private static void update(HeldPredictionView view, long tick, float yaw, Predictions.TrajectoryResult result) { view.update(WORLD, OWNER, Predictions.HeldType.SNOWBALL, 1, 0, tick, yaw, 0, result); }
    private static Predictions.TrajectoryResult trajectory(double x, int count) {
        List<Vec3> path = new ArrayList<>();
        for (int i = 0; i < count; i++) { double t = (double) i / (count - 1); path.add(new Vec3(x + t * 2, (1 - t) * 1.5, -t * 24)); }
        return new Predictions.TrajectoryResult(path, path.getLast(), HitResult.Type.BLOCK, Direction.UP, null);
    }
    private static void vector(Vec3 actual, Vec3 expected, double epsilon, String message) { check(actual.distanceTo(expected) <= epsilon, message); }
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
}
