package vorga.phazeclient.implement.features.modules.inventory;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.network.chat.Component;
import net.minecraft.core.Direction;
import net.minecraft.world.Difficulty;
import vorga.phazeclient.base.util.input.KeyCodes;
import com.mojang.blaze3d.platform.InputConstants;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

public final class HotbarSelectionClientTest implements FabricClientGameTest {
    private static int checks;

    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        try (var world = context.worldBuilder().adjustSettings(creator -> {
            creator.setName("Phaze Hotbar Selection Test");
            creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            creator.setDifficulty(Difficulty.PEACEFUL);
        }).create()) {
            context.waitFor(client -> client.player != null && client.level != null);
            context.runOnClient(HotbarSelectionClientTest::checkInWorld);
        }
        System.out.println("Hotbar selection client checks passed: " + checks);
    }

    private static void checkInWorld(Minecraft client) {
        AutoSwap swap = AutoSwap.getInstance();
        ElytraUtility elytra = ElytraUtility.getInstance();
        PickaxeNotifier notifier = PickaxeNotifier.getInstance();
        boolean swapEnabled = swap.isState(), elytraEnabled = elytra.isState(), notifierEnabled = notifier.isState();
        boolean sound = notifier.playSound.isValue();
        int swapKey = swap.keybind.getKey(), elytraKey = elytra.keybind.getKey();
        String pair = swap.swapType.getSelected();
        var inventory = client.player.getInventory();
        List<ItemStack> previous = snapshot(client);
        int previousSlot = inventory.getSelectedSlot();
        try {
            swap.setStateSilent(true);
            elytra.setStateSilent(true);
            swap.keybind.setKey(KeyCodes.KEY_KP_7);
            elytra.keybind.setKey(KeyCodes.KEY_KP_8);
            swap.swapType.setSelected("Sphere -> Totem");
            client.gui.setScreen(null);
            check(swap.isEnabled() && swap.isServerAllowed(), "Auto Swap is testable in singleplayer");
            check(elytra.isEnabled() && elytra.isServerAllowed(), "Elytra selection is testable in singleplayer");

            inventory.clearContent();
            inventory.setItem(0, named(Items.PLAYER_HEAD.getDefaultInstance(), "Сфера теста"));
            inventory.setItem(4, new ItemStack(Items.TOTEM_OF_UNDYING));
            inventory.setItem(20, new ItemStack(Items.TOTEM_OF_UNDYING));
            inventory.setItem(40, new ItemStack(Items.SHIELD));
            inventory.setSelectedSlot(0);
            List<ItemStack> contents = snapshot(client);
            key(client, KeyCodes.KEY_KP_7, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 4, "Manual Auto Swap key selects the existing hotbar totem");
            unchanged(client, contents);
            check(client.gui.screen() == null && !client.player.isUsingItem(), "No screen or item use starts");
            key(client, KeyCodes.KEY_KP_7, KeyCodes.REPEAT);
            key(client, KeyCodes.KEY_KP_7, KeyCodes.RELEASE);
            check(inventory.getSelectedSlot() == 4, "Held/released Auto Swap keys cannot cycle slots");
            key(client, KeyCodes.KEY_KP_7, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 0, "The reverse selection uses the held item, not the offhand");
            inventory.setItem(4, ItemStack.EMPTY);
            contents = snapshot(client);
            key(client, KeyCodes.KEY_KP_7, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 0, "An inventory-only totem is ignored");
            unchanged(client, contents);
            inventory.setItem(4, new ItemStack(Items.TOTEM_OF_UNDYING));
            client.gui.setScreen(new InventoryScreen(client.player));
            key(client, KeyCodes.KEY_KP_7, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 0, "Auto Swap cannot select while a GUI is open");
            client.gui.setScreen(null);
            swap.setStateSilent(false);
            key(client, KeyCodes.KEY_KP_7, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 0, "Disabled Auto Swap does nothing");
            swap.setStateSilent(true);
            swap.swapType.setSelected("Sphere -> Sphere");
            inventory.setItem(8, named(Items.PLAYER_HEAD.getDefaultInstance(), "Сфера другая"));
            key(client, KeyCodes.KEY_KP_7, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 8, "Same-kind pairs select another hotbar slot");
            key(client, KeyCodes.KEY_KP_7, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 0, "Hotbar selection wraps without touching inventory slots");

            inventory.clearContent();
            inventory.setItem(0, new ItemStack(Items.ELYTRA));
            inventory.setItem(8, new ItemStack(Items.DIAMOND_CHESTPLATE));
            inventory.setItem(20, new ItemStack(Items.NETHERITE_CHESTPLATE));
            inventory.setItem(38, new ItemStack(Items.IRON_CHESTPLATE));
            inventory.setItem(40, new ItemStack(Items.TOTEM_OF_UNDYING));
            inventory.setSelectedSlot(0);
            contents = snapshot(client);
            key(client, KeyCodes.KEY_KP_8, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 8, "Elytra key selects a hotbar chestplate without equipping it");
            unchanged(client, contents);
            key(client, KeyCodes.KEY_KP_8, KeyCodes.REPEAT);
            key(client, KeyCodes.KEY_KP_8, KeyCodes.RELEASE);
            check(inventory.getSelectedSlot() == 8, "Held/released elytra keys cannot cycle slots");
            key(client, KeyCodes.KEY_KP_8, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 0, "Elytra selection returns to the existing hotbar elytra");
            inventory.setItem(8, ItemStack.EMPTY);
            contents = snapshot(client);
            key(client, KeyCodes.KEY_KP_8, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 0, "Inventory and equipped chestplates are ignored");
            unchanged(client, contents);
            inventory.setItem(8, new ItemStack(Items.DIAMOND_CHESTPLATE));
            client.gui.setScreen(new InventoryScreen(client.player));
            key(client, KeyCodes.KEY_KP_8, KeyCodes.PRESS);
            check(inventory.getSelectedSlot() == 0, "Elytra selection cannot run while a GUI is open");
            client.gui.setScreen(null);

            notifier.setStateSilent(true);
            notifier.playSound.setValue(false);
            check(notifier.settings().stream().noneMatch(setting -> setting.getName().equals("Auto Switch")
                    || setting.getName().equals("Swap Slot")), "Removed ToolSave settings cannot be re-enabled");
            ItemStack pickaxe = new ItemStack(Items.WOODEN_PICKAXE);
            pickaxe.setDamageValue(pickaxe.getMaxDamage() - 1);
            inventory.setItem(0, pickaxe);
            inventory.setItem(1, new ItemStack(Items.DIAMOND_PICKAXE));
            inventory.setSelectedSlot(0);
            contents = snapshot(client);
            notifier.onAttackBlock();
            notifier.onAttackBlock();
            check(inventory.getSelectedSlot() == 0 && inventory.getItem(0).getDamageValue() == pickaxe.getMaxDamage() - 1,
                    "Low durability only warns without switching, repairing or moving the tool");
            unchanged(client, contents);
            var position = client.player.blockPosition().offset(0, 0, 2);
            var oldBlock = client.level.getBlockState(position);
            try {
                client.level.setBlock(position, Blocks.STONE.defaultBlockState(),3);
                check(client.gameMode.startDestroyBlock(position, Direction.UP), "A low-durability pickaxe does not block mining");
                check(client.level.getBlockState(position).isAir(), "The normal creative mining action completes");
                check(inventory.getSelectedSlot() == 0, "The mining hook does not switch to the spare tool");
            } finally {
                client.level.setBlock(position, oldBlock,3);
            }
        } finally {
            client.gui.setScreen(null);
            for (int slot = 0; slot < previous.size(); slot++) inventory.setItem(slot, previous.get(slot));
            inventory.setSelectedSlot(previousSlot);
            swap.swapType.setSelected(pair);
            swap.keybind.setKey(swapKey);
            elytra.keybind.setKey(elytraKey);
            swap.setStateSilent(swapEnabled);
            elytra.setStateSilent(elytraEnabled);
            notifier.playSound.setValue(sound);
            notifier.setStateSilent(notifierEnabled);
        }
    }

    private static ItemStack named(ItemStack stack, String name) {
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static List<ItemStack> snapshot(Minecraft client) {
        List<ItemStack> result = new ArrayList<>();
        for (int slot = 0; slot < client.player.getInventory().getContainerSize(); slot++)
            result.add(client.player.getInventory().getItem(slot).copy());
        return result;
    }

    private static void unchanged(Minecraft client, List<ItemStack> expected) {
        var inventory = client.player.getInventory();
        check(inventory.getContainerSize() == expected.size(), "Inventory size stays unchanged");
        for (int slot = 0; slot < expected.size(); slot++) {
            ItemStack actual = inventory.getItem(slot), before = expected.get(slot);
            check(actual.getCount() == before.getCount() && ItemStack.isSameItemSameComponents(actual, before),
                    "Stack " + slot + " stays unchanged, including armor and offhand");
        }
    }

    private static void key(Minecraft client, int key, int action) {
        try {
            Method method = client.keyboardHandler.getClass().getDeclaredMethod("keyPress", long.class, int.class, KeyEvent.class);
            method.setAccessible(true);
            method.invoke(client.keyboardHandler, client.getWindow().handle(), action == KeyCodes.REPEAT ? InputConstants.REPEAT : action, new KeyEvent(KeyCodes.toScancode(key), 0, 0));
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("Cannot exercise the real keyboard handler", exception);
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
