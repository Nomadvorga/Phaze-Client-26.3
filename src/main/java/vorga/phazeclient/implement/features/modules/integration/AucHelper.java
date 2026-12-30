package vorga.phazeclient.implement.features.modules.integration;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BindSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.base.util.Lang;

public final class AucHelper extends Module {
    private static final AucHelper INSTANCE = new AucHelper();
    public final SectionSetting generalSection = new SectionSetting("General");
    public final BindSetting keybind = new BindSetting("Bind", "Key that triggers /ah search for the item in your main hand");
    private AucHelper() {
        super("auc_helper", "Auc Helper", ModuleCategory.UTILITIES);
        keybind.setFullWidth(true);
        setup(generalSection, keybind);
    }
    public static AucHelper getInstance() {
        return INSTANCE;
    }
    @Override
    public String getDescription() {
        return "Sends /ah search <item in main hand> when the bind is pressed";
    }
    @Override
    public String getIcon() {
        return "auc_helper.png";
    }
    @Override
    public float getIconSize() {
        return 21.0F;
    }
    @Override
    public boolean isCanBind() {
        return false;
    }
    public void onBindPressed(int key, int action) {
        if (!isEnabled()) {
            return;
        }
        if (action != KeyCodes.PRESS) {
            return;
        }
        int bound = keybind.getKey();
        if (bound == KeyCodes.KEY_UNKNOWN || bound != key) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.getConnection() == null) {
            return;
        }
        if (mc.gui.screen() != null) {
            return;
        }
        ItemStack stack = mc.player.getMainHandItem();
        if (stack == null || stack.isEmpty()) {
            mc.gui.hud.setOverlayMessage(Component.literal("[Auc Helper] ")
                    .append(Component.literal(Lang.t("alert.auction.hand_empty")))
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        String rawName = stack.getHoverName().getString();
        String query = rawName.replaceAll("\u00A7.", "").trim();
        if (query.isEmpty()) {
            return;
        }
        mc.getConnection().sendCommand("ah search " + query);
    }
}
