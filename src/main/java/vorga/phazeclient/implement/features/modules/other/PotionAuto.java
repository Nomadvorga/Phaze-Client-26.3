package vorga.phazeclient.implement.features.modules.other;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.base.util.ServerUtil;

public final class PotionAuto extends Module {
    private static final PotionAuto INSTANCE = new PotionAuto();
    private static final int REFRESH_THRESHOLD_TICKS = 200;
    private static final long DRINK_TIMEOUT_MS = 4000L;
    private static final long RETRY_DELAY_MS = 250L;
    private static final long USE_RETRY_DELAY_MS = 150L;

    public final SectionSetting generalSection = new SectionSetting("General");
    public final BooleanSetting invisibility = new BooleanSetting("Invisibility", "Auto drink invisibility potions").setValue(true);
    public final BooleanSetting speed = new BooleanSetting("Speed", "Auto drink speed potions").setValue(true);

    private DrinkState drinkState = DrinkState.IDLE;
    private PotionType activePotionType;
    private int originalSelectedSlot = -1;
    private int activeHotbarSlot = -1;
    private int sourceScreenSlot = -1;
    private boolean startedUsingItem;
    private long stateStartMs;
    private long nextAttemptMs;
    private long nextUseAttemptMs;

    private enum DrinkState {
        IDLE, PREPARING, DRINKING
    }

    private enum PotionType {
        INVISIBILITY(MobEffects.INVISIBILITY),
        SPEED(MobEffects.SPEED);

        private final Holder<MobEffect> effect;

        PotionType(Holder<MobEffect> effect) {
            this.effect = effect;
        }
    }

    private record PotionSlot(int screenSlotId, int hotbarIndex, boolean hotbarSlot) {}

    private PotionAuto() {
        super("autopotion", "Auto Potion", ModuleCategory.UTILITIES);
        invisibility.setFullWidth(true);
        speed.setFullWidth(true);
        setup(generalSection, invisibility, speed);
    }

    public static PotionAuto getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Automatically drinks potions when effects expire";
    }

    @Override
    public String getIcon() {
        return "autopotion.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    @Override
    public boolean isServerAllowed() {
        return ServerUtil.isAutoPotionSupported();
    }

    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        
        if (drinkState != DrinkState.IDLE) {
            if (!isEnabled() || !ServerUtil.isAutoPotionSupported() || mc.player == null || mc.level == null || mc.gameMode == null) {
                cancelCurrentDrink();
                return;
            }
            
            if (mc.gui.screen() != null) {
                cancelCurrentDrink();
                return;
            }
            
            tickActiveDrink();
            return;
        }
        
        if (!isEnabled()) {
            return;
        }
        
        if (!ServerUtil.isAutoPotionSupported()) {
            return;
        }
        
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            return;
        }

        if (mc.gui.screen() != null) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now < nextAttemptMs || mc.player.isUsingItem()) {
            return;
        }

        PotionType potionType = findNeededPotionType();
        if (potionType == null) {
            return;
        }

        PotionSlot potionSlot = findPotionSlot(potionType);
        if (potionSlot == null) {
            return;
        }

        startDrinking(potionType, potionSlot, now);
    }
    
    public boolean isDrinking() {
        return drinkState != DrinkState.IDLE;
    }
    
    public int getLockedHotbarSlot() {
        return activeHotbarSlot;
    }

    private void tickActiveDrink() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null) {
            cancelCurrentDrink();
            return;
        }

        lockActiveSlot();

        long now = System.currentTimeMillis();
        if (now - stateStartMs > DRINK_TIMEOUT_MS) {
            cancelCurrentDrink();
            return;
        }

        if (drinkState == DrinkState.PREPARING) {
            ItemStack heldStack = mc.player.getMainHandItem();
            if (!matchesPotion(heldStack, activePotionType)) {
                cancelCurrentDrink();
                return;
            }

            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            mc.options.keyUse.setDown(true);
            drinkState = DrinkState.DRINKING;
            nextUseAttemptMs = now + USE_RETRY_DELAY_MS;
            return;
        }

        mc.options.keyUse.setDown(true);
        if (mc.player.isUsingItem()) {
            startedUsingItem = true;
            return;
        }

        if (startedUsingItem) {
            finishCurrentDrink();
            return;
        }

        if (now >= nextUseAttemptMs) {
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            nextUseAttemptMs = now + USE_RETRY_DELAY_MS;
        }
    }

    private void startDrinking(PotionType potionType, PotionSlot potionSlot, long now) {
        Minecraft mc = Minecraft.getInstance();
        originalSelectedSlot = mc.player.getInventory().getSelectedSlot();
        activeHotbarSlot = potionSlot.hotbarSlot() ? potionSlot.hotbarIndex() : originalSelectedSlot;
        sourceScreenSlot = potionSlot.hotbarSlot() ? -1 : potionSlot.screenSlotId();
        activePotionType = potionType;
        startedUsingItem = false;
        stateStartMs = now;
        nextUseAttemptMs = 0L;

        if (!potionSlot.hotbarSlot()) {
            mc.gameMode.handleContainerInput(
                    mc.player.inventoryMenu.containerId,
                    potionSlot.screenSlotId(),
                    activeHotbarSlot,
                    ContainerInput.SWAP,
                    mc.player
            );
        }

        selectHotbarSlot(activeHotbarSlot);
        drinkState = DrinkState.PREPARING;
    }

    private void finishCurrentDrink() {
        cleanupDrinkState(true);
    }

    private void cancelCurrentDrink() {
        cleanupDrinkState(false);
    }

    private void cleanupDrinkState(boolean completed) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options != null) {
            mc.options.keyUse.setDown(false);
        }

        if (mc.player != null && mc.gameMode != null) {
            if (sourceScreenSlot >= 0 && activeHotbarSlot >= 0 && sourceScreenSlot < mc.player.inventoryMenu.slots.size()) {
                mc.gameMode.handleContainerInput(
                        mc.player.inventoryMenu.containerId,
                        sourceScreenSlot,
                        activeHotbarSlot,
                        ContainerInput.SWAP,
                        mc.player
                );
            }

            if (originalSelectedSlot >= 0) {
                selectHotbarSlot(originalSelectedSlot);
            }
        }

        drinkState = DrinkState.IDLE;
        activePotionType = null;
        originalSelectedSlot = -1;
        activeHotbarSlot = -1;
        sourceScreenSlot = -1;
        startedUsingItem = false;
        stateStartMs = 0L;
        nextUseAttemptMs = 0L;
        nextAttemptMs = System.currentTimeMillis() + (completed ? RETRY_DELAY_MS : RETRY_DELAY_MS * 2L);
    }

    private void lockActiveSlot() {
        Minecraft mc = Minecraft.getInstance();
        if (activeHotbarSlot < 0 || mc.player == null) {
            return;
        }

        if (mc.player.getInventory().getSelectedSlot() != activeHotbarSlot) {
            selectHotbarSlot(activeHotbarSlot);
        }
    }

    private void selectHotbarSlot(int slot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || slot < 0 || slot > 8) {
            return;
        }

        mc.player.getInventory().setSelectedSlot(slot);
        if (mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
        }
    }

    private PotionType findNeededPotionType() {
        if (invisibility.isValue() && needsRefresh(PotionType.INVISIBILITY)) {
            return PotionType.INVISIBILITY;
        }
        if (speed.isValue() && needsRefresh(PotionType.SPEED)) {
            return PotionType.SPEED;
        }
        return null;
    }

    private boolean needsRefresh(PotionType potionType) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }

        MobEffectInstance effectInstance = mc.player.getEffect(potionType.effect);
        if (effectInstance == null) {
            return true;
        }

        return !effectInstance.isInfiniteDuration() && effectInstance.getDuration() <= REFRESH_THRESHOLD_TICKS;
    }

    private PotionSlot findPotionSlot(PotionType potionType) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return null;
        }

        for (int slotId = 36; slotId <= 44; slotId++) {
            if (matchesPotion(mc.player.inventoryMenu.getSlot(slotId).getItem(), potionType)) {
                return new PotionSlot(slotId, slotId - 36, true);
            }
        }

        for (int slotId = 9; slotId <= 35; slotId++) {
            if (matchesPotion(mc.player.inventoryMenu.getSlot(slotId).getItem(), potionType)) {
                return new PotionSlot(slotId, -1, false);
            }
        }

        return null;
    }

    private boolean matchesPotion(ItemStack stack, PotionType potionType) {
        if (stack.isEmpty() || !stack.is(Items.POTION)) {
            return false;
        }

        var potionContents = stack.get(DataComponents.POTION_CONTENTS);
        if (potionContents == null) {
            return false;
        }

        for (MobEffectInstance effectInstance : potionContents.getAllEffects()) {
            if (effectInstance.getEffect().equals(potionType.effect)) {
                return true;
            }
        }

        return false;
    }

    protected void onDisable() {
        cancelCurrentDrink();
    }
}
