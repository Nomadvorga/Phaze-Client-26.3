package vorga.phazeclient.implement.hud;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.network.chat.Component;
import vorga.phazeclient.api.system.shape.implement.Blur;
import vorga.phazeclient.implement.features.modules.hud.ScoreboardHud;
import vorga.phazeclient.implement.features.modules.hud.ScoreboardSidebarEntry;
import vorga.phazeclient.implement.features.modules.chat.NickHider;

import java.util.ArrayList;
import java.util.Comparator;

final class ScoreboardRenderer {
    private ScoreboardRenderer() {}

    private static final HudColorTransition HEADER = new HudColorTransition();
    private static final int MAX_ROWS = 15;
    private static final String[] PREVIEW = {"Quartz", "Birch", "Copper", "Amethyst"};
    private static final ArrayList<PlayerScoreEntry> VISIBLE = new ArrayList<>(MAX_ROWS);
    private static final Comparator<PlayerScoreEntry> ORDER = Comparator.comparingInt(PlayerScoreEntry::value)
            .reversed().thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER);

    static void clear() { VISIBLE.clear(); }

    static void draw(
            PhazeGraphics context,
            Minecraft client,
            ScoreboardHud module,
            HudFrame frame
    ) {
        if (!module.isEnabled() || client.level == null || client.player == null) {
            return;
        }

        if (module.hideScoreboard.isValue() && !frame.chatEditing()) return;
        var scoreboard = client.level.getScoreboard();
        var playerTeam = scoreboard.getPlayersTeam(client.player.getScoreboardName());
        var teamSlot = playerTeam == null ? null : playerTeam.getColor().map(net.minecraft.world.scores.TeamColor::displaySlot).orElse(null);
        var objective = teamSlot == null ? null : scoreboard.getDisplayObjective(teamSlot);
        if (objective == null) objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (objective == null && !frame.chatEditing()) return;

        VISIBLE.clear();
        if (objective != null) {
            for (PlayerScoreEntry entry : scoreboard.listPlayerScores(objective)) {
                if (!entry.isHidden()) VISIBLE.add(entry);
            }
            VISIBLE.sort(ORDER);
        }
        boolean preview = VISIBLE.isEmpty();
        if (preview && !frame.chatEditing()) return;

        NickHider nickHider = NickHider.getInstance();
        boolean shouldHideNick = nickHider != null && nickHider.isEnabled();
        boolean showNumbers = module.showNumbers.isValue(), showZeros = module.showZeros.isValue();
        boolean showTitle = module.showTitle.isValue();
        var numberFormat = preview ? StyledFormat.SIDEBAR_DEFAULT : objective.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
        int entryCount = preview ? PREVIEW.length : Math.min(MAX_ROWS, VISIBLE.size());
        var sidebarEntries = new ScoreboardSidebarEntry[entryCount];
        Component title = preview ? Component.literal("Phaze Client") : objective.getDisplayName();
        if (showTitle && shouldHideNick) title = nickHider.rewrite(title);
        var font = client.font;
        int titleWidth = showTitle ? font.width(title) : 0;
        int maxContentWidth = titleWidth;
        int scoreGap = showNumbers ? font.width(": ") : 0;
        for (int i = 0; i < entryCount; i++) {
            PlayerScoreEntry entry = preview ? null : VISIBLE.get(i);
            Component name = preview ? Component.literal(PREVIEW[i])
                    : PlayerTeam.formatNameForTeam(scoreboard.getPlayersTeam(entry.owner()), entry.ownerName());
            if (!preview && shouldHideNick) name = nickHider.rewrite(name);
            Component score = null;
            int scoreWidth = 0;
            if (showNumbers) {
                score = preview ? Component.literal(Integer.toString(entryCount - i - 1)).withColor(0xFF5555)
                        : entry.formatValue(numberFormat);
                if (showZeros || !isZeroScoreText(score)) scoreWidth = font.width(score);
            }
            sidebarEntries[i] = new ScoreboardSidebarEntry(name, score, scoreWidth > 0, scoreWidth);
            int width = font.width(name) + (scoreWidth > 0 ? scoreWidth + scoreGap : 0);
            maxContentWidth = Math.max(maxContentWidth, width);
        }
        VISIBLE.clear();

        float baseWidth = maxContentWidth + 2;
        int topInset = showTitle ? 10 : 1;
        float baseHeight = entryCount * 9.0f + topInset;

        boolean automatic = !module.isPositionInitialized();
        if (automatic) {
            float scale = module.getRenderHudScale();
            module.layoutSidebar(baseWidth, baseHeight, frame.screenWidth(), frame.screenHeight(), scale);
        }

        HudState origin = HudPanelPainter.renderRectHud(context, client, module, "", frame, baseWidth, baseHeight);

        float scale = module.getRenderHudScale();
        int right = Math.round(baseWidth), bottom = entryCount * 9;
        var matrices = context.pose();
        matrices.pushPose();
        try {
            matrices.scale(frame.inverseGuiScale(), frame.inverseGuiScale(), 1);
            matrices.translate(origin.x, origin.y, 0);
            matrices.scale(scale, scale, 1);
            matrices.translate(0.0f, topInset, 0);
            if (module.background.isValue()) {
                int header = showTitle ? HEADER.sample(module.headerColor.getColor(), frame.nowNs()) : 0;
                int rows = origin.background.sample(module.shouldUseVanillaColors() ? 0x50000000
                        : module.getResolvedBackgroundColor(client), frame.nowNs());
                origin.animating |= (showTitle && HEADER.active()) || origin.background.active();
                float quality = HudBackground.getOptimizedHudBlurQuality(module.backgroundBlurRadius.getValue());
                if (quality > 0) {
                    Blur.INSTANCE.renderCached(origin.shape(matrices, 0, -topInset, right, topInset + bottom, 0, quality));
                }
                renderScoreboardBackground(module, context, topInset, right, bottom, header, rows);
            }
            int color = module.textColor.getColor();
            boolean shadow = module.textShadow.isValue();
            if (showTitle) context.drawString(font, title, (right - titleWidth) / 2, 1 - topInset, color, shadow);
            for (int i = 0; i < entryCount; i++) {
                var row = sidebarEntries[i];
                context.drawString(font, row.name(), 2, i * 9, color, shadow);
                if (row.hasScore()) context.drawString(font, row.score(), right - row.scoreWidth(), i * 9, color, shadow);
            }
        } finally {
            matrices.popPose();
        }
    }

    private static void renderScoreboardBackground(
            ScoreboardHud module,
            PhazeGraphics context,
            int topInset,
            int rightEdgeLocal,
            int verticalPosLocal,
            int titleBgColor,
            int rowBgColor
    ) {
        if (module.showTitle.isValue()) {
            context.fill(0, -topInset, rightEdgeLocal, -1, titleBgColor);
        }
        context.fill(0, -1, rightEdgeLocal, verticalPosLocal, rowBgColor);
        HudPaint.drawBorder(context, module, 0, -topInset, rightEdgeLocal, topInset + verticalPosLocal);
    }

    private static boolean isZeroScoreText(Component scoreText) {
        if (scoreText == null) {
            return false;
        }
        String raw = scoreText.getString();
        if (raw == null || raw.isEmpty()) {
            return false;
        }

        boolean sawDigit = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isWhitespace(c)) {
                continue;
            }
            if (Character.isDigit(c)) {
                sawDigit = true;
                if (c != '0') {
                    return false;
                }
                continue;
            }
            return false;
        }
        return sawDigit;
    }
}
