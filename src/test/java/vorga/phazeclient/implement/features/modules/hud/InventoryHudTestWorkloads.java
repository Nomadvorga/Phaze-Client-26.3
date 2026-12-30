package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.HolderLookup;

public final class InventoryHudTestWorkloads {
    public static final int MAIN_SLOTS = 36;
    public static final int HUD_ITEMS = 27;
    public static final int FULL_MODEL_GROUPS = 9;

    private InventoryHudTestWorkloads() {}

    public static void emptyMain(Inventory inventory) {
        for (int slot = 0; slot < MAIN_SLOTS; slot++) inventory.setItem(slot, ItemStack.EMPTY);
    }

    public static void fullMain(Inventory inventory, HolderLookup.Provider registries) {
        ItemStack[] row = {
                new ItemStack(Items.STONE, 64),
                new ItemStack(Items.OAK_PLANKS, 32),
                new ItemStack(Items.DIAMOND, 16),
                new ItemStack(Items.GOLDEN_APPLE, 8),
                new ItemStack(Items.DIAMOND_SWORD),
                new ItemStack(Items.DIAMOND_PICKAXE),
                new ItemStack(Items.SHIELD),
                new ItemStack(Items.CLOCK),
                new ItemStack(Items.COMPASS)
        };
        var enchantments = registries.lookupOrThrow(Registries.ENCHANTMENT);
        row[4].setDamageValue(87);
        row[4].enchant(enchantments.getOrThrow(Enchantments.SHARPNESS), 3);
        row[5].setDamageValue(240);
        row[5].enchant(enchantments.getOrThrow(Enchantments.EFFICIENCY), 4);
        row[5].enchant(enchantments.getOrThrow(Enchantments.UNBREAKING), 3);
        row[6].setDamageValue(60);
        for (int slot = 0; slot < MAIN_SLOTS; slot++) inventory.setItem(slot, row[slot % row.length].copy());
    }
}
