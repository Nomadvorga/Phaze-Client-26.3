package vorga.phazeclient.implement.cosmetics;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;

public final class CosmeticPlayerPreviewInputs {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final PlayerModelPart[] PARTS = PlayerModelPart.values();
    private final ItemStack[] equipment = new ItemStack[SLOTS.length];
    private long equipmentRevision;
    private final CosmeticPreviewOutfit outfit = new CosmeticPreviewOutfit();

    public CosmeticPlayerPreviewInputs() { Arrays.fill(equipment, ItemStack.EMPTY); }

    public void clear() {
        Arrays.fill(equipment, ItemStack.EMPTY);
        outfit.clear();
    }

    public Content content(LocalPlayer player, String selection, float yaw, boolean hideEquipped) {
        boolean changed = false;
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack stack = player.getItemBySlot(SLOTS[i]);
            if (!ItemStack.matches(equipment[i], stack)) {
                equipment[i] = stack.copy();
                changed = true;
            }
        }
        if (changed) equipmentRevision++;
        int parts = 0;
        for (PlayerModelPart part : PARTS) if (player.isModelPartShown(part)) parts |= part.getMask();
        CosmeticsState cosmetics = CosmeticsState.getInstance();
        Object asset = CosmeticsRenderer.previewOutfit(outfit, selection, hideEquipped);
        return new Content(player, player.level(), player.getSkin(), selection, yaw, asset,
                CosmeticPreviewResources.revision(), equipmentRevision, parts, player.getMainArm(), player.getPose(),
                player.getScale(), player.isSpectator(), player.isInvisible(), player.isCrouching(),
                player.isFallFlying(), player.isSwimming(), player.getVehicle(), player.isUsingItem(), player.getUsedItemHand(),
                player.hurtTime > 0, player.isFullyFrozen(), player.isAutoSpinAttack(), player.isOnFire(), player.getArrowCount(),
                player.getStingerCount(), player.getParrotVariantOnShoulder(true), player.getParrotVariantOnShoulder(false),
                player.showExtraEars(), cosmetics.isWingEquipped(), 1f, cosmetics.getPetFollowIntensity());
    }

    public Animation animation(LocalPlayer player, AvatarRenderState captured, String selection,
                               float pixelsPerUnit, long now, Object capeFrame) {
        boolean active = player.isSwinging() || player.isUsingItem() || player.walkAnimation.isMoving()
                || player.deathTime > 0 || player.isFallFlying() || player.isAutoSpinAttack() || player.isFullyFrozen() || player.isOnFire()
                || player.getParrotVariantOnShoulder(true) != null || player.getParrotVariantOnShoulder(false) != null
                || captured != null && (captured.leftHandItemState.isAnimated() || captured.rightHandItemState.isAnimated()
                || captured.headItem.isAnimated() || captured.heldOnHead.isAnimated());
        for (ItemStack stack : equipment) active |= stack.hasFoil();
        float age = player.tickCount + 1.0F;
        CosmeticPreviewFrame.Motion motion = CosmeticPreviewFrame.motion(age, CosmeticsRenderer.previewSeconds(now),
                pixelsPerUnit, 1f, CosmeticsState.isWing(selection),
                CosmeticsState.isPet(selection), active ? now / (1_000_000_000L / 60L) : 0, capeFrame);
        return new Animation(motion, angle(player.yBodyRot, pixelsPerUnit), angle(player.yHeadRot, pixelsPerUnit),
                angle(player.getXRot(), pixelsPerUnit), player.getSwimAmount(1.0F));
    }

    private static int angle(float degrees, float pixelsPerUnit) {
        return Math.round(degrees * (float) Math.PI / 180 * Math.max(1, pixelsPerUnit) * 8);
    }

    public record Content(Object player, Object world, Object skin, String selection, float yaw, Object asset,
                          long resources, long equipment, int parts, Object mainArm, Object pose, float scale,
                          boolean spectator, boolean invisible, boolean sneaking, boolean gliding, boolean swimming,
                          Object vehicle, boolean usingItem, Object activeHand, boolean hurt, boolean frozen,
                          boolean riptide, boolean onFire, int arrows, int stingers, Object leftParrot, Object rightParrot,
                          boolean extraEars, boolean hideElytra, float wingMotion, float petFollow) { }

    public record Animation(CosmeticPreviewFrame.Motion motion, int bodyYaw, int headYaw, int pitch, float leaning) { }
}
