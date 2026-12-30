package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Native26 per-face lighting depends on winding as well as the transformed normal. */
final class CosmeticLightingFacingChecks {
    static void verify(ModelPart vanilla, BlockbenchWingModel cosmetic) {
        int faces = 0;
        for (int mode = 0; mode < 4; mode++) {
            boolean world = mode >= 2, paperDoll = mode == 1;
            for (int yaw : new int[]{0, 35, 145, 220}) {
                PoseStack matrices = new PoseStack();
                matrices.translate(128, 96, 0);
                if (world) matrices.scale(-100, -100, 100);
                else matrices.scale(100, 100, -100);
                matrices.rotate(Axis.XP.rotationDegrees(-12));
                matrices.rotate(Axis.YP.rotationDegrees(yaw));
                matrices.translate(-.5f, .5f, -.5f);
                Sink expected = new Sink();
                vanilla.render(matrices, expected, 15728880, 655360, -1);
                matrices.scale(1, -1, 1);
                Sink actual = new Sink();
                List<Runnable> deferred = new ArrayList<>();
                SubmitNodeStorage collector = new SubmitNodeStorage() {
                    @Override public void submitCustomGeometry(PoseStack pose, RenderType type,
                                                               SubmitNodeCollector.CustomGeometryRenderer draw) {
                        var captured = pose.last().copy();
                        deferred.add(() -> draw.render(captured, actual));
                    }
                };
                // Both world CPU/GPU cases share this captured scalar fallback contract;
                // the original raster gate separately exercises the native GPU instance.
                if (world) cosmetic.render(matrices, collector, 15728880, CosmeticsRenderer.STATIC_POSE, matrices.last(), 0);
                else if (paperDoll) vorga.phazeclient.implement.hud.PaperDollLightingFixture.draw(() ->
                        cosmetic.render(matrices, collector, 15728880, CosmeticsRenderer.STATIC_POSE, matrices.last(), 0));
                else CosmeticsRenderer.renderPreview("none", 1, () -> cosmetic.renderCatalog(matrices, collector, 15728880, matrices.last()));
                // Replay after preview/PaperDoll scopes have ended: context must be captured.
                deferred.forEach(Runnable::run);
                var before = expected.faces();
                var after = actual.faces();
                require(before.size() == 6 && after.size() == 6, "all six native/cosmetic cube faces must be submitted");
                for (Face nativeFace : before) {
                    Face cosmeticFace = after.stream().min(Comparator.comparingDouble(face ->
                            face.center.distanceSquared(nativeFace.center))).orElseThrow();
                    require(nativeFace.center.distance(cosmeticFace.center) < .001f, "native/cosmetic face positions differ");
                    require(nativeFace.normal.distance(cosmeticFace.normal) < .00001f, "native/cosmetic face normals differ");
                    require(Math.abs(nativeFace.winding) > .99f && Math.abs(cosmeticFace.winding) > .99f
                                    && Math.signum(nativeFace.winding) == Math.signum(cosmeticFace.winding),
                            "native/cosmetic per-face lighting winding differs: world=" + world + ", paperDoll=" + paperDoll + ", yaw=" + yaw);
                    faces++;
                }
            }
        }
        System.out.println("Cosmetic native lighting facing checks passed: " + faces);
    }

    private record Face(Vector3f center, Vector3f normal, float winding) {}
    private static final class Sink implements VertexConsumer {
        final List<Vector3f> positions = new ArrayList<>(), normals = new ArrayList<>();
        public VertexConsumer addVertex(float x,float y,float z) { positions.add(new Vector3f(x,y,z)); return this; }
        public VertexConsumer setNormal(float x,float y,float z) { normals.add(new Vector3f(x,y,z)); return this; }
        public VertexConsumer setColor(int color) { return this; }
        public VertexConsumer setColor(int r,int g,int b,int a) { return this; }
        public VertexConsumer setUv(float u,float v) { return this; }
        public VertexConsumer setUv1(int u,int v) { return this; }
        public VertexConsumer setUv2(int u,int v) { return this; }
        public VertexConsumer setUv3(float u,float v) { return this; }
        public VertexConsumer setLineWidth(float width) { return this; }
        List<Face> faces() {
            require(positions.size() == normals.size() && positions.size() % 4 == 0, "complete native face payload required");
            List<Face> faces = new ArrayList<>();
            for (int i=0;i<positions.size();i+=4) {
                var center = new Vector3f();
                for(int v=0;v<4;v++)center.add(positions.get(i+v));
                center.mul(.25f);
                var normal = normals.get(i);
                var winding = new Vector3f(positions.get(i+1)).sub(positions.get(i))
                        .cross(new Vector3f(positions.get(i+2)).sub(positions.get(i))).normalize().dot(normal);
                faces.add(new Face(center,normal,winding));
            }
            return faces;
        }
    }
    private static void require(boolean condition,String message) { if(!condition)throw new AssertionError(message); }
}
