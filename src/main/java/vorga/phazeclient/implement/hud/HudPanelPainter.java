package vorga.phazeclient.implement.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.entity.Entity;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.hud.BossBarHudAccess;
import vorga.phazeclient.implement.features.modules.hud.*;

import static vorga.phazeclient.implement.hud.CustomHudRenderer.layout;
import static vorga.phazeclient.implement.hud.HudPaint.renderSolidHudBackground;
import static vorga.phazeclient.implement.hud.HudStyle.HUD_TEXT_COLOR;
import static vorga.phazeclient.implement.hud.HudStyle.HUD_TEXT_SIZE;
import static vorga.phazeclient.implement.hud.HudStyle.textPanelY;
import static vorga.phazeclient.implement.hud.HudTextDraw.getHudTextWidth;

/** Panel geometry and painting shared by direct and captured draws. */
final class HudPanelPainter {
    private HudPanelPainter() {}

    static void renderRectHud(
            PhazeGraphics context,
            Minecraft client,
            RectHudModule module,
            String text,
            HudFrame frame
    ) {
        float height = module.textPanelHeight(client.font.lineHeight);
        float width = module.textPanelWidth(getHudTextWidth(client, text, HUD_TEXT_SIZE) + PanelContent.iconSpace(module));
        if (hasServerIcon(module)) width += height;
        HudState state = renderRectHud(context, client, module, text, frame, width, height);
        if (module instanceof ServerAddressHud address && address.displayServerIcon.isValue()) {
            address.renderServerIcon(context, state.x, state.y, height * module.getRenderHudScale(), frame.inverseGuiScale());
        }
    }

    private static boolean hasServerIcon(RectHudModule module) {
        return module instanceof ServerAddressHud address && address.displayServerIcon.isValue() && address.getServerInfo() != null;
    }

    static HudState renderRectHud(
            PhazeGraphics context,
            Minecraft client,
            RectHudModule module,
            String text,
            HudFrame frame,
            float baseWidth,
            float baseHeight
    ) {
        HudState state = layout(module, frame, baseWidth, baseHeight);
        float x = state.x, y = state.y, scale = module.getRenderHudScale();
        if (module instanceof BossBarHud boss && frame.chatEditing() && !boss.hasLiveBars()) {
            ((BossBarHudAccess) client.gui.hud.getBossOverlay()).phaze$renderPreview(context);
        }

        float textY = textPanelY(baseHeight);

        context.pose().pushPose();
        try {
            context.pose().scale(frame.inverseGuiScale(), frame.inverseGuiScale(), 1);

            context.pose().pushPose();
            try {
                context.pose().translate(x, y, 0);
                context.pose().scale(scale, scale, 1);

                HudBackground.draw(context, client, state, frame);
                if (module instanceof HudContent content) content.paint(context, client, frame.chatEditing());
            } finally {
                context.pose().popPose();
            }

            int textColor = module.textColor.getColor();
            if (module instanceof MemoryHud memoryHud) {
                textColor = memoryHud.getMemoryColor();
            } else if (module instanceof HealthIndicator) {
                int healthColor = ((HealthIndicator) module).getCurrentHpColor();
                if (healthColor != HUD_TEXT_COLOR) {
                    textColor = healthColor;
                }
            } else if (module instanceof TpsHud) {
                int tpsColor = ((TpsHud) module).getColor();
                if (tpsColor != HUD_TEXT_COLOR) {
                    textColor = tpsColor;
                }
            }

            if (module instanceof PackDisplayHud packDisplay) {
                renderPackDisplayText(context, client, packDisplay, x, y, baseHeight, scale, textColor);
            } else if (!text.isEmpty() && !(module instanceof BossBarHud)) {
                float textX = RectHudModule.textPanelX(baseWidth + (hasServerIcon(module) ? baseHeight : 0),
                        getHudTextWidth(client, text, HUD_TEXT_SIZE) + PanelContent.iconSpace(module));
                PanelContent.draw(context, client, module, text, x, y, scale, textX, textY, textColor);
            }

        } finally {
            context.pose().popPose();
        }
        return state;
    }

    private static void renderPackDisplayText(
            PhazeGraphics context,
            Minecraft client,
            PackDisplayHud module,
            float x,
            float y,
            float baseHeight,
            float scale,
            int textColor
    ) {
        net.minecraft.network.chat.Component title = module.getNameText(client);
        float panelWidth = module.getPanelBaseWidth(client);
        int textX = module.getLineX(panelWidth, -1);
        boolean hasDescription = module.hasDescription(client);
        float titleY = (baseHeight - module.getContentTextHeight()) * 0.5f;

        context.pose().pushPose();
        try {
            context.pose().translate(x, y, 0);
            context.pose().scale(scale, scale, 1);
            context.drawString(client.font, title, textX, Math.round(titleY), textColor, module.textShadow.isValue());

            if (hasDescription) {
                float lineY = titleY + 11;
                int index = 0;
                for (Component line : module.getDescriptionLines(client)) {
                    textX = module.getLineX(panelWidth, index++);
                    context.drawString(client.font, line, textX, Math.round(lineY), textColor, module.textShadow.isValue());
                    lineY += 11;
                }
            }
        } finally {
            context.pose().popPose();
        }
    }

    static void renderConsumableHud(
            PhazeGraphics context,
            Minecraft client,
            Consumable module,
            HudFrame frame
    ) {
        if (!module.isEnabled() || client.player == null) {
            return;
        }

        Consumable.Layout layout = module.computeLayout(frame.chatEditing());
        if (layout.entries().isEmpty()) {
            return;
        }

        float baseWidth = layout.baseWidth();
        float baseHeight = layout.baseHeight();

        HudState state = layout(module, frame, baseWidth, baseHeight);
        float x = state.x, y = state.y, scale = module.getRenderHudScale();
        context.pose().pushPose();
        try {
            context.pose().scale(frame.inverseGuiScale(), frame.inverseGuiScale(), 1);
            context.pose().translate(x, y, 0);
            context.pose().scale(scale, scale, 1);

            HudBackground.draw(context, client, state, frame);

            for (Consumable.IconEntry entry : layout.entries()) {
                if ((entry.fill() >>> 24) != 0) {
                    renderSolidHudBackground(context, entry.x(), entry.y(), entry.width(), entry.height(),
                            entry.fill(), module.cornerRounding.getValue());
                }
                if (entry.thickness() > 0.0F) {
                    HudPaint.drawBorder(context, entry.x(), entry.y(), entry.width(), entry.height(),
                            entry.edge(), entry.thickness(), module.cornerRounding.getValue());
                }
                module.drawEntry(context, client, entry);
            }
        } finally {
            context.pose().popPose();
        }
    }

    static void renderPingHud(
            PhazeGraphics context,
            Minecraft client,
            PingHud module,
            HudFrame frame
    ) {
        if (!module.isEnabled() || client.player == null) {
            return;
        }

        PanelContent.PingLine line = PanelContent.PingLine.read(module, client);
        boolean bars = module.signalBars.isValue();
        float textWidth = line.width(client);
        float baseWidth = bars ? Math.max(28, textWidth + 8) : module.textPanelWidth(textWidth);
        float height = module.textPanelHeight(client.font.lineHeight);
        float baseHeight = bars ? Math.max(28, height + 10) : height;
        HudState origin = renderRectHud(context, client, module, "", frame, baseWidth, baseHeight);

        float scale = module.getRenderHudScale();
        context.pose().pushPose();
        try {
            context.pose().scale(frame.inverseGuiScale(), frame.inverseGuiScale(), 1);
            context.pose().translate(origin.x, origin.y, 0);
            context.pose().scale(scale, scale, 1);
            line.draw(context, client, module, RectHudModule.textPanelX(baseWidth, textWidth),
                    bars ? 15 + textPanelY(baseHeight - 15) : textPanelY(baseHeight), baseWidth);
        } finally {
            context.pose().popPose();
        }
    }

    static void renderTrapTimerHud(
            PhazeGraphics context,
            Minecraft client,
            TrapTimer module,
            Component text,
            HudFrame frame
    ) {
        float baseWidth = module.textPanelWidth(client.font.width(text));
        float baseHeight = module.textPanelHeight(client.font.lineHeight);
        module.ensureDefaultHudPosition(frame.screenWidth(), frame.screenHeight(), baseWidth, baseHeight);

        HudState origin = renderRectHud(context, client, module, "", frame, baseWidth, baseHeight);
        float x = origin.x;
        float y = origin.y;
        float scale = module.getRenderHudScale();

        context.pose().pushPose();
        try {
            context.pose().scale(frame.inverseGuiScale(), frame.inverseGuiScale(), 1);
            context.pose().translate(x, y, 0);
            context.pose().scale(scale, scale, 1);
            float textX = RectHudModule.textPanelX(baseWidth, client.font.width(text));
            float textY = textPanelY(baseHeight);
            context.drawString(client.font, text, Math.round(textX), Math.round(textY), module.textColor.getColor(), module.textShadow.isValue());
        } finally {
            context.pose().popPose();
        }
    }

    static void renderPaperDollHud(PhazeGraphics context, Minecraft mc, PaperDoll module, HudFrame frame) {
        if (module == null || !module.isEnabled()) return;
        if (mc == null || mc.player == null || mc.level == null || mc.options == null) return;
        if (mc.gui.hud.isHidden()) return;

        boolean chatEditing = mc.gui.screen() instanceof ChatScreen;
        Entity subject = PaperDollRenderer.subject(mc);
        if (subject == null || !chatEditing && PaperDollRenderer.isHidden(mc, module, subject)) return;

        HudState state = layout(module, frame, PaperDoll.BASE_WIDTH, PaperDoll.BASE_HEIGHT);
        float scale = module.getRenderHudScale();
        float panelX = state.x / frame.guiScale(), panelY = state.y / frame.guiScale();
        float panelW = state.width / frame.guiScale();
        PaperDollRenderer.draw(context, module, subject,
                panelX + panelW * 0.5F, panelY + PaperDoll.FEET_Y * scale,
                PaperDoll.BASE_DOLL_SIZE * scale, mc.getDeltaTracker().getGameTimeDeltaPartialTick(true));
    }

    private static final int PHAZE_INV_SLOT = 18;
    private static final int PHAZE_INV_ICON = 16;
    private static final int PHAZE_INV_BORDER = 7;
    private static final Identifier PHAZE_INV_PANEL_SPRITE = Identifier.fromNamespaceAndPath("phaze", "shulker_box_tooltip");

    static void renderInventoryHud(
            PhazeGraphics context,
            Minecraft client,
            InventoryHud module,
            HudFrame frame
    ) {
        if (module == null || !module.isEnabled() || client == null || client.player == null || client.options == null) {
            return;
        }
        if (client.gui.hud.isHidden()) {
            return;
        }

        if (!module.visible(client, frame.chatEditing())) return;
        int border = module.compact.isValue() ? 0 : PHAZE_INV_BORDER;
        float baseWidth = border * 2.0F + PHAZE_INV_SLOT * 9.0F;
        float baseHeight = border * 2.0F + PHAZE_INV_SLOT * 3.0F;
        HudState state = layout(module, frame, baseWidth, baseHeight);
        float panelX = state.x, panelY = state.y, scale = module.getRenderHudScale();
        context.pose().pushPose();
        try {
            context.pose().scale(frame.inverseGuiScale(), frame.inverseGuiScale(), 1);
            context.pose().translate(panelX, panelY, 0);
            context.pose().scale(scale, scale, 1);

            if (module.background.isValue() && module.compact.isValue()) {
                context.fill(0, 0, (int) baseWidth, (int) baseHeight, module.getResolvedBackgroundColor(client));
                if (module.showGrid.isValue()) {
                    for (int row = 0; row < 3; row++) {
                        for (int col = 0; col < 9; col++) {
                            int left = col * PHAZE_INV_SLOT + 1, top = row * PHAZE_INV_SLOT + 1;
                            context.fill(left, top, left + PHAZE_INV_ICON, top + PHAZE_INV_ICON, module.gridColor.getColor());
                        }
                    }
                }
            } else if (module.background.isValue()) {
                context.blitSprite(PhazeGraphics.Layer.TEXTURED, PHAZE_INV_PANEL_SPRITE, 0, 0,
                        (int) baseWidth, (int) baseHeight, module.tintPanel.isValue() ? module.getResolvedBackgroundColor(client) : 0xFFFFFFFF);
            }
            HudPaint.drawBorder(context, module, 0, 0, baseWidth, baseHeight);
            module.renderItems(context, client, border + 1, PHAZE_INV_SLOT, module.drawCounts.isValue());
        } finally {
            context.pose().popPose();
        }
    }
}
