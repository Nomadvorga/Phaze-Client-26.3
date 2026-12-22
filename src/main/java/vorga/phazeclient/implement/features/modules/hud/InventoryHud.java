package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;

public final class InventoryHud extends RectHudModule {
    private static final InventoryHud INSTANCE = new InventoryHud();

    public final BooleanSetting drawCounts = new BooleanSetting(
            "Item Counts",
            "Draw the stack count badge on each item"
    ).setValue(true);

    private InventoryHud() {
        super("inventory_hud", "Inventory");
        background.setVisible(() -> false);
        backgroundPreset.setVisible(() -> false);
        colorBrightness.setVisible(() -> false);
        backgroundOpacity.setVisible(() -> false);
        backgroundBlurRadius.setVisible(() -> false);
        textShadow.setVisible(() -> false);
        showBrackets.setVisible(() -> false);
        mainSection.setVisible(() -> false);
        colorSection.setVisible(() -> false);
        settings().remove(otherSection);
        settings().remove(cornerRounding);

        drawCounts.setFullWidth(true);
        setup(drawCounts);
    }

    public static InventoryHud getInstance() {
        return INSTANCE;
    }

    private static final ItemStack[] SNAPSHOT = new ItemStack[27];
    private static final boolean[] OVERLAY_FLAGS = new boolean[27];
    private static int lastSnapshotTick = Integer.MIN_VALUE;

    public static void refreshSnapshotIfStale(Minecraft mc) {
        if (mc == null || mc.player == null) {
            return;
        }
        int tick = mc.gui != null ? mc.gui.hud.getGuiTicks() : 0;
        if (tick == lastSnapshotTick) {
            return;
        }
        lastSnapshotTick = tick;
        LocalPlayer player = mc.player;
        Inventory inv = player.getInventory();
        for (int i = 0; i < 27; i++) {
            ItemStack stack = inv.getNonEquipmentItems().get(9 + i);
            SNAPSHOT[i] = stack;
            OVERLAY_FLAGS[i] = computeOverlayFlag(stack, mc, player);
        }
    }

    public static ItemStack[] getSnapshotStacks() {
        return SNAPSHOT;
    }

    public static boolean[] getSnapshotOverlayFlags() {
        return OVERLAY_FLAGS;
    }

    private static boolean computeOverlayFlag(ItemStack stack, Minecraft mc, LocalPlayer player) {
        if (stack == null || stack.isEmpty()) return false;
        if (stack.getCount() != 1) return true;
        if (stack.isBarVisible()) return true;
        return player.getCooldowns().getCooldownPercent(stack, 0.0F) > 0.0F;
    }

    @Override
    public String getDescription() {
        return "Renders your 27 storage slots or last-seen ender chest on the HUD";
    }

    @Override
    public String getIcon() {
        return "inventory_hud.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

}
