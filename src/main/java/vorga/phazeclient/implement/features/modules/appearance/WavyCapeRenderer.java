package vorga.phazeclient.implement.features.modules.appearance;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

public final class WavyCapeRenderer {
    public static final int PART_COUNT = CapePhysicsSimulation.PART_COUNT;
    private static final float CAPE_WIDTH = 10.0f / 16.0f;
    private static final float CAPE_HEIGHT = 1.0f;
    private static final float CAPE_DEPTH = 1.0f / 16.0f;
    private static final float PHAZE_CAPE_DEPTH = 3.0f / 16.0f;

    private static final Vector4f V_A = new Vector4f();
    private static final Vector4f V_B = new Vector4f();
    private static final Vector4f V_C = new Vector4f();
    private static final Vector3f EMIT_POSITION = new Vector3f();

    private static final Int2ObjectOpenHashMap<Cape> SIMULATIONS = new Int2ObjectOpenHashMap<>();
    private static long lastPurge = 0;

    private static final class Cape {
        final CapePhysicsSimulation simulation = new CapePhysicsSimulation();
        final Matrix4f[] segments = new Matrix4f[PART_COUNT];

        Cape() {
            for (int i = 0; i < PART_COUNT; i++) {
                segments[i] = new Matrix4f();
            }
        }
    }

    private WavyCapeRenderer() {}

    public static void renderWavyCape(
            PoseStack matrices,
            SubmitNodeCollector collector,
            Identifier texture,
            int light,
            AvatarRenderState state
    ) {
        renderWavyCape(matrices, collector, texture, light, state, false);
    }

    public static void renderWavyCape(PoseStack matrices, SubmitNodeCollector collector, Identifier texture,
                                      int light, AvatarRenderState state, boolean phazeCape) {
        WaveCapes module = WaveCapes.getInstance();
        if (module == null || !module.isEnabled()) return;
        if (state.isInvisible || !state.showCape) return;

        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return;

        long now = System.currentTimeMillis();
        if (now - lastPurge > 10000) {
            lastPurge = now;
            if (SIMULATIONS.size() > 64) {
                SIMULATIONS.clear();
            }
        }

        Entity entity = client.level.getEntity(state.id);
        boolean underwater = entity != null && entity.isUnderWater();
        float delta = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);

        Cape cape = SIMULATIONS.computeIfAbsent(state.id, id -> new Cape());
        CapePhysicsSimulation sim = cape.simulation;

        float forwardDelta = 0.0f;
        float verticalDelta = 0.0f;
        float strafeDelta = 0.0f;

        if (entity != null) {
            float yawRad = (float) Math.toRadians(-entity.getYRot());
            float dx = (float) (entity.getX() - entity.xOld);
            float dy = (float) (entity.getY() - entity.yOld);
            float dz = (float) (entity.getZ() - entity.zOld);
            strafeDelta = Mth.cos(yawRad) * dx - Mth.sin(yawRad) * dz;
            verticalDelta = dy < 0.0f ? dy * 0.2f : dy;
            forwardDelta = (float) Math.sqrt(dx * dx + dz * dz) * 10.0f;
        }

        long simulationTick = entity != null ? entity.tickCount : client.level.getGameTime();
        sim.updateForTick(
                simulationTick,
                forwardDelta,
                verticalDelta,
                strafeDelta,
                module.gravity.getValue(),
                module.heightMultiplier.getValue(),
                module.strafeMultiplier.getValue(),
                state.isDiscrete,
                underwater
        );

        for (int part = 0; part < PART_COUNT; part++) {
            matrices.pushPose();
            matrices.translate(0.0D, 0.0D, 0.125D);

            float firstX = sim.getLerpX(0, delta);
            float currX = sim.getLerpX(part, delta);
            float x = currX - firstX;
            if (x > 0) x = 0;
            float y = sim.getLerpY(0, delta) - part - sim.getLerpY(part, delta);
            float z = sim.getLerpZ(0, delta) - sim.getLerpZ(part, delta);
            float partRotation = sim.getSegmentRotation(part, delta);

            float naturalWind = calculateNaturalWind(part, underwater, module);

            matrices.rotate(Axis.XP.rotationDegrees(6.0f + naturalWind));
            matrices.rotate(Axis.YP.rotationDegrees(180.0f));

            matrices.translate(-z / PART_COUNT, y / PART_COUNT, x / PART_COUNT);
            matrices.translate(0.0f, 0.48f / 16.0f, -0.48f / 16.0f);
            matrices.translate(0.0f, part * 1.0f / PART_COUNT, 0.0f);
            matrices.rotate(Axis.XP.rotationDegrees(-partRotation));
            matrices.translate(0.0f, -part * 1.0f / PART_COUNT, 0.0f);
            matrices.translate(0.0f, -0.48f / 16.0f, 0.48f / 16.0f);

            cape.segments[part].set(matrices.last().pose());
            matrices.popPose();
        }

        if (collector == null || texture == null) return;
        Matrix4f[] segments = new Matrix4f[PART_COUNT];
        for (int part = 0; part < PART_COUNT; part++) segments[part] = new Matrix4f(cape.segments[part]);
        float depth = phazeCape ? PHAZE_CAPE_DEPTH : CAPE_DEPTH;
        collector.submitCustomGeometry(matrices, RenderTypes.entityCutout(texture),
                (pose, consumer) -> drawSmoothMesh(consumer, segments, light, depth));
    }

    private static void drawSmoothMesh(VertexConsumer consumer, Matrix4f[] segments, int light, float capeDepth) {
        float texelU = 1.0f / 64.0f;
        float texelV = 1.0f / 32.0f;
        float halfW = CAPE_WIDTH / 2.0f;

        for (int part = 0; part < PART_COUNT; part++) {
            int prev = Math.max(part - 1, 0);
            Matrix4f matPrev = segments[prev];
            Matrix4f matCurr = segments[part];

            float yTop = part * (CAPE_HEIGHT / PART_COUNT);
            float yBot = (part + 1) * (CAPE_HEIGHT / PART_COUNT);

            if (part == 0) {
                float minU = 1.0f * texelU;
                float maxU = 11.0f * texelU;
                float v0 = 0.0f;
                float v1 = texelV;
                drawQuad(consumer, light,
                        matPrev,  halfW, 0.0f, 0.0f, maxU, v1,
                        matPrev, -halfW, 0.0f, 0.0f, minU, v1,
                        matPrev, -halfW, 0.0f, -capeDepth, minU, v0,
                        matPrev,  halfW, 0.0f, -capeDepth, maxU, v0,
                        false);
            }

            if (part == PART_COUNT - 1) {
                float minU = 11.0f * texelU;
                float maxU = 21.0f * texelU;
                float v0 = 0.0f;
                float v1 = texelV;
                drawQuad(consumer, light,
                        matCurr,  halfW, CAPE_HEIGHT, -capeDepth, maxU, v0,
                        matCurr, -halfW, CAPE_HEIGHT, -capeDepth, minU, v0,
                        matCurr, -halfW, CAPE_HEIGHT, 0.0f, minU, v1,
                        matCurr,  halfW, CAPE_HEIGHT, 0.0f, maxU, v1,
                        false);
            }

            float minU = 0.0f;
            float maxU = 1.0f * texelU;
            float minV = texelV * (part + 1);
            float maxV = minV + texelV;
            drawQuad(consumer, light,
                    matCurr, -halfW, yBot, 0.0f, minU, maxV,
                        matCurr, -halfW, yBot, -capeDepth, maxU, maxV,
                        matPrev, -halfW, yTop, -capeDepth, maxU, minV,
                    matPrev, -halfW, yTop, 0.0f, minU, minV,
                    false);

            minU = 11.0f * texelU;
            maxU = 12.0f * texelU;
            drawQuad(consumer, light,
                        matCurr, halfW, yBot, -capeDepth, minU, maxV,
                    matCurr, halfW, yBot, 0.0f, maxU, maxV,
                    matPrev, halfW, yTop, 0.0f, maxU, minV,
                        matPrev, halfW, yTop, -capeDepth, minU, minV,
                    false);

            minU = 1.0f * texelU;
            maxU = 11.0f * texelU;
            drawQuad(consumer, light,
                        matPrev,  halfW, yTop, -capeDepth, maxU, minV,
                        matPrev, -halfW, yTop, -capeDepth, minU, minV,
                        matCurr, -halfW, yBot, -capeDepth, minU, maxV,
                        matCurr,  halfW, yBot, -capeDepth, maxU, maxV,
                    false);

            minU = 12.0f * texelU;
            maxU = 22.0f * texelU;
            drawQuad(consumer, light,
                    matPrev,  halfW, yTop, 0.0f, minU, minV,
                    matPrev, -halfW, yTop, 0.0f, maxU, minV,
                    matCurr, -halfW, yBot, 0.0f, maxU, maxV,
                    matCurr,  halfW, yBot, 0.0f, minU, maxV,
                    true);
        }
    }

    private static void drawQuad(
            VertexConsumer consumer,
            int light,
            Matrix4f matA, float ax, float ay, float az, float au, float av,
            Matrix4f matB, float bx, float by, float bz, float bu, float bv,
            Matrix4f matC, float cx, float cy, float cz, float cu, float cv,
            Matrix4f matD, float dx, float dy, float dz, float du, float dv,
            boolean invertNormal
    ) {
        matA.transform(ax, ay, az, 1.0f, V_A);
        matB.transform(bx, by, bz, 1.0f, V_B);
        matC.transform(cx, cy, cz, 1.0f, V_C);

        float uX = V_B.x - V_A.x;
        float uY = V_B.y - V_A.y;
        float uZ = V_B.z - V_A.z;

        float wX = V_C.x - V_A.x;
        float wY = V_C.y - V_A.y;
        float wZ = V_C.z - V_A.z;

        float nx = uY * wZ - uZ * wY;
        float ny = uZ * wX - uX * wZ;
        float nz = uX * wY - uY * wX;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1.0E-4f) {
            nx /= len;
            ny /= len;
            nz /= len;
        } else {
            nx = 0.0f;
            ny = 0.0f;
            nz = 1.0f;
        }

        if (invertNormal) {
            nx = -nx;
            ny = -ny;
            nz = -nz;
        }

        emit(consumer, matA, ax, ay, az, au, av, light, nx, ny, nz);
        emit(consumer, matB, bx, by, bz, bu, bv, light, nx, ny, nz);
        emit(consumer, matC, cx, cy, cz, cu, cv, light, nx, ny, nz);
        emit(consumer, matD, dx, dy, dz, du, dv, light, nx, ny, nz);
    }

    private static void emit(VertexConsumer consumer, Matrix4f matrix, float x, float y, float z, float u, float v,
                             int light, float nx, float ny, float nz) {
        Vector3f position = matrix.transformPosition(x, y, z, EMIT_POSITION);
        consumer.addVertex(position.x, position.y, position.z, 0xFFFFFFFF, u, v, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
    }

    private static float calculateNaturalWind(int part, boolean underwater, WaveCapes module) {
        if (!module.windEffect.isValue()) {
            return 0.0f;
        }

        double speed = 1.0;
        double baseCycleMs = underwater ? 3240.0 : 1080.0;
        double cycleMs = baseCycleMs / speed;

        long now = System.currentTimeMillis();
        double progress = ((double) now % cycleMs) / cycleMs;

        float partFraction = (float) (part + 1) / (float) PART_COUNT;

        double phase = (partFraction * 2.0 * Math.PI) - (progress * 2.0 * Math.PI);

        double wave = Math.sin(phase) + 0.15 * Math.sin(2.0 * phase + 0.4);

        float windEase = 0.2f + 0.8f * (float) Math.sin((partFraction * Math.PI) / 2.0);

        return (float) (wave * 3.0 * windEase);
    }
}
