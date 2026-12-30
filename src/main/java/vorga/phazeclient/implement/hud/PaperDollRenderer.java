package vorga.phazeclient.implement.hud;

import org.joml.Quaternionf;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.features.modules.hud.PaperDoll;
import vorga.phazeclient.mixins.ClientAvatarStateAccessor;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;

public final class PaperDollRenderer {
    private static final long AUTO_HIDE_LINGER_MS = 500L;
    private static final float RADIANS = (float) (Math.PI / 180.0);
    private static final int MAX_ENTITIES = 8;

    private static final Snapshot[] SNAPSHOTS = new Snapshot[MAX_ENTITIES];

    static {
        for (int i = 0; i < MAX_ENTITIES; i++) SNAPSHOTS[i] = new Snapshot();
    }

    private static int count;
    private static boolean drawing;
    private static long visibleUntilMs;

    private PaperDollRenderer() {
    }

    static final int FULL_FRAME = Integer.MAX_VALUE;
    private static float lastPadding = Float.POSITIVE_INFINITY;

    static float capturePadding(float pixelScale) { return lastPadding * pixelScale; }

    static float paddingUnits(int side, float size) {
        if (side == FULL_FRAME) return Float.POSITIVE_INFINITY;
        float scale = size / PaperDoll.BASE_DOLL_SIZE;
        return (Math.max(0, (side - PaperDoll.panelWidth(scale)) * .5F) + 2) / scale;
    }

    static int targetSide(EntityRenderState state, float size) {
        if (!(state instanceof AvatarRenderState player) || state.getClass() != AvatarRenderState.class
                || player.isPassenger || player.isFallFlying || player.isAutoSpinAttack || player.swimAmount > 0
                || player.deathTime > 0 || player.isUpsideDown
                || player.pose != Pose.STANDING && player.pose != Pose.CROUCHING
                || !(player.scale > 0 && player.scale <= 1 && player.ageScale > 0 && player.ageScale <= 1)) {
            return FULL_FRAME;
        }
        double radius = Math.max(itemRadius(player.leftHandItemState), itemRadius(player.rightHandItemState));
        radius = Math.max(radius, Math.max(itemRadius(player.headItem), itemRadius(player.heldOnHead)));
        double pixels = (2 + radius) * 2 * size + 4;
        if (!Double.isFinite(pixels) || pixels >= Integer.MAX_VALUE - 16) return FULL_FRAME;
        return ((int) Math.ceil(pixels) + 15) & ~15;
    }

    private static double itemRadius(ItemStackRenderState item) {
        if (item.isEmpty()) return 0;
        var bounds = item.getModelBoundingBox();
        double radiusX = Math.max(Math.abs(bounds.minX), Math.abs(bounds.maxX));
        double radiusY = Math.max(Math.abs(bounds.minY), Math.abs(bounds.maxY));
        double radiusZ = Math.max(Math.abs(bounds.minZ), Math.abs(bounds.maxZ));
        return Math.sqrt(radiusX * radiusX + radiusY * radiusY + radiusZ * radiusZ);
    }

    static void setDrawing(boolean value) { drawing = value; }

    public static boolean isDrawing() {
        return drawing;
    }

    public static Entity subject(Minecraft client) {
        Entity camera = client.getCameraEntity();
        return camera != null ? camera : client.player;
    }

    public static boolean isHidden(Minecraft client, PaperDoll doll, Entity subject) {
        if (doll.hideDuringF3.isValue() && client.getDebugOverlay().showDebugScreen()) return true;
        if (doll.hideDuringScreens.isValue() && client.gui.screen() != null) return true;
        if (doll.hideInF5.isValue() && !client.options.getCameraType().isFirstPerson()) return true;
        if (doll.autoHide.isValue() && subject instanceof LivingEntity living) {
            long now = Util.getMillis();
            if (isBusy(living)) {
                visibleUntilMs = now + AUTO_HIDE_LINGER_MS;
            } else if (now > visibleUntilMs) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBusy(LivingEntity entity) {
        return entity.isCrouching() || entity.isSprinting() || entity.isFallFlying() || entity.isVisuallySwimming()
                || entity.isPassenger() || entity.isBlocking() || entity.isUsingItem() || entity.isSwinging()
                || entity.hurtTime > 0 || entity.isOnFire() || entity.isInPowderSnow;
    }

    public static void draw(PhazeGraphics context, PaperDoll doll, Entity subject,
                            float feetX, float feetY, float size, float tickDelta) {
        lastPadding = Float.POSITIVE_INFINITY;
        if (subject == null || !Float.isFinite(feetX) || !Float.isFinite(feetY) || !Float.isFinite(size) || size <= 0) return;
        Minecraft client = Minecraft.getInstance();
        int width = client.getWindow().getGuiScaledWidth(), height = client.getWindow().getGuiScaledHeight();
        if (width <= 0 || height <= 0) return;
        float turn = (float) Math.atan(-doll.lookingSides.getValue() / 40.0F);
        float tilt = (float) Math.atan(doll.lookingUpDown.getValue() / 40.0F);
        float yaw = 180.0F + turn * 40.0F;
        float bodyYaw = 180.0F + turn * 20.0F;
        float fixedPitch = -tilt * 20.0F;

        if (subject instanceof LivingEntity living && (living.isFallFlying() || living.isAutoSpinAttack())) {
            float ticks = living.getFallFlyingTicks() + tickDelta;
            float progress = Mth.clamp(ticks * ticks / 100.0F, 0.0F, 1.0F);
            feetY -= size * (1.0F + progress / 90.0F) - size * 0.2F;
        }

        Entity root = subject.getRootVehicle();
        collect(subject, root);

        float turnBy = (facing(root, yaw, bodyYaw) - realFacing(root, tickDelta)) * RADIANS;
        float sin = Mth.sin(turnBy);
        float cos = Mth.cos(turnBy);
        double rootX = Mth.lerp(tickDelta, root.xo, root.getX());
        double rootZ = Mth.lerp(tickDelta, root.zo, root.getZ());
        double subjectY = Mth.lerp(tickDelta, subject.yo, subject.getY());

        EntityRenderDispatcher dispatcher = client.getEntityRenderDispatcher();
        EntityRenderState[] states = new EntityRenderState[count];
        double[] offsets = new double[count * 3];
        int captured = 0;
        boolean previousDrawing = drawing;
        drawing = true;
        try {
            while (captured < count) {
                Snapshot snapshot = SNAPSHOTS[captured];
                Entity entity = snapshot.entity;
                snapshot.capture();
                int index = captured++;
                double dx = Mth.lerp(tickDelta, entity.xo, entity.getX()) - rootX;
                double dz = Mth.lerp(tickDelta, entity.zo, entity.getZ()) - rootZ;
                double offsetX = dx * cos - dz * sin;
                double offsetZ = dx * sin + dz * cos;
                double offsetY = Mth.lerp(tickDelta, entity.yo, entity.getY()) - subjectY;
                pose(snapshot, doll, yaw, bodyYaw, fixedPitch);

                EntityRenderState state = extractRenderState(dispatcher.getRenderer(entity), entity, tickDelta);
                states[index] = state;
                offsets[index * 3] = offsetX;
                offsets[index * 3 + 1] = offsetY;
                offsets[index * 3 + 2] = offsetZ;
            }
        } finally {
            for (int i = captured - 1; i >= 0; i--) SNAPSHOTS[i].restore();
            for (int i = 0; i < count; i++) SNAPSHOTS[i].entity = null;
            count = 0;
            drawing = previousDrawing;
        }

        Quaternionf tiltRotation = new Quaternionf().rotationX(-tilt * 20.0F * RADIANS);
        Quaternionf rotation = new Quaternionf().rotationZ((float) Math.PI).mul(tiltRotation);
        Quaternionf camera = tiltRotation.conjugate(new Quaternionf()).rotateY((float) Math.PI);
        float adjustedFeetY = feetY;
        boolean local = root == subject && subject == client.player && client.options.getCameraType().isFirstPerson()
                && !CosmeticsRenderer.isRenderingPreview();
        context.pictureInPicture((pose, scissor) -> {
            boolean bounded = local && pose.m00() == 1 && pose.m11() == 1 && pose.m01() == 0 && pose.m10() == 0
                    && pose.m20() == 0 && pose.m21() == 0;
            int side = bounded ? targetSide(states[0], size) : FULL_FRAME;
            var picture = PaperDollPicture.place(states, offsets, feetX, adjustedFeetY, rotation, camera,
                    size, width, height, side, pose, scissor);
            if (picture.bounds() != null) lastPadding = paddingUnits(side, size);
            return picture;
        });
    }

    /** Factory/extraction hooks are retained; world-only finalization must not scan terrain for a GUI model. */
    static <T extends Entity, S extends EntityRenderState> S extractRenderState(
            net.minecraft.client.renderer.entity.EntityRenderer<? super T, S> renderer, T entity, float tickDelta) {
        S state = renderer.createRenderState();
        renderer.extractRenderState(entity, state, tickDelta);
        state.lightCoords = LightCoordsUtil.FULL_BRIGHT;
        state.shadowPieces.clear();
        state.outlineColor = EntityRenderState.NO_OUTLINE;
        state.nameTag = null;
        state.scoreText = null;
        state.leashStates = null;
        state.passengerOffset = null;
        if (state instanceof AvatarRenderState avatar) {
            avatar.capeFlap = avatar.capeLean = avatar.capeLean2 = 0;
            avatar.shouldApplyFlyingYRot = false;
            avatar.flyingYRot = 0;
        }
        return state;
    }

    static void submit(EntityRenderDispatcher dispatcher, PaperDollPicture picture, CameraRenderState camera,
                       PoseStack poseStack, SubmitNodeCollector collector) {
        EntityRenderState[] entities = picture.entities();
        double[] offsets = picture.offsets();
        boolean previousDrawing = drawing;
        drawing = true;
        try {
            for (int i = 0; i < entities.length; i++) {
                dispatcher.submit(entities[i], camera, offsets[i * 3], offsets[i * 3 + 1], offsets[i * 3 + 2],
                        poseStack, collector);
            }
        } finally {
            drawing = previousDrawing;
        }
    }

    private static void collect(Entity subject, Entity root) {
        count = 0;
        if (root != subject) {
            add(root);
            List<Entity> passengers = root.getPassengers();
            for (int i = 0, n = passengers.size(); i < n && count < MAX_ENTITIES - 1; i++) {
                Entity passenger = passengers.get(i);
                if (passenger != subject) add(passenger);
            }
        }
        add(subject);
    }

    private static void add(Entity entity) {
        if (count < MAX_ENTITIES) SNAPSHOTS[count++].entity = entity;
    }

    private static float facing(Entity entity, float yaw, float bodyYaw) {
        return entity instanceof LivingEntity ? bodyYaw : yaw;
    }

    private static float realFacing(Entity entity, float tickDelta) {
        if (entity instanceof LivingEntity living) {
            return Mth.rotLerp(tickDelta, living.yBodyRotO, living.yBodyRot);
        }
        return Mth.rotLerp(tickDelta, entity.yRotO, entity.getYRot());
    }

    private static void pose(Snapshot snapshot, PaperDoll doll, float yaw, float bodyYaw, float fixedPitch) {
        Entity entity = snapshot.entity;
        boolean pitchLocked = doll.pitchLocked();
        if (entity instanceof AbstractClientPlayer player) {
            ((ClientAvatarStateAccessor) player.avatarState()).phaze$setLastVelocity(Vec3.ZERO);
        }
        if (entity instanceof LivingEntity living) {
            boolean gliding = living.isFallFlying();
            boolean spinning = living.isAutoSpinAttack();
            if (gliding || spinning) entity.setDeltaMovement(Vec3.ZERO);
            pitchLocked |= gliding && doll.lockElytraRotation.isValue()
                    || spinning && doll.lockSpinningRotation.isValue();

            living.yBodyRot = bodyYaw;
            living.yBodyRotO = bodyYaw;
            if (doll.headLocked()) {
                living.yHeadRot = yaw;
                living.yHeadRotO = yaw;
            } else if (doll.headFollowsBody()) {
                living.yHeadRot = yaw + snapshot.headYaw - snapshot.bodyYaw;
                living.yHeadRotO = yaw + snapshot.prevHeadYaw - snapshot.prevBodyYaw;
            } else {
                living.yHeadRot = yaw + snapshot.headYaw - snapshot.yaw;
                living.yHeadRotO = yaw + snapshot.prevHeadYaw - snapshot.prevYaw;
            }
        }
        entity.setYRot(yaw);
        entity.yRotO = yaw;
        if (pitchLocked) {
            entity.setXRot(fixedPitch);
            entity.xRotO = fixedPitch;
        }
    }

    private static final class Snapshot {
        Entity entity;
        float yaw;
        float prevYaw;
        float pitch;
        float prevPitch;
        float bodyYaw;
        float prevBodyYaw;
        float headYaw;
        float prevHeadYaw;
        Vec3 velocity;
        Vec3 lastVelocity;

        void capture() {
            yaw = entity.getYRot();
            prevYaw = entity.yRotO;
            pitch = entity.getXRot();
            prevPitch = entity.xRotO;
            velocity = entity.getDeltaMovement();
            if (entity instanceof LivingEntity living) {
                bodyYaw = living.yBodyRot;
                prevBodyYaw = living.yBodyRotO;
                headYaw = living.yHeadRot;
                prevHeadYaw = living.yHeadRotO;
            }
            lastVelocity = entity instanceof AbstractClientPlayer player
                    ? ((ClientAvatarStateAccessor) player.avatarState()).phaze$getLastVelocity() : null;
        }

        void restore() {
            entity.setYRot(yaw);
            entity.yRotO = prevYaw;
            entity.setXRot(pitch);
            entity.xRotO = prevPitch;
            entity.setDeltaMovement(velocity);
            if (entity instanceof LivingEntity living) {
                living.yBodyRot = bodyYaw;
                living.yBodyRotO = prevBodyYaw;
                living.yHeadRot = headYaw;
                living.yHeadRotO = prevHeadYaw;
            }
            if (entity instanceof AbstractClientPlayer player) {
                ((ClientAvatarStateAccessor) player.avatarState()).phaze$setLastVelocity(lastVelocity);
            }
            velocity = null;
            lastVelocity = null;
        }
    }
}
