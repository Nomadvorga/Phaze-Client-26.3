package vorga.phazeclient.implement.hitrange;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import vorga.phazeclient.implement.features.modules.other.HitRange;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;

public final class HitRangeCircleRenderer {
    private static final float FILLED_OUTLINE_Y_EPSILON = 0.0015F;

    private static int segments;
    private static float[] innerXZ, outerXZ;
    private static float[] transformedInner, transformedOuter;
    private static final Vector3f TRANSFORM_POINT = new Vector3f();

    static {
        computeAngles();
    }

    private HitRangeCircleRenderer() {
    }

    public static void drawCircle(PoseStack matrices, AvatarRenderState state, float modelOffsetY) {
        drawCircle(matrices, state.x, state.y, state.z, state.id, null, modelOffsetY);
    }

    public static void drawCircle(PoseStack matrices, double x, double y, double z,
                                  int id, String name, float modelOffsetY) {
        if (!WorldOverlayRenderer.isRecording()) return;
        HitRange config = HitRange.getInstance();
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        int color = config.color.getColor();
        if (config.randomColors.isValue()) {
            color = (name != null ? name : profileName(id)).hashCode() | 0xFF000000;
        } else if (
                config.colorWhenInRange.isValue()
                        && id != player.getId()
                        && isInRange(x, y, z, player.getX(), player.getY(), player.getZ(), config.radius.getValue())
        ) {
            color = config.inRangeColor.getColor();
        }

        float dy = config.height.getValue() - modelOffsetY;

        HitRange.Mode mode = config.mode();
        switch (mode) {
            case LINE -> {
                if ((color >>> 24) != 0) drawCircleLines(matrices, WorldOverlayRenderer.thinLines(true), dy, color);
            }
            case THICK -> {
                if ((color >>> 24) != 0) drawCircleQuad(matrices, WorldOverlayRenderer.quads(true), dy, color);
            }
            case FILLED -> {
                ResolvedCircleColors resolvedColors = resolveColors(config, mode, color);
                if (((resolvedColors.fillArgb() >>> 24) & 0xFF) > 0) {
                    drawCircleTriangles(matrices, WorldOverlayRenderer.triangles(true), dy, resolvedColors.fillArgb());
                }
                if (((resolvedColors.outlineArgb() >>> 24) & 0xFF) > 0) {
                    drawCircleLines(matrices, WorldOverlayRenderer.thinLines(true), dy + FILLED_OUTLINE_Y_EPSILON, resolvedColors.outlineArgb());
                }
            }
        }
    }

    private static String profileName(int id) {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && level.getEntity(id) instanceof Player player ? player.getGameProfile().name() : "";
    }

    public static boolean isInRange(double x, double y, double z, double px, double py, double pz, double radius) {
        double dx = x - px, dy = y - py, dz = z - pz;
        return dx * dx + dy * dy + dz * dz < radius * radius;
    }

    private static ResolvedCircleColors resolveColors(HitRange config, HitRange.Mode mode, int color) {
        if (mode != HitRange.Mode.FILLED) {
            return new ResolvedCircleColors(color, color);
        }

        int rgb = color & 0x00FFFFFF;
        int fillAlpha = (color >>> 24) & 0xFF;
        int outlineAlpha = Mth.clamp(Math.round(config.outlineOpacity.getValue() * 255.0F), 0, 255);
        return new ResolvedCircleColors((fillAlpha << 24) | rgb, (outlineAlpha << 24) | rgb);
    }

    private static void drawCircleLines(PoseStack matrices, BufferBuilder vertices, float dy, int argb) {
        Matrix4f positionMatrix = matrices.last().pose();
        if ((positionMatrix.properties() & Matrix4f.PROPERTY_TRANSLATION) != 0) {
            float x = positionMatrix.m30(), y = dy + positionMatrix.m31(), z = positionMatrix.m32();
            for (int i = 0; i < segments; i++) {
                translatedVertex(vertices, innerXZ, i * 2, x, y, z, argb);
                translatedVertex(vertices, innerXZ, (i + 1) * 2, x, y, z, argb);
            }
            return;
        }

        transformPoints(positionMatrix, innerXZ, transformedInner, dy);
        for (int i = 0; i < segments; i++) {
            vertex(vertices, transformedInner, i * 3, argb);
            vertex(vertices, transformedInner, (i + 1) * 3, argb);
        }
    }

    private static void drawCircleQuad(PoseStack matrices, BufferBuilder vertices, float dy, int argb) {
        Matrix4f positionMatrix = matrices.last().pose();
        if ((positionMatrix.properties() & Matrix4f.PROPERTY_TRANSLATION) != 0) {
            float x = positionMatrix.m30(), y = dy + positionMatrix.m31(), z = positionMatrix.m32();
            for (int i = 0; i < segments; i++) {
                int a = i * 2, b = a + 2;
                translatedVertex(vertices, innerXZ, a, x, y, z, argb);
                translatedVertex(vertices, outerXZ, a, x, y, z, argb);
                translatedVertex(vertices, outerXZ, b, x, y, z, argb);
                translatedVertex(vertices, innerXZ, b, x, y, z, argb);
            }
            return;
        }

        transformPoints(positionMatrix, innerXZ, transformedInner, dy);
        transformPoints(positionMatrix, outerXZ, transformedOuter, dy);
        for (int i = 0; i < segments; i++) {
            int a = i * 3, b = a + 3;
            vertex(vertices, transformedInner, a, argb);
            vertex(vertices, transformedOuter, a, argb);
            vertex(vertices, transformedOuter, b, argb);
            vertex(vertices, transformedInner, b, argb);
        }
    }

    private static void drawCircleTriangles(PoseStack matrices, BufferBuilder vertices, float dy, int argb) {
        Matrix4f positionMatrix = matrices.last().pose();
        if ((positionMatrix.properties() & Matrix4f.PROPERTY_TRANSLATION) != 0) {
            float x = positionMatrix.m30(), y = dy + positionMatrix.m31(), z = positionMatrix.m32();
            for (int i = 0; i < segments; i++) {
                vertices.addVertex(x, y, z).setColor(argb);
                translatedVertex(vertices, innerXZ, i * 2, x, y, z, argb);
                translatedVertex(vertices, innerXZ, (i + 1) * 2, x, y, z, argb);
            }
            return;
        }

        transformPoints(positionMatrix, innerXZ, transformedInner, dy);
        positionMatrix.transformPosition(0, dy, 0, TRANSFORM_POINT);
        float cx = TRANSFORM_POINT.x, cy = TRANSFORM_POINT.y, cz = TRANSFORM_POINT.z;
        for (int i = 0; i < segments; i++) {
            vertices.addVertex(cx, cy, cz).setColor(argb);
            vertex(vertices, transformedInner, i * 3, argb);
            vertex(vertices, transformedInner, (i + 1) * 3, argb);
        }
    }

    private static void vertex(BufferBuilder vertices, float[] points, int offset, int argb) {
        vertices.addVertex(points[offset], points[offset + 1], points[offset + 2]).setColor(argb);
    }

    private static void translatedVertex(BufferBuilder vertices, float[] xz, int offset, float x, float y, float z, int argb) {
        vertices.addVertex(xz[offset] + x, y, xz[offset + 1] + z).setColor(argb);
    }

    private static void transformPoints(Matrix4f matrix, float[] xz, float[] xyz, float dy) {
        for (int i = 0; i < segments; i++) {
            matrix.transformPosition(xz[i * 2], dy, xz[i * 2 + 1], TRANSFORM_POINT);
            int offset = i * 3;
            xyz[offset] = TRANSFORM_POINT.x;
            xyz[offset + 1] = TRANSFORM_POINT.y;
            xyz[offset + 2] = TRANSFORM_POINT.z;
        }
        System.arraycopy(xyz, 0, xyz, segments * 3, 3);
    }

    public static void computeAngles() {
        HitRange config = HitRange.getInstance();

        segments = Math.max(3, config.circleSegments.getInt());
        innerXZ = new float[(segments + 1) * 2];
        outerXZ = new float[(segments + 1) * 2];
        transformedInner = new float[(segments + 1) * 3];
        transformedOuter = new float[(segments + 1) * 3];
        float radius = config.radius.getValue();
        HitRange.Mode mode = config.mode();

        if (mode == HitRange.Mode.THICK) {
            float thickness = Math.max(0.001f, config.thickness.getValue());
            for (int i = 0; i < segments; i++) {
                float angle = 2.0f * Mth.PI * ((float) i / segments);
                float inner = radius - (thickness / 2.0f);
                float outer = inner + thickness;

                float dx = inner * Mth.sin(angle);
                float dz = inner * Mth.cos(angle);

                float farDx = outer * Mth.sin(angle);
                float farDz = outer * Mth.cos(angle);

                innerXZ[i * 2] = dx;
                innerXZ[i * 2 + 1] = dz;
                outerXZ[i * 2] = farDx;
                outerXZ[i * 2 + 1] = farDz;
            }
        } else {
            for (int i = 0; i < segments; i++) {
                float angle = 2.0f * Mth.PI * ((float) i / segments);
                float dx = radius * Mth.sin(angle);
                float dz = radius * Mth.cos(angle);

                innerXZ[i * 2] = dx;
                innerXZ[i * 2 + 1] = dz;
            }
        }
        System.arraycopy(innerXZ, 0, innerXZ, segments * 2, 2);
        System.arraycopy(outerXZ, 0, outerXZ, segments * 2, 2);
    }

    private record ResolvedCircleColors(int fillArgb, int outlineArgb) {
    }
}
