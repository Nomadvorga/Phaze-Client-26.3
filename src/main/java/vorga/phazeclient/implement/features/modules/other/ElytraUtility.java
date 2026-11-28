package vorga.phazeclient.implement.features.modules.other;

import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BindSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.base.util.ServerUtil;

import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.Equippable;

/**
 * Quick-swap chestplate <-> elytra utility. Triggered by a dedicated keybind
 * (default R). Restricted to the supported FunTime-family servers and singleplayer.
 */
public final class ElytraUtility extends Module {
    private static final ElytraUtility INSTANCE = new ElytraUtility();
    private static final int CHEST_SLOT_ID = 6;
    private static final long SWAP_DELAY_MS = 120L;
    private static final long DEBOUNCE_MS = 200L;

    public final SectionSetting generalSection = new SectionSetting("General");
    public final BindSetting keybind = new BindSetting("Keybind", "Key to swap elytra/chestplate")
            .setKey(KeyCodes.KEY_R);

    private boolean swapping;
    private long lastActionMs;

    private ElytraUtility() {
        // Internal id stays as "elytrautility" so existing user configs that
        // reference the module by id continue to load without migration.
        super("elytrautility", "Elytra Swap", ModuleCategory.UTILITIES);
        keybind.setFullWidth(true);
        setup(generalSection, keybind);
    }

    public static ElytraUtility getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Swap chestplate and elytra with a single keybind";
    }

    @Override
    public String getIcon() {
        return "elytrautility.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    @Override
    public boolean isCanBind() {
        return false;
    }

    @Override
    public boolean isServerAllowed() {
        return ServerUtil.isElytraUtilitySupported();
    }

    /**
     * Called by the keyboard mixin when a key is pressed/released.
     */
    public void onBindStateChanged(int code, int action) {
        if (!isEnabled() || action != KeyCodes.PRESS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        // Allow ElytraSwap inside Creative inventory. For all other
        // screens keep the old guard to avoid accidental swaps in UI.
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof CreativeModeInventoryScreen)) {
            return;
        }
        if (!ServerUtil.isElytraUtilitySupported()) {
            return;
        }
        if (keybind.getKey() == KeyCodes.KEY_UNKNOWN || code != keybind.getKey()) {
            return;
        }
        beginInventorySwap();
    }

    private void beginInventorySwap() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null) {
            return;
        }

        long now = System.currentTimeMillis();
        if (swapping || now - lastActionMs < DEBOUNCE_MS) {
            return;
        }

        ItemStack chestStack = mc.player.inventoryMenu.getSlot(CHEST_SLOT_ID).getItem();
        boolean elytraEquipped = chestStack.is(Items.ELYTRA);
        int sourceSlotId = elytraEquipped ? findChestplateSlotId() : findElytraSlotId();
        if (sourceSlotId == -1) {
            return;
        }

        swapping = true;
        lastActionMs = now;
        mc.gui.setScreen(new InventoryScreen(mc.player));

        Thread worker = new Thread(() -> {
            try {
                Thread.sleep(SWAP_DELAY_MS);
                mc.execute(() -> {
                    phaze$ensureCreativeInventoryTab();
                    performSwap(sourceSlotId);
                });
                Thread.sleep(SWAP_DELAY_MS + 60L);
                mc.execute(this::finishSwap);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                mc.execute(this::finishSwap);
            }
        }, "PhazeClient-ElytraSwap");
        worker.setDaemon(true);
        worker.start();
    }

    private void phaze$ensureCreativeInventoryTab() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || !mc.player.isCreative()) {
            return;
        }
        if (mc.gui.screen() instanceof CreativeModeInventoryScreen creativeScreen) {
            try {
                CreativeModeTab inventoryGroup = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(CreativeModeTabs.INVENTORY);
                if (inventoryGroup == null) {
                    return;
                }
                for (Method method : creativeScreen.getClass().getDeclaredMethods()) {
                    if (method.getParameterCount() == 1 && method.getReturnType() == Void.TYPE) {
                        Class<?> param = method.getParameterTypes()[0];
                        if (param.isInstance(inventoryGroup)) {
                            method.setAccessible(true);
                            method.invoke(creativeScreen, inventoryGroup);
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {
                // Fail-safe: if mappings/mods change this method, we still
                // continue with swap attempt instead of hard-failing.
            }
        }
    }

    private void performSwap(int sourceSlotId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null) {
            return;
        }
        if (sourceSlotId < 0 || sourceSlotId >= mc.player.inventoryMenu.slots.size()) {
            return;
        }
        int syncId = mc.player.inventoryMenu.containerId;
        mc.gameMode.handleContainerInput(syncId, sourceSlotId, 0, ContainerInput.PICKUP, mc.player);
        mc.gameMode.handleContainerInput(syncId, CHEST_SLOT_ID, 0, ContainerInput.PICKUP, mc.player);
        mc.gameMode.handleContainerInput(syncId, sourceSlotId, 0, ContainerInput.PICKUP, mc.player);
    }

    private void finishSwap() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.closeContainer();
        }
        mc.gui.setScreen(null);
        swapping = false;
    }

    private int findElytraSlotId() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return -1;
        for (int slotId = 9; slotId <= 44; slotId++) {
            if (mc.player.inventoryMenu.getSlot(slotId).getItem().is(Items.ELYTRA)) {
                return slotId;
            }
        }
        return -1;
    }

    private int findChestplateSlotId() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return -1;
        for (int slotId = 9; slotId <= 44; slotId++) {
            ItemStack stack = mc.player.inventoryMenu.getSlot(slotId).getItem();
            Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
            if (equippable != null && equippable.slot() == EquipmentSlot.CHEST && !stack.is(Items.ELYTRA)) {
                return slotId;
            }
        }
        return -1;
    }
}
