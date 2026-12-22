package vorga.phazeclient.implement.menu.components.implement.settings;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.font.msdf.MsdfFonts;
import vorga.phazeclient.api.system.font.msdf.MsdfRenderer;
import vorga.phazeclient.implement.menu.MenuStyle;

public final class ScaleSnapOverlay {

    private static final float VALUE_SIZE = 34.0F;
    private static final float HINT_SIZE = 9.0F;
    private static final float GAP = 6.0F;

    private static final long STALE_AFTER_MS = 250L;

    private static volatile String valueText;
    private static volatile String hintText;
    private static volatile boolean snapped;
    private static volatile long updatedAt;

    private ScaleSnapOverlay() {
    }

    public static void show(float value, boolean snapped, String hint) {
        valueText = "x" + String.format(java.util.Locale.ROOT, "%.2f", value);
        hintText = hint;
        ScaleSnapOverlay.snapped = snapped;
        updatedAt = System.currentTimeMillis();
    }

    public static void hide() {
        valueText = null;
    }

    public static void render(PhazeGraphics context) {
        String value = valueText;
        if (value == null) {
            return;
        }
        if (System.currentTimeMillis() - updatedAt > STALE_AFTER_MS) {
            valueText = null;
            return;
        }

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return;
        }

        double guiScale = client.getWindow().getGuiScale();
        if (guiScale <= 0.0D) {
            guiScale = 1.0D;
        }
        float centerX = client.getWindow().getGuiScaledWidth() / 2.0F;
        float centerY = client.getWindow().getGuiScaledHeight() / 2.0F;

        PoseStack matrices = context.pose();
        matrices.pushPose();
        matrices.translate(centerX, centerY, 0.0F);
        float inverse = (float) (1.0D / guiScale);
        matrices.scale(inverse, inverse, 1.0F);

        int valueColor = snapped ? MenuStyle.CHIP_ACTIVE : MenuStyle.TEXT_PRIMARY;

        float valueX = -MsdfFonts.bold().getWidth(value, VALUE_SIZE) / 2.0F;
        MsdfRenderer.renderText(
                MsdfFonts.bold(), value, VALUE_SIZE,
                valueColor,
                matrices.last().pose(),
                valueX, -VALUE_SIZE / 2.0F, 0.0F);

        String hint = hintText;
        if (hint != null && !hint.isEmpty()) {
            float hintX = -MsdfFonts.medium().getWidth(hint, HINT_SIZE) / 2.0F;
            MsdfRenderer.renderText(
                    MsdfFonts.medium(), hint, HINT_SIZE,
                    MenuStyle.TEXT_MUTED,
                    matrices.last().pose(),
                    hintX, VALUE_SIZE / 2.0F + GAP, 0.0F);
        }

        matrices.popPose();
    }
}
