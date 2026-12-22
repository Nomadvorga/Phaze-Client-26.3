package vorga.phazeclient.implement.features.modules.other;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

public final class ThreeDSkinsGeometryChecks {
    private static final int COLOR = 0xFF89ABCD;
    private static final int LIGHT = 0x00A00050;
    private static final int OVERLAY = 0x000A0003;

    private ThreeDSkinsGeometryChecks() {}

    public static void main(String[] args) {
        checkAlphaClassesAndSharing();
        checkIndexedNativeReplay();
        System.out.println("3D Skins geometry/native stream checks PASSED");
    }

    private static void checkAlphaClassesAndSharing() {
        var empty = bake("zero", 0x00FFFFFF);
        check(!empty.hasAny(), "zero-alpha source is classified as empty");
        check(empty.hat.size() == 6, "empty skin retains six UV shell planes");
        check(!empty.hat.rawNormal(0), "shell planes use the normalized normal path");

        var partial = bakePattern("partial-low", 0x01FFFFFF, true);
        var partialHigh = bakePattern("partial-high", 0xFE123456, true);
        check(partial == partialHigh, "partial alpha values share the same normalized source and geometry");
        check(partial.hasAny() && partial.hat.size() > 6,
                "isolated partial-alpha texels remain geometry-visible and build exposed walls");

        var opaque = bakePattern("opaque", 0xFFFFFFFF, true);
        check(opaque != partial, "opaque and partial alpha classes do not alias");
        check(opaque.hasAny() && opaque.hat.size() > 6, "opaque source has a nonempty shell and walls");

        var mixed = bakeMixed("mixed-alpha");
        check(mixed.hasAny() && mixed.hat.size() > 6,
                "mixed zero, partial and opaque texels retain visible partial-alpha walls");

        ThreeDSkinsVoxelizer.clearCache();
        var rebaked = ThreeDSkinsVoxelizer.get(id("partial-low"));
        check(rebaked != partial && rebaked.hat.size() == partial.hat.size(),
                "depth/cache invalidation rebakes equivalent immutable geometry from Java alpha snapshots");
    }

    private static void checkIndexedNativeReplay() {
        ThreeDSkinsVoxelizer.clearCache();
        var baked = bakePattern("native-stream", 0xFFFFFFFF, true);
        ThreeDSkinsMesh mesh = baked.hat;
        int wallCount = mesh.size() - 6;
        check(wallCount > 0, "opaque fixture has exposed walls before shell planes");
        for (int q = 0; q < mesh.size(); q++) {
            check(mesh.rawNormal(q) == (q < wallCount), "wall and shell normal modes retain their ordered boundary");
        }

        PoseStack matrices = new PoseStack();
        matrices.scale(2.0f, 1.0f, 0.5f);
        PoseStack.Pose entry = matrices.last();
        Matrix4f positionMatrix = entry.pose();
        Matrix3f normalMatrix = entry.normal();
        Recorder recorder = new Recorder();
        mesh.render(entry, recorder, LIGHT, OVERLAY, COLOR);
        check(recorder.vertices.size() == mesh.size() * 4, "indexed replay emits the exact native quad vertex count");

        int rawX = -1;
        int shellX = -1;
        for (int q = 0; q < mesh.size(); q++) {
            var quad = mesh.get(q);
            Vector3f sourceNormal = quad.normal();
            if (mesh.rawNormal(q) && rawX < 0 && sourceNormal.x() != 0) rawX = q;
            if (!mesh.rawNormal(q) && shellX < 0 && sourceNormal.x() != 0) shellX = q;
            for (int corner = 0; corner < 4; corner++) {
                int index = q * 4 + corner;
                var source = quad.vertices()[corner];
                var actual = recorder.vertices.get(index);
                Vector3f expectedPosition = positionMatrix.transformPosition(source.x(), source.y(), source.z(), new Vector3f());
                check(same(actual.x(), expectedPosition.x()) && same(actual.y(), expectedPosition.y())
                                && same(actual.z(), expectedPosition.z()),
                        "position replay matches matrix transform at quad " + q + " corner " + corner);
                check(same(actual.u(), source.u()) && same(actual.v(), source.v()), "UV and face order are retained");
                check(actual.color() == COLOR && actual.light() == LIGHT && actual.overlay() == OVERLAY,
                        "color, light and overlay reach the consumer unchanged");
                Vector3f expectedNormal = mesh.rawNormal(q)
                        ? normalMatrix.transform(sourceNormal.x(), sourceNormal.y(), sourceNormal.z(), new Vector3f())
                        : entry.transformNormal(sourceNormal.x(), sourceNormal.y(), sourceNormal.z(), new Vector3f());
                check(same(actual.nx(), expectedNormal.x()) && same(actual.ny(), expectedNormal.y())
                                && same(actual.nz(), expectedNormal.z()),
                        "normal mode replay matches the native matrix path");
            }
        }
        check(rawX >= 0 && shellX >= 0, "fixture exercises transformed wall and shell normals");
        check(Math.abs(recorder.vertices.get(rawX * 4).nx()) < 0.75f,
                "wall normals preserve the unnormalized inverse-transpose result");
        check(Math.abs(recorder.vertices.get(shellX * 4).nx()) == 1.0f,
                "shell normals use the normalized vanilla result");
    }

    private static ThreeDSkinsVoxelizer.BakedSkinLayers bake(String name, int argb) {
        Identifier id = id(name);
        try (NativeImage image = new NativeImage(64, 64, false)) {
            image.fillRect(0, 0, 64, 64, argb);
            ThreeDSkinsVoxelizer.bake(id, image);
        }
        ThreeDSkinsVoxelizer.BakedSkinLayers baked = ThreeDSkinsVoxelizer.get(id);
        check(baked != null, "captured fixture bakes: " + name);
        return baked;
    }

    private static ThreeDSkinsVoxelizer.BakedSkinLayers bakePattern(String name, int argb, boolean checkerboard) {
        Identifier id = id(name);
        try (NativeImage image = new NativeImage(64, 64, false)) {
            image.fillRect(0, 0, 64, 64, 0);
            for (int v = 0; v < 64; v++) for (int u = 0; u < 64; u++) {
                if (!checkerboard || ((u + v) & 1) == 0) image.setPixel(u, v, argb);
            }
            ThreeDSkinsVoxelizer.bake(id, image);
        }
        ThreeDSkinsVoxelizer.BakedSkinLayers baked = ThreeDSkinsVoxelizer.get(id);
        check(baked != null, "captured patterned fixture bakes: " + name);
        return baked;
    }

    private static ThreeDSkinsVoxelizer.BakedSkinLayers bakeMixed(String name) {
        Identifier id = id(name);
        try (NativeImage image = new NativeImage(64, 64, false)) {
            image.fillRect(0, 0, 64, 64, 0);
            int[] colors = {0, 0x01ABCDEF, 0x80ABCDEF, 0xFE123456, 0xFFFFFFFF};
            for (int v = 0; v < 64; v++) for (int u = 0; u < 64; u++) {
                int color = colors[(u + v) % colors.length];
                if (color != 0) image.setPixel(u, v, color);
            }
            ThreeDSkinsVoxelizer.bake(id, image);
        }
        ThreeDSkinsVoxelizer.BakedSkinLayers baked = ThreeDSkinsVoxelizer.get(id);
        check(baked != null, "captured mixed-alpha fixture bakes: " + name);
        return baked;
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("phaze", "three_d_skins_test/" + name);
    }

    private static boolean same(float left, float right) {
        return left == right || Float.floatToIntBits(left) == Float.floatToIntBits(right);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private record Vertex(float x, float y, float z, int color, float u, float v,
                          int overlay, int light, float nx, float ny, float nz) {}

    private static final class Recorder implements VertexConsumer {
        private final List<Vertex> vertices = new ArrayList<>();

        @Override public VertexConsumer setColor(int color) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
        @Override public VertexConsumer setUv3(float u, float v) { return this; }
        @Override public VertexConsumer addVertex(float x, float y, float z) { return this; }
        @Override public VertexConsumer setColor(int red, int green, int blue, int alpha) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v, int overlay,
                           int light, float normalX, float normalY, float normalZ) {
            vertices.add(new Vertex(x, y, z, color, u, v, overlay, light, normalX, normalY, normalZ));
        }
    }
}
