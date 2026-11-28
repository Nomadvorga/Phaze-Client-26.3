package vorga.phazeclient.api.system.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import vorga.phazeclient.api.system.gfx.PhazeMeshData;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.mixins.GameRendererAccessor;

/**
 * World-space helper geometry: boxes, flat rings and discs, polylines. Coordinates are relative to the
 * matrix on top of the given stack; callers translate by the camera position first.
 *
 * <p>Everything is translucent, never culled and never writes depth. Each call is one draw of its own with
 * vanilla's plain color or line shader, submitted through the mod's draw commands, so it is only valid
 * where those are replayed: inside {@link WorldOverlayRenderer#draw}.</p>
 *
 * <p>Adapted from {@code winvi.moscow.soupbetter.util.Render3DUtil} (FunTime client). Phaze drops the
 * upstream's Theme-coupled colour accessors in favour of explicit ARGB ints so each module can drive its
 * own palette.</p>
 */
public final class Render3DUtil {
    private static final int MAX_CACHED_CIRCLE_SEGMENTS = 256;
    private static final CircleLut[] CIRCLE_LUT_CACHE = new CircleLut[MAX_CACHED_CIRCLE_SEGMENTS + 1];
    private static final Vector3f LINE_TANGENT = new Vector3f();
    /** Owned allocator: one mesh is built and submitted at a time, and a failed one never poisons a shared buffer. */
    private static final ByteBufferBuilder ALLOCATOR = new ByteBufferBuilder(4096);

    private Render3DUtil() {
    }

    private static BufferBuilder begin(PrimitiveTopology topology, VertexFormat format) {
        return new BufferBuilder(ALLOCATOR, topology, format);
    }

    private static void draw(BufferBuilder buffer, RenderPipeline pipeline, boolean lines) {
        MeshData mesh = buffer.build();
        if (mesh == null) return;
        // Helper lines are not fogged, whatever the level's fog is.
        PhazeMeshData.submit(mesh, pipeline, lines
                ? ((GameRendererAccessor) Minecraft.getInstance().gameRenderer).phaze$fogRenderer().getBuffer(FogRenderer.FogMode.NONE)
                : null);
    }

    /**
     * Draw an axis-aligned box: six filled faces at {@code fillAlphaScale} times the color's alpha, and its
     * twelve edges at full alpha, {@code lineWidth} pixels wide. Depth tested.
     */
    public static void drawBox(PoseStack matrices,
                               float x1, float y1, float z1,
                               float x2, float y2, float z2,
                               int color,
                               float fillAlphaScale,
                               float lineWidth) {
        Matrix4f matrix = matrices.last().pose();
        float a = ((color >>> 24) & 0xFF) / 255.0F;
        float r = ((color >>> 16) & 0xFF) / 255.0F;
        float g = ((color >>> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        float fillA = a * Math.max(0.0F, Math.min(1.0F, fillAlphaScale));

        BufferBuilder buffer = begin(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);
        boxFaces(matrix, buffer, x1, y1, z1, x2, y2, z2, r, g, b, fillA);
        draw(buffer, PhazePipelines.WORLD_QUADS, false);

        float width = Math.max(1.0F, lineWidth);
        buffer = begin(PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH);
        line(matrix, buffer, x1, y1, z1, x2, y1, z1, r, g, b, a, width);
        line(matrix, buffer, x2, y1, z1, x2, y1, z2, r, g, b, a, width);
        line(matrix, buffer, x2, y1, z2, x1, y1, z2, r, g, b, a, width);
        line(matrix, buffer, x1, y1, z2, x1, y1, z1, r, g, b, a, width);

        line(matrix, buffer, x1, y2, z1, x2, y2, z1, r, g, b, a, width);
        line(matrix, buffer, x2, y2, z1, x2, y2, z2, r, g, b, a, width);
        line(matrix, buffer, x2, y2, z2, x1, y2, z2, r, g, b, a, width);
        line(matrix, buffer, x1, y2, z2, x1, y2, z1, r, g, b, a, width);

        line(matrix, buffer, x1, y1, z1, x1, y2, z1, r, g, b, a, width);
        line(matrix, buffer, x2, y1, z1, x2, y2, z1, r, g, b, a, width);
        line(matrix, buffer, x2, y1, z2, x2, y2, z2, r, g, b, a, width);
        line(matrix, buffer, x1, y1, z2, x1, y2, z2, r, g, b, a, width);
        draw(buffer, PhazePipelines.WORLD_LINES, true);
    }

    /**
     * Write the six filled faces of an axis-aligned box into {@code consumer}, without any outline geometry,
     * for a caller that draws the edges through another pass. {@code fillAlphaScale} multiplies the supplied
     * color's alpha, as in {@link #drawBox}.
     */
    public static void vertexBoxFill(PoseStack matrices,
                                     VertexConsumer consumer,
                                     AABB box,
                                     int color,
                                     float fillAlphaScale) {
        float a = ((color >>> 24) & 0xFF) / 255.0F;
        float r = ((color >>> 16) & 0xFF) / 255.0F;
        float g = ((color >>> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        float fillA = a * Math.max(0.0F, Math.min(1.0F, fillAlphaScale));
        boxFaces(matrices.last().pose(), consumer,
                (float) box.minX, (float) box.minY, (float) box.minZ,
                (float) box.maxX, (float) box.maxY, (float) box.maxZ, r, g, b, fillA);
    }

    private static void boxFaces(Matrix4f matrix, VertexConsumer consumer,
                                 float x1, float y1, float z1, float x2, float y2, float z2,
                                 float r, float g, float b, float a) {
        consumer.addVertex(matrix, x1, y1, z1).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y1, z1).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y1, z2).setColor(r, g, b, a);
        consumer.addVertex(matrix, x1, y1, z2).setColor(r, g, b, a);

        consumer.addVertex(matrix, x1, y2, z1).setColor(r, g, b, a);
        consumer.addVertex(matrix, x1, y2, z2).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y2, z2).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y2, z1).setColor(r, g, b, a);

        consumer.addVertex(matrix, x1, y1, z1).setColor(r, g, b, a);
        consumer.addVertex(matrix, x1, y2, z1).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y2, z1).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y1, z1).setColor(r, g, b, a);

        consumer.addVertex(matrix, x1, y1, z2).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y1, z2).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y2, z2).setColor(r, g, b, a);
        consumer.addVertex(matrix, x1, y2, z2).setColor(r, g, b, a);

        consumer.addVertex(matrix, x1, y1, z1).setColor(r, g, b, a);
        consumer.addVertex(matrix, x1, y1, z2).setColor(r, g, b, a);
        consumer.addVertex(matrix, x1, y2, z2).setColor(r, g, b, a);
        consumer.addVertex(matrix, x1, y2, z1).setColor(r, g, b, a);

        consumer.addVertex(matrix, x2, y1, z1).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y2, z1).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y2, z2).setColor(r, g, b, a);
        consumer.addVertex(matrix, x2, y1, z2).setColor(r, g, b, a);
    }

    /**
     * Write the twelve edges of an axis-aligned box into {@code buffer}, which has vanilla's line format,
     * {@code lineWidth} pixels wide.
     */
    public static void vertexBoxLines(PoseStack matrices, BufferBuilder buffer, AABB box, int color, float lineWidth) {
        Matrix4f matrix = matrices.last().pose();
        float a = ((color >>> 24) & 0xFF) / 255.0F;
        float r = ((color >>> 16) & 0xFF) / 255.0F;
        float g = ((color >>> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        float x1 = (float) box.minX, y1 = (float) box.minY, z1 = (float) box.minZ;
        float x2 = (float) box.maxX, y2 = (float) box.maxY, z2 = (float) box.maxZ;
        line(matrix, buffer, x1, y1, z1, x2, y1, z1, r, g, b, a, lineWidth);
        line(matrix, buffer, x2, y1, z1, x2, y1, z2, r, g, b, a, lineWidth);
        line(matrix, buffer, x2, y1, z2, x1, y1, z2, r, g, b, a, lineWidth);
        line(matrix, buffer, x1, y1, z2, x1, y1, z1, r, g, b, a, lineWidth);

        line(matrix, buffer, x1, y2, z1, x2, y2, z1, r, g, b, a, lineWidth);
        line(matrix, buffer, x2, y2, z1, x2, y2, z2, r, g, b, a, lineWidth);
        line(matrix, buffer, x2, y2, z2, x1, y2, z2, r, g, b, a, lineWidth);
        line(matrix, buffer, x1, y2, z2, x1, y2, z1, r, g, b, a, lineWidth);

        line(matrix, buffer, x1, y1, z1, x1, y2, z1, r, g, b, a, lineWidth);
        line(matrix, buffer, x2, y1, z1, x2, y2, z1, r, g, b, a, lineWidth);
        line(matrix, buffer, x2, y1, z2, x2, y2, z2, r, g, b, a, lineWidth);
        line(matrix, buffer, x1, y1, z2, x1, y2, z2, r, g, b, a, lineWidth);
    }

    /** Write one line segment into {@code buffer}, which has vanilla's line format. */
    public static void vertexLine(PoseStack matrices, BufferBuilder buffer, Vec3 from, Vec3 to, int color, float lineWidth) {
        line(matrices.last().pose(), buffer, (float) from.x, (float) from.y, (float) from.z, (float) to.x, (float) to.y, (float) to.z,
                ((color >>> 16) & 0xFF) / 255.0F, ((color >>> 8) & 0xFF) / 255.0F, (color & 0xFF) / 255.0F,
                ((color >>> 24) & 0xFF) / 255.0F, lineWidth);
    }

    private static void line(Matrix4f matrix, BufferBuilder buffer,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             float r, float g, float b, float a, float width) {
        matrix.transformDirection(LINE_TANGENT.set(x2 - x1, y2 - y1, z2 - z1));
        if (LINE_TANGENT.lengthSquared() < 1.0E-14F) return;
        LINE_TANGENT.normalize();
        buffer.addVertex(matrix, x1, y1, z1).setColor(r, g, b, a)
                .setNormal(LINE_TANGENT.x, LINE_TANGENT.y, LINE_TANGENT.z).setLineWidth(width);
        buffer.addVertex(matrix, x2, y2, z2).setColor(r, g, b, a)
                .setNormal(LINE_TANGENT.x, LINE_TANGENT.y, LINE_TANGENT.z).setLineWidth(width);
    }

    /**
     * Draw a thick flat ring (annulus) lying horizontally on the XZ plane at {@code centerY}. Built as a
     * quad strip between an inner and outer radius so the visible thickness is a true world-space
     * measurement rather than a line width in pixels.
     *
     * <p>Used by the FT helper for the feet circles (CIRCLE_10, BOZHESTVENNAYA_AURA).
     *
     * <p>{@code thickness} is in blocks - typical values are 0.10..0.40. {@code segments} controls
     * smoothness; 64-96 is plenty for radii under 15 blocks.
     */
    public static void drawThickFlatRing(PoseStack matrices,
                                         float centerX, float centerY, float centerZ,
                                         float radius, float thickness,
                                         int color, int segments,
                                         boolean depthTest) {
        Matrix4f matrix = matrices.last().pose();
        float a = ((color >>> 24) & 0xFF) / 255.0F;
        float r = ((color >>> 16) & 0xFF) / 255.0F;
        float g = ((color >>> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        float inner = Math.max(0.0F, radius - thickness * 0.5F);
        float outer = radius + thickness * 0.5F;

        CircleLut circle = circleLut(segments);
        BufferBuilder buffer = begin(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < circle.segments; i++) {
            float c1 = circle.cos[i], s1 = circle.sin[i];
            float c2 = circle.cos[i + 1], s2 = circle.sin[i + 1];

            float ix1 = centerX + c1 * inner, iz1 = centerZ + s1 * inner;
            float ix2 = centerX + c2 * inner, iz2 = centerZ + s2 * inner;
            float ox1 = centerX + c1 * outer, oz1 = centerZ + s1 * outer;
            float ox2 = centerX + c2 * outer, oz2 = centerZ + s2 * outer;

            buffer.addVertex(matrix, ix1, centerY, iz1).setColor(r, g, b, a);
            buffer.addVertex(matrix, ix2, centerY, iz2).setColor(r, g, b, a);
            buffer.addVertex(matrix, ox2, centerY, oz2).setColor(r, g, b, a);
            buffer.addVertex(matrix, ox1, centerY, oz1).setColor(r, g, b, a);
        }
        draw(buffer, depthTest ? PhazePipelines.WORLD_QUADS : PhazePipelines.WORLD_QUADS_XRAY, false);
    }

    /**
     * Draw a flat disc on the XZ plane at {@code centerY} that fades from {@code centerColor} in the middle
     * to {@code rimColor} at {@code radius}, blended additively so it reads as a glow on the ground.
     */
    public static void drawFlatGlowDisc(PoseStack matrices,
                                        float centerX, float centerY, float centerZ,
                                        float radius,
                                        int centerColor, int rimColor,
                                        int segments,
                                        boolean depthTest) {
        Matrix4f matrix = matrices.last().pose();
        float ca = ((centerColor >>> 24) & 0xFF) / 255.0F;
        float cr = ((centerColor >>> 16) & 0xFF) / 255.0F;
        float cg = ((centerColor >>> 8) & 0xFF) / 255.0F;
        float cb = (centerColor & 0xFF) / 255.0F;
        float ra = ((rimColor >>> 24) & 0xFF) / 255.0F;
        float rr = ((rimColor >>> 16) & 0xFF) / 255.0F;
        float rg = ((rimColor >>> 8) & 0xFF) / 255.0F;
        float rb = (rimColor & 0xFF) / 255.0F;

        CircleLut circle = circleLut(segments);
        BufferBuilder buffer = begin(PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < circle.segments; i++) {
            float x1 = centerX + circle.cos[i] * radius;
            float z1 = centerZ + circle.sin[i] * radius;
            float x2 = centerX + circle.cos[i + 1] * radius;
            float z2 = centerZ + circle.sin[i + 1] * radius;

            buffer.addVertex(matrix, centerX, centerY, centerZ).setColor(cr, cg, cb, ca);
            buffer.addVertex(matrix, x1, centerY, z1).setColor(rr, rg, rb, ra);
            buffer.addVertex(matrix, x2, centerY, z2).setColor(rr, rg, rb, ra);
        }
        draw(buffer, depthTest ? PhazePipelines.WORLD_GLOW : PhazePipelines.WORLD_GLOW_XRAY, false);
    }

    /**
     * Draw the polyline through {@code points}, moved by the offset, {@code lineWidth} pixels wide. Vertices
     * are written relative to the first point, which keeps them small enough for float precision far from
     * the world origin.
     */
    public static void drawPolylineOffset(PoseStack matrices,
                                          java.util.List<Vec3> points,
                                          double offsetX, double offsetY, double offsetZ,
                                          int color, float lineWidth, boolean depthTest) {
        if (!hasRenderablePolylineSegment(points)) return;
        Vec3 origin = points.get(0);
        matrices.pushPose();
        matrices.translate(origin.x + offsetX, origin.y + offsetY, origin.z + offsetZ);
        float width = Math.max(1.0F, lineWidth);

        BufferBuilder buffer = begin(PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH);
        for (int i = 0; i < points.size() - 1; i++) {
            Vec3 start = points.get(i);
            Vec3 end = points.get(i + 1);
            if (!isRenderablePolylineSegment(start, end)) continue;
            vertexLine(matrices, buffer, start.x - origin.x, start.y - origin.y, start.z - origin.z,
                    end.x - origin.x, end.y - origin.y, end.z - origin.z, color, width);
        }
        draw(buffer, depthTest ? PhazePipelines.WORLD_LINES : PhazePipelines.WORLD_LINES_XRAY, true);
        matrices.popPose();
    }

    private static void vertexLine(PoseStack matrices, VertexConsumer buffer,
                                   double startX, double startY, double startZ,
                                   double endX, double endY, double endZ,
                                   int color, float width) {
        Matrix4f matrix = matrices.last().pose();
        float a = ((color >>> 24) & 0xFF) / 255.0F;
        float r = ((color >>> 16) & 0xFF) / 255.0F;
        float g = ((color >>> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        double dx = endX - startX, dy = endY - startY, dz = endZ - startZ;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!Double.isFinite(length) || length < 1.0E-7) return;
        float nx = (float) (dx / length), ny = (float) (dy / length), nz = (float) (dz / length);
        buffer.addVertex(matrix, (float) startX, (float) startY, (float) startZ)
                .setColor(r, g, b, a).setNormal(matrices.last(), nx, ny, nz).setLineWidth(width);
        buffer.addVertex(matrix, (float) endX, (float) endY, (float) endZ)
                .setColor(r, g, b, a).setNormal(matrices.last(), nx, ny, nz).setLineWidth(width);
    }

    private static boolean hasRenderablePolylineSegment(java.util.List<Vec3> points) {
        if (points == null || points.size() < 2) return false;
        for (int i = 0; i < points.size() - 1; i++) {
            if (isRenderablePolylineSegment(points.get(i), points.get(i + 1))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRenderablePolylineSegment(Vec3 start, Vec3 end) {
        if (start == null || end == null) return false;
        double dx = end.x - start.x;
        double dy = end.y - start.y;
        double dz = end.z - start.z;
        return Double.isFinite(dx) && Double.isFinite(dy) && Double.isFinite(dz)
                && dx * dx + dy * dy + dz * dz >= 1.0E-14;
    }

    private static CircleLut circleLut(int requestedSegments) {
        int segments = Math.max(3, requestedSegments);
        if (segments > MAX_CACHED_CIRCLE_SEGMENTS) {
            return new CircleLut(segments);
        }
        CircleLut cached = CIRCLE_LUT_CACHE[segments];
        if (cached == null) {
            cached = new CircleLut(segments);
            CIRCLE_LUT_CACHE[segments] = cached;
        }
        return cached;
    }

    private static final class CircleLut {
        private final int segments;
        private final float[] cos;
        private final float[] sin;

        private CircleLut(int segments) {
            this.segments = segments;
            this.cos = new float[segments + 1];
            this.sin = new float[segments + 1];
            for (int i = 0; i <= segments; i++) {
                double angle = Math.PI * 2.0 * i / segments;
                cos[i] = (float) Math.cos(angle);
                sin[i] = (float) Math.sin(angle);
            }
        }
    }
}
