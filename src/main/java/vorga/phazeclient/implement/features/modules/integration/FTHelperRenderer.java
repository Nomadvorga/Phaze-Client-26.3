package vorga.phazeclient.implement.features.modules.integration;

import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.DeltaTracker;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.HitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import vorga.phazeclient.api.system.render.Render3DUtil;

public final class FTHelperRenderer {
    private static final float FILL_ALPHA_SCALE = 0.18F;
    private static final double TRAPKA_BLOCK_INSET = 0.01;
    private static final float REFERENCE_THICKNESS_RADIUS = 10.0F;
    private static final float SNOWBALL_RADIUS = 3.5F;

    private static float scaledThickness(FTHelper module, float radius) {
        return module.circleThickness.getValue() * (radius / REFERENCE_THICKNESS_RADIUS);
    }

    private FTHelperRenderer() {
    }

    public static void render(PoseStack matrices, Vec3 cameraPos, DeltaTracker tickCounter) {
        FTHelper module = FTHelper.getInstance();
        if (module == null || !module.isEnabled()) {
            return;
        }
        FTHelper.HighlightType type = module.getHighlightType();
        if (type == FTHelper.HighlightType.NONE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) {
            return;
        }
        switch (type) {
            case TRAPKA -> drawTrapkaBox(matrices, cameraPos, mc.player.blockPosition(), module, 1);
            case TRAPKA_DRAGON -> drawTrapkaBox(matrices, cameraPos, mc.player.blockPosition(), module, 3);
            case CIRCLE_10 -> drawCircleAtFeet(matrices, cameraPos, tickCounter, mc.player, module, 10.0F);
            case BOZHESTVENNAYA_AURA -> drawCircleAtFeet(matrices, cameraPos, tickCounter, mc.player, module, 2.0F);
            case SNEZHOK_PREDICTION -> drawSnezhokPrediction(matrices, cameraPos, tickCounter, mc, module);
            case PLAST -> drawPlastBox(matrices, cameraPos);
            case NONE -> {   }
        }
    }

    private static void drawTrapkaBox(PoseStack matrices, Vec3 cameraPos, BlockPos block, FTHelper module, int halfExtent) {
        int color = module.resolveBoxColor();
        Render3DUtil.drawBox(matrices,
                (float) (block.getX() - halfExtent + TRAPKA_BLOCK_INSET - cameraPos.x),
                (float) (block.getY() + TRAPKA_BLOCK_INSET - cameraPos.y),
                (float) (block.getZ() - halfExtent + TRAPKA_BLOCK_INSET - cameraPos.z),
                (float) (block.getX() + halfExtent + 1 - TRAPKA_BLOCK_INSET - cameraPos.x),
                (float) (block.getY() + 3 - TRAPKA_BLOCK_INSET - cameraPos.y),
                (float) (block.getZ() + halfExtent + 1 - TRAPKA_BLOCK_INSET - cameraPos.z),
                color, FILL_ALPHA_SCALE, 2.0F);
    }

    private static void drawCircleAtFeet(PoseStack matrices, Vec3 cameraPos, DeltaTracker tickCounter,
                                         LocalPlayer player, FTHelper module, float radius) {
        float delta = tickCounter.getGameTimeDeltaPartialTick(false);
        float x = (float) (Mth.lerp(delta, player.xo, player.getX()) - cameraPos.x);
        float y = (float) (Mth.lerp(delta, player.yo, player.getY()) - cameraPos.y + 0.05);
        float z = (float) (Mth.lerp(delta, player.zo, player.getZ()) - cameraPos.z);
        drawCircle(matrices, x, y, z, radius, scaledThickness(module, radius), module.resolveCircleColor(),
                glowStrength(module), 96);
    }

    private static float glowStrength(FTHelper module) {
        return module.circleGlow.isValue() ? Math.min(2.0F, module.circleGlowStrength.getValue()) : 0;
    }

    private static void drawCircle(PoseStack matrices, float x, float y, float z, float radius, float thickness,
                                   int color, float glow, int segments) {
        if (glow > 0) {
            int rim = color & 0x00FFFFFF;
            int center = (Math.round(80.0F * glow) << 24) | rim;
            Render3DUtil.drawFlatGlowDisc(matrices, x, y, z, radius * (1.0F + 0.2F * glow), center, rim, segments, true);
        }
        Render3DUtil.drawThickFlatRing(matrices, x, y, z, radius, thickness, color, segments, true);
    }

    private static void drawSnezhokPrediction(PoseStack matrices, Vec3 cameraPos, DeltaTracker tickCounter,
                                              Minecraft mc, FTHelper module) {
        if (mc.level == null) return;
        Player player = mc.player;
        float tickDelta = tickCounter.getGameTimeDeltaPartialTick(false);
        Vec3 eye = player.getEyePosition(tickDelta);
        Vec3 look = player.getViewVector(tickDelta);
        Vec3 hit = resolveSnezhokHit(mc.level, CollisionContext.of(player), eye, look);
        if (hit == null) return;
        drawCircle(matrices, (float) (hit.x - cameraPos.x), (float) (hit.y - cameraPos.y + 0.05F),
                (float) (hit.z - cameraPos.z), SNOWBALL_RADIUS, scaledThickness(module, SNOWBALL_RADIUS),
                module.resolveCircleColor(), glowStrength(module), 64);
    }

    static Vec3 resolveSnezhokHit(BlockGetter world, CollisionContext context, Vec3 eye, Vec3 look) {
        // One ray per segment is still required. The player's collision context is constant during the flight.
        double vx = look.x * 1.5, vy = look.y * 1.5, vz = look.z * 1.5;
        Vec3 pos = eye;
        for (int i = 0; i < 200; i++) {
            Vec3 next = pos.add(vx, vy, vz);
            HitResult result = world.clip(new ClipContext(pos, next,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context));
            if (result.getType() != HitResult.Type.MISS) return result.getLocation();
            if (next.y < -64 || next.distanceToSqr(eye) > 10_000.0) break;
            vx *= 0.99;
            vy = vy * 0.99 - 0.03;
            vz *= 0.99;
            pos = next;
        }
        return null;
    }

    private static void drawPlastBox(PoseStack matrices, Vec3 cameraPos) {
        FTHelper module = FTHelper.getInstance();
        BlockPos target = module.getTargetBlockPos();
        Direction side = module.getTargetBlockSide();
        if (target == null || side == null) return;
        double x1, y1, z1, x2, y2, z2;
        switch (side) {
            case UP -> {
                x1 = target.getX() - 2;
                y1 = target.getY() + 1;
                z1 = target.getZ() - 2;
                x2 = target.getX() + 3;
                y2 = target.getY() + 3;
                z2 = target.getZ() + 3;
            }
            case DOWN -> {
                x1 = target.getX() - 2;
                y1 = target.getY() - 1;
                z1 = target.getZ() - 2;
                x2 = target.getX() + 3;
                y2 = target.getY() + 1;
                z2 = target.getZ() + 3;
            }
            case NORTH, SOUTH -> {
                x1 = target.getX() - 2;
                y1 = target.getY() - 2;
                z1 = side == Direction.SOUTH ? target.getZ() + 1 : target.getZ() - 1;
                x2 = target.getX() + 3;
                y2 = target.getY() + 3;
                z2 = side == Direction.SOUTH ? target.getZ() + 3 : target.getZ() + 1;
            }
            default -> {
                x1 = side == Direction.EAST ? target.getX() + 1 : target.getX() - 1;
                y1 = target.getY() - 2;
                z1 = target.getZ() - 2;
                x2 = side == Direction.EAST ? target.getX() + 3 : target.getX() + 1;
                y2 = target.getY() + 3;
                z2 = target.getZ() + 3;
            }
        }
        Render3DUtil.drawBox(matrices,
                (float) (x1 - cameraPos.x), (float) (y1 - cameraPos.y), (float) (z1 - cameraPos.z),
                (float) (x2 - cameraPos.x), (float) (y2 - cameraPos.y), (float) (z2 - cameraPos.z),
                module.resolveBoxColor(), FILL_ALPHA_SCALE, 2.0F);
    }

    public static void renderSnowballs(PoseStack matrices, Vec3 cameraPos, DeltaTracker tickCounter) {
        FTHelper module = FTHelper.getInstance();
        if (module == null || !module.isEnabled() || !module.snezhokZamorozkaEnabled.isValue()) return;
        var list = module.getTrackedSnowballs();
        if (list.isEmpty()) return;
        int color = module.resolveCircleColor();
        float thickness = scaledThickness(module, SNOWBALL_RADIUS);
        float glow = glowStrength(module);
        float delta = tickCounter.getGameTimeDeltaPartialTick(false);
        for (int i = 0; i < list.size(); i++) {
            var tracked = list.get(i);
            var snowball = tracked.snowball;
            float x = (float) (Mth.lerp(delta, snowball.xo, snowball.getX()) - cameraPos.x);
            float y = (float) (Mth.lerp(delta, snowball.yo, snowball.getY()) - cameraPos.y + 0.05F);
            float z = (float) (Mth.lerp(delta, snowball.zo, snowball.getZ()) - cameraPos.z);
            drawCircle(matrices, x, y, z, SNOWBALL_RADIUS, thickness, color, glow, 64);
            var trail = tracked.getTrail();
            if (trail != null && trail.size() >= 2) {
                Render3DUtil.drawPolylineOffset(matrices, trail,
                        -cameraPos.x, -cameraPos.y, -cameraPos.z,
                        color, 2.0F, true);
            }
        }
    }

    public static void renderHighlight(PoseStack matrices, Vec3 cameraPos, DeltaTracker tickCounter) {
        render(matrices, cameraPos, tickCounter);
    }
}
