package vorga.phazeclient.implement.features.modules.other;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;

public final class ItemPickupLogger extends Module {
    private static final ItemPickupLogger INSTANCE = new ItemPickupLogger();

    public final SectionSetting filterSection = new SectionSetting("Filter");
    public final BooleanSetting onlyRare = new BooleanSetting(
            "Only Rare",
            "Log only items that are not COMMON rarity (uncommon/rare/epic)"
    ).setValue(false);

    private ItemPickupLogger() {
        super("item_pickup_logger", "Item Pickup Logger", ModuleCategory.UTILITIES);
        onlyRare.setFullWidth(true);
        setup(filterSection, onlyRare);
    }

    public static ItemPickupLogger getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Logs every picked-up item to the chat";
    }

    @Override
    public String getIcon() {
        return "item_pickup_logger.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    /**
     * Posts a client-side chat message describing the pickup. Called from the
     * mixin on {@code ClientPlayNetworkHandler.onItemPickupAnimation} after it
     * has confirmed the local player is the collector.
     */
    public void onPickup(ItemStack stack, int amount) {
        if (!isEnabled() || stack == null || stack.isEmpty()) {
            return;
        }

        if (onlyRare.isValue()) {
            Rarity rarity = stack.getRarity();
            if (rarity == null || rarity == Rarity.COMMON) {
                return;
            }
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gui == null) {
            return;
        }

        MutableComponent itemName = stack.getHoverName().copy();
        Component message = Component.literal("[Pickup] ")
                .withStyle(ChatFormatting.GOLD)
                .append(itemName)
                .append(Component.literal(" x" + amount).withStyle(ChatFormatting.GRAY));
        mc.gui.hud.getChat().addClientSystemMessage(message);
    }
}
