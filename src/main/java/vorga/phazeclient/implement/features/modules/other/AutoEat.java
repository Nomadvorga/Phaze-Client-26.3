package vorga.phazeclient.implement.features.modules.other;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;

public final class AutoEat extends Module {
    private static final AutoEat INSTANCE = new AutoEat();
    private static final long FEED_COMMAND_COOLDOWN_MS = 2000L;
    private static final long USE_RETRY_DELAY_MS = 250L;
    private static final long EAT_TIMEOUT_MS = 10000L;
    private static final long NEXT_BITE_DELAY_MS = 500L;

    public final SectionSetting generalSection = new SectionSetting("General");
    public final BooleanSetting useCommand = new BooleanSetting(
            "Use /feed Command",
            "Send the /feed chat command instead of eating physical food (server-side support required)"
    ).setValue(false);
    public final ValueSetting hungerThreshold = new ValueSetting(
            "Hunger Threshold",
            "Auto-eat when the food bar drops to this value (out of 20)"
    ).range(1, 19).setValue(17);

    private boolean eating;
    private boolean startedUsingItem;
    private Inventory activeInventory;
    private int activeHotbarSlot = -1;
    private int sourceScreenSlot = -1;
    private Item foodItem;
    private int foodCountBefore;
    private int hungerBefore;
    private long eatStartedMs;
    private long nextUseAttemptMs;
    private long nextBiteMs;
    private long lastCommandMs;

    private AutoEat() {
        super("auto_eat", "Auto Eat", ModuleCategory.UTILITIES);
        useCommand.setFullWidth(true);
        hungerThreshold.setFullWidth(true);
        setup(generalSection, useCommand, hungerThreshold);

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    public static AutoEat getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Automatically eats food (or runs /feed) when hunger drops below the threshold";
    }

    @Override
    public String getIcon() {
        return "auto_eat.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    public boolean isAutoEating() {
        return isEnabled() && eating;
    }

    @Override
    public void deactivate() {
        if (eating) {
            finishEating(Minecraft.getInstance(), true);
        }
    }

    private void tick(Minecraft mc) {
        if (activeInventory != null && !eating) {
            restoreItems(mc);
            if (activeInventory != null) {
                return;
            }
        }
        if (!isEnabled() || mc == null || mc.player == null || mc.gameMode == null) {
            if (eating) {
                finishEating(mc, true);
            }
            return;
        }

        // Screens block new bites and commands, but an active bite can finish.
        boolean screenOpen = mc.gui.screen() != null;

        int hunger = mc.player.getFoodData().getFoodLevel();
        int threshold = hungerThreshold.getInt();

        if (useCommand.isValue()) {
            if (eating) {
                finishEating(mc, true);
            }
            if (screenOpen) {
                return;
            }
            if (hunger <= threshold && mc.getConnection() != null) {
                long now = System.currentTimeMillis();
                if (now - lastCommandMs >= FEED_COMMAND_COOLDOWN_MS) {
                    mc.getConnection().sendCommand("feed");
                    lastCommandMs = now;
                }
            }
            return;
        }

        if (eating) {
            tickEating(mc, hunger);
        } else if (!screenOpen && hunger <= threshold && System.currentTimeMillis() >= nextBiteMs) {
            startEating(mc, hunger);
        }
    }

    private void startEating(Minecraft mc, int hunger) {
        Inventory inventory = mc.player.getInventory();
        int selected = inventory.getSelectedSlot();
        if (selected < 0 || selected > 8 || mc.player.containerMenu != mc.player.inventoryMenu) {
            return;
        }
        int foodSlot = findFoodInInventory(inventory, selected);
        if (foodSlot < 0) {
            return;
        }
        activeInventory = inventory;
        activeHotbarSlot = selected;
        if (foodSlot != selected) {
            sourceScreenSlot = foodSlot < 9 ? 36 + foodSlot : foodSlot;
            swapItems(mc);
        }
        ItemStack held = inventory.getItem(selected);
        if (!isFood(held)) {
            swapItems(mc);
            resetState();
            return;
        }
        foodItem = held.getItem();
        foodCountBefore = held.getCount();
        hungerBefore = hunger;
        eatStartedMs = System.currentTimeMillis();
        nextUseAttemptMs = eatStartedMs + 50L;
        eating = true;
    }

    private void tickEating(Minecraft mc, int hunger) {
        long now = System.currentTimeMillis();
        Inventory inventory = mc.player.getInventory();
        if (inventory != activeInventory || inventory.getSelectedSlot() != activeHotbarSlot) {
            finishEating(mc, true);
            return;
        }
        ItemStack held = inventory.getItem(activeHotbarSlot);
        if (hunger > hungerBefore || held.isEmpty() || held.getItem() != foodItem
                || held.getCount() < foodCountBefore) {
            finishEating(mc, false);
            return;
        }
        if (!isFood(held) || now - eatStartedMs >= EAT_TIMEOUT_MS) {
            finishEating(mc, true);
            return;
        }

        mc.options.keyUse.setDown(true);
        if (mc.player.isUsingItem()) {
            startedUsingItem = true;
        } else if (startedUsingItem) {
            startedUsingItem = false;
            nextUseAttemptMs = now + USE_RETRY_DELAY_MS;
        } else if (now >= nextUseAttemptMs) {
            InteractionResult result = mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            startedUsingItem = result.consumesAction() && mc.player.isUsingItem();
            nextUseAttemptMs = now + USE_RETRY_DELAY_MS;
        }
    }

    private void swapItems(Minecraft mc) {
        if (sourceScreenSlot < 0 || sourceScreenSlot >= mc.player.inventoryMenu.slots.size()
                || mc.player.containerMenu != mc.player.inventoryMenu) {
            return;
        }
        mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId, sourceScreenSlot,
                activeHotbarSlot, ContainerInput.SWAP, mc.player);
    }

    private int findFoodInInventory(Inventory inventory, int selected) {
        if (isFood(inventory.getItem(selected))) {
            return selected;
        }
        for (int i = 0; i < 36; i++) {
            if (i != selected && isFood(inventory.getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    private boolean isFood(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        return stack.has(DataComponents.FOOD);
    }

    private void finishEating(Minecraft mc, boolean cancelled) {
        // Allow explicit cancellation through ClientPlayerInteractionManagerMixin.
        eating = false;
        if (mc != null && mc.options != null) {
            mc.options.keyUse.setDown(false);
        }
        if (cancelled && mc != null && mc.player != null && mc.gameMode != null
                && mc.player.getInventory() == activeInventory && mc.player.isUsingItem()) {
            mc.gameMode.releaseUsingItem(mc.player);
        }
        restoreItems(mc);
        nextBiteMs = System.currentTimeMillis() + NEXT_BITE_DELAY_MS;
    }

    private void restoreItems(Minecraft mc) {
        if (sourceScreenSlot >= 0 && mc != null && mc.player != null && mc.player.getInventory() == activeInventory) {
            // Player menu slot IDs are invalid in a chest or other container.
            if (mc.gameMode == null || mc.player.containerMenu != mc.player.inventoryMenu) {
                return;
            }
            swapItems(mc);
        }
        resetState();
    }

    private void resetState() {
        activeInventory = null;
        startedUsingItem = false;
        activeHotbarSlot = -1;
        sourceScreenSlot = -1;
        foodItem = null;
    }
}
