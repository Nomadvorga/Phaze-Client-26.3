package vorga.phazeclient.implement.hud;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.world.item.ItemStack;
import vorga.phazeclient.implement.features.modules.hud.WailaHud;

import static vorga.phazeclient.implement.hud.HudPanelPainter.renderRectHud;
import static vorga.phazeclient.implement.hud.HudInfoText.wrapTextWithBrackets;
import static vorga.phazeclient.implement.hud.HudStyle.HUD_TEXT_SIZE;
import static vorga.phazeclient.implement.hud.HudTextDraw.getHudTextWidth;
import static vorga.phazeclient.implement.hud.HudTextDraw.renderScaledHudTextColored;

final class WailaRenderer {
    private final WailaTargetCache targets = new WailaTargetCache();

    void clear() { targets.clear(); }

    void drawPanel(PhazeGraphics context, Minecraft client, WailaHud module, HudFrame frame) {
        WailaTargetCache.Snapshot target = targets.read(client, module);
        renderWailaHud(context, client, module, wrapTextWithBrackets(target.text(), module), target.icon(), frame);
    }

    private static void renderWailaHud(
            PhazeGraphics context,
            Minecraft client,
            WailaHud module,
            String text,
            ItemStack icon,
            HudFrame frame
    ) {
        float lineHeight = client.font.lineHeight + 1;
        float scale = module.getRenderHudScale();
        if (text.isBlank()) {
            if (!frame.chatEditing()) return;
            text = "Waila";
        }
        float padX = module.horizontalPadding.getInt();
        float padY = module.verticalPadding.getInt();
        String[] lines = text.split("\n");
        float maxTextWidth = 0.0f;
        for (String line : lines) {
            if (!line.isEmpty()) {
                maxTextWidth = Math.max(maxTextWidth, getHudTextWidth(client, line, HUD_TEXT_SIZE));
            }
        }

        float totalTextHeight = lines.length * lineHeight - 1;
        boolean showIcon = icon != null && !icon.isEmpty();
        float iconOffset = showIcon ? 19 : 0;
        float baseWidth = padX * 2 + iconOffset + maxTextWidth;
        float baseHeight = padY * 2 + Math.max(totalTextHeight, showIcon ? 16 : 0);

        HudState origin = renderRectHud(context, client, module, "", frame,
                baseWidth, baseHeight);

        float x = origin.x;
        float y = origin.y;

        context.pose().pushPose();
        try {
            context.pose().scale(frame.inverseGuiScale(), frame.inverseGuiScale(), 1);

            if (showIcon) {
                context.pose().pushPose();
                try {
                    context.pose().translate(x, y, 0);
                    context.pose().scale(scale, scale, 1);
                    context.pose().translate(padX, (baseHeight - 16) * 0.5f, 0);
                    context.renderItem(icon, 0, 0);
                } finally {
                    context.pose().popPose();
                }
            }

            float verticalOffset = (baseHeight - totalTextHeight) * 0.5f;
            float textXOffset = padX + iconOffset;
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                renderScaledHudTextColored(context, client, line, x, y, textXOffset, verticalOffset + (i * lineHeight),
                        HUD_TEXT_SIZE, scale, module.textShadow.isValue(), i == 0 ? module.textColor.getColor() : module.lineColor(line));
            }

        } finally {
            context.pose().popPose();
        }
    }
}
