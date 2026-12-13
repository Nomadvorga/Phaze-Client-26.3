package vorga.phazeclient.implement.features.modules.other;

import vorga.phazeclient.base.util.PhazeAnnouncements;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.network.chat.Component;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BindSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.base.util.ServerUtil;

/** Manual hotbar selection only; this module never equips or moves armor. */
public final class ElytraUtility extends Module {
    private static final ElytraUtility INSTANCE = new ElytraUtility();
    private static final int HOTBAR_SIZE = 9;

    public final SectionSetting generalSection = new SectionSetting("General");
    public final BindSetting keybind = new BindSetting("Keybind", "Key to select elytra/chestplate in the hotbar")
            .setKey(KeyCodes.KEY_R);

    private ElytraUtility() {
        super("elytrautility", "Elytra Swap", ModuleCategory.UTILITIES);
        keybind.setFullWidth(true);
        setup(generalSection, keybind);
    }

    public static ElytraUtility getInstance() { return INSTANCE; }
    @Override public String getDescription() {
        return "Select elytra or a chestplate in the hotbar on key press; does not equip items";
    }
    @Override public String getIcon() { return "elytrautility.png"; }
    @Override public float getIconSize() { return 21.0F; }
    @Override public boolean isCanBind() { return false; }
    @Override public boolean isServerAllowed() { return ServerUtil.isElytraUtilitySupported(); }

    public void onBindStateChanged(int code, int action) {
        if (!isEnabled() || action != KeyCodes.PRESS || keybind.getKey() == KeyCodes.KEY_UNKNOWN
                || code != keybind.getKey() || !isServerAllowed()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || mc.gui.screen() != null) return;
        int selected = mc.player.getInventory().getSelectedSlot();
        ItemStack held = mc.player.getInventory().getItem(selected);
        boolean wantElytra = !held.is(Items.ELYTRA);
        int target = findHotbarSlot(mc, selected, wantElytra);
        if (target < 0 && !held.is(Items.ELYTRA) && !isChestplate(held)) {
            target = findHotbarSlot(mc, selected, false);
        }
        if (target >= 0) {
            mc.player.getInventory().setSelectedSlot(target);
        } else {
            mc.player.sendOverlayMessage(PhazeAnnouncements.systemMessage(Component.literal(Lang.t("alert.required_hotbar_item"))));
        }
    }

    private static int findHotbarSlot(Minecraft mc, int selected, boolean elytra) {
        for (int offset = 1; offset < HOTBAR_SIZE; offset++) {
            int slot = (selected + offset) % HOTBAR_SIZE;
            ItemStack stack = mc.player.getInventory().getItem(slot);
            if (elytra ? stack.is(Items.ELYTRA) : isChestplate(stack)) return slot;
        }
        return -1;
    }

    private static boolean isChestplate(ItemStack stack) {
        if (stack.isEmpty() || stack.is(Items.ELYTRA)) return false;
        Equippable component = stack.get(DataComponents.EQUIPPABLE);
        return component != null && component.slot() == EquipmentSlot.CHEST;
    }
}
