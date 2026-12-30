package vorga.phazeclient.base.util;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;

public final class RuntimeMessages {
    private RuntimeMessages() { }

    public static MutableComponent armor(ClientItemNames.Name name, EquipmentSlot slot, boolean broken) {
        String agreement = armorAgreement(name, slot);
        Component item = name != null ? name.text() : Component.literal(Lang.t(switch (slot) {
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
                .append(ClientItemNames.displayName(stack))
                .append(Component.literal(Lang.t("alert.pickaxe.low")))
                .append(Component.literal(Lang.t("alert.pickaxe.remaining").replace("%d", Integer.toString(remaining)))
                        .withStyle(ChatFormatting.GOLD));
    }

    private static String armorAgreement(ClientItemNames.Name name, EquipmentSlot slot) {
        if (slot == EquipmentSlot.LEGS || slot == EquipmentSlot.FEET || name != null && name.isOf(Items.ELYTRA)) {
            return "_plural";
        }
        if (name != null && (name.isOf(Items.LEATHER_CHESTPLATE) || name.isOf(Items.CHAINMAIL_CHESTPLATE))
                || slot != EquipmentSlot.HEAD && slot != EquipmentSlot.CHEST) {
            return "_feminine";
        }
        return "";
    }

    public static MutableComponent pickup(ClientItemNames.Name name, int amount) {
        return Component.literal(Lang.t("alert.pickup")).withStyle(ChatFormatting.GRAY)
                .append(name.text())
                .append(Component.literal(" x" + amount).withStyle(ChatFormatting.GRAY));
    }
}
