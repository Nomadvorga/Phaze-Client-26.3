package vorga.phazeclient.implement.hud;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.hud.BossBarHudAccess;
import vorga.phazeclient.implement.features.modules.hud.*;

import static vorga.phazeclient.implement.hud.CustomHudRenderer.CLICKS;
import static vorga.phazeclient.implement.hud.CustomHudRenderer.KEYS;
import static vorga.phazeclient.implement.hud.CustomHudRenderer.LABELS;
import static vorga.phazeclient.implement.hud.HudInfoText.getSprintHudText;
import static vorga.phazeclient.implement.hud.HudInfoText.wrapTextWithBrackets;
import static vorga.phazeclient.implement.hud.HudPanelPainter.renderRectHud;

/** Back to front for both direct and cached draws. Module registration order still owns blur slots. */
final class HudPanelRenderers {
    private static final WailaRenderer WAILA = new WailaRenderer();

    private HudPanelRenderers() {}

    static void register(HudRegistry panels) {
        panels.bind(FpsHud.class, (context, client, fps, frame) ->
                renderLabel(context, client, fps, LABELS.fps(client.getFps(), fps.reverseOrder.isValue()), frame));
        panels.bind(CpsHud.class, (context, client, cps, frame) ->
                renderLabel(context, client, cps, LABELS.cps(cps, CLICKS), frame));
        panels.bind(ReachHud.class, HudPanelRenderers::reach);
        panels.bind(ArmorHud.class, ArmorRenderer::draw);
        panels.bind(InventoryHud.class, HudPanelPainter::renderInventoryHud);
        panels.bind(SprintHud.class, (context, client, sprint, frame) ->
                renderLabel(context, client, sprint, getSprintHudText(client), frame));
        panels.bind(CoordinatesHud.class, CoordinatesRenderer::draw);
        panels.bind(PingHud.class, HudPanelPainter::renderPingHud);
        panels.bind(PotionHud.class, PotionRenderer::draw);
        panels.bind(DayCounterHud.class, (context, client, day, frame) ->
                renderLabel(context, client, day, LABELS.day(client, day), frame));
        panels.bind(TimeHud.class, (context, client, time, frame) ->
                renderLabel(context, client, time, LABELS.time(time, client), frame));
        panels.bind(SessionTimeHud.class, (context, client, session, frame) ->
                renderLabel(context, client, session, LABELS.session(session, System.currentTimeMillis()), frame));
        panels.bind(MemoryHud.class, (context, client, memory, frame) ->
                renderLabel(context, client, memory, memory.getMemoryText(), frame));
        panels.bind(TpsHud.class, (context, client, tps, frame) ->
                renderLabel(context, client, tps, tps.getFormattedText(), frame));
        panels.bind(ComboCounterHud.class, (context, client, combo, frame) ->
                renderLabel(context, client, combo, combo.getComboText(), frame));
        panels.bind(ServerAddressHud.class, (context, client, address, frame) ->
                renderLabel(context, client, address, address.getServerAddress(), frame));
        panels.bind(TrapTimer.class, HudPanelRenderers::trapTimer);
        panels.bind(MovementSpeedHud.class, (context, client, speed, frame) ->
                renderLabel(context, client, speed, speed.getSpeedText(client, frame.nowNs()), frame));
        panels.bind(WailaHud.class, WAILA::drawPanel);
        panels.bind(HealthIndicator.class, HudPanelRenderers::health);
        panels.bind(PackDisplayHud.class, HudPanelRenderers::pack);
        panels.bind(Consumable.class, HudPanelPainter::renderConsumableHud);
        panels.bind(ScoreboardHud.class, ScoreboardRenderer::draw);
        // Vanilla renders live boss bars. Keep their input position even outside the editor.
        panels.bindEditor(BossBarHud.class, (context, client, boss, frame) ->
                renderRectHud(context, client, boss, "", frame, boss.getBaseWidth(), boss.getBaseHeight()));
        panels.bind(PaperDoll.class, HudPanelPainter::renderPaperDollHud);
        panels.bindContent(HudPanelRenderers::content);
        // Keys must stay on top when switching from a captured to a live overlay.
        panels.bind(KeystrokesHud.class, (context, client, keys, frame) ->
                KEYS.drawPanel(context, client, keys, frame, CustomHudRenderer.isBatchPass()));
    }

    static void releaseWorld() {
        WAILA.clear();
        ArmorRenderer.clear();
        CoordinatesRenderer.clear();
        ScoreboardRenderer.clear();
    }

    static void beginVanillaFrame(Minecraft client) {
        if (client == null || client.gui == null) return;
        BossBarHud boss = BossBarHud.getInstance();
        if (boss.isEnabled()) {
            ((BossBarHudAccess) client.gui.hud.getBossOverlay()).phaze$updateLayout();
        }
        boss.beginFrame(System.nanoTime());
    }

    private static void reach(PhazeGraphics context, Minecraft client, ReachHud reach, HudFrame frame) {
        String text = reach.getFormattedReach(frame.chatEditing());
        if (!text.isEmpty()) renderLabel(context, client, reach, text, frame);
    }

    private static void trapTimer(PhazeGraphics context, Minecraft client, TrapTimer timer, HudFrame frame) {
        Component text = timer.getDisplayText(frame.chatEditing());
        if (text == null || text.getString().isEmpty()) return;
        HudPanelPainter.renderTrapTimerHud(context, client, timer, text, frame);
    }

    private static void health(PhazeGraphics context, Minecraft client, HealthIndicator health, HudFrame frame) {
        String text = frame.chatEditing() ? health.getPlaceholderText() : health.getDisplayText();
        if (!frame.chatEditing() && text.isEmpty()) return;
        renderLabel(context, client, health, text, frame);
    }

    private static void pack(PhazeGraphics context, Minecraft client, PackDisplayHud packDisplay, HudFrame frame) {
        float inverseGuiScale = frame.inverseGuiScale();
        Identifier packIcon = packDisplay.getPackIcon(client);
        String packText = packDisplay.getDisplayText(client);
        if (packText.isEmpty()) return;
        HudState origin = renderRectHud(context, client, packDisplay, packText, frame,
                packDisplay.getPanelBaseWidth(client), packDisplay.getPanelBaseHeight());
        if (packIcon != null) {
            context.pose().pushPose();
            try {
                context.pose().scale(inverseGuiScale, inverseGuiScale, 1);
                context.pose().translate(origin.x, origin.y, 0);
                float iconScale = packDisplay.getRenderHudScale() * packDisplay.getPanelBaseHeight() / PackDisplayHud.ICON_SIZE;
                context.pose().scale(iconScale, iconScale, 1);
                packDisplay.drawPackIcon(context);
            } finally {
                context.pose().popPose();
            }
        }
    }

    private static void content(PhazeGraphics context, Minecraft client, RectHudModule panel, HudFrame frame) {
        HudContent.Bounds bounds = ((HudContent) panel).measure(client, frame.chatEditing());
        if (bounds == null || bounds.width() <= 0 || bounds.height() <= 0) return;
        renderRectHud(context, client, panel, "", frame, bounds.width(), bounds.height());
    }

    private static void renderLabel(PhazeGraphics context, Minecraft client, RectHudModule module,
                                    String text, HudFrame frame) {
        renderRectHud(context, client, module, wrapTextWithBrackets(text, module), frame);
    }
}
