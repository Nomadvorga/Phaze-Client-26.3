package vorga.phazeclient.base.util;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;

/** Localized message bodies; PhazeAnnouncements retains sole ownership of the branded prefix. */
public final class RuntimeMessages {
    private RuntimeMessages() { }

    public static MutableComponent armor(ItemStack stack, EquipmentSlot slot, boolean broken) {
        if (stack != null && stack.isEmpty()) stack = null;
        String agreement = armorAgreement(stack, slot);
        Component item = stack != null ? Lang.itemName(stack) : Component.literal(Lang.t(switch (slot) {
            case HEAD -> "alert.armor.helmet";
            case CHEST -> "alert.armor.chestplate";
            case LEGS -> "alert.armor.leggings";
            case FEET -> "alert.armor.boots";
            default -> "alert.armor.generic";
        }));
        return Component.empty().withStyle(broken ? ChatFormatting.RED : ChatFormatting.WHITE)
                .append(item)
                .append(Component.literal(Lang.t("alert.armor." + (broken ? "broken" : "low") + agreement)));
    }

    public static MutableComponent pickaxeLow(ItemStack stack, int remaining) {
        return Component.empty().withStyle(ChatFormatting.RED)
                .append(Lang.itemName(stack))
                .append(Component.literal(Lang.t("alert.pickaxe.low")))
                .append(Component.literal(Lang.t("alert.pickaxe.remaining").replace("%d", Integer.toString(remaining)))
                        .withStyle(ChatFormatting.GOLD));
    }

    private static String armorAgreement(ItemStack stack, EquipmentSlot slot) {
        if (slot == EquipmentSlot.LEGS || slot == EquipmentSlot.FEET || stack != null && stack.is(Items.ELYTRA)) {
            return "_plural";
        }
        if (stack != null && (stack.is(Items.LEATHER_CHESTPLATE) || stack.is(Items.CHAINMAIL_CHESTPLATE))
                || slot != EquipmentSlot.HEAD && slot != EquipmentSlot.CHEST) {
            return "_feminine";
        }
        return "";
    }

    public static MutableComponent pickup(ItemStack stack, int amount) {
        return Component.literal(Lang.t("alert.pickup")).withStyle(ChatFormatting.GRAY)
                .append(Lang.itemName(stack))
                .append(Component.literal(" x" + amount).withStyle(ChatFormatting.GRAY));
    }
}
