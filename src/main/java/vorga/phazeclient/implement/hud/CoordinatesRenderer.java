package vorga.phazeclient.implement.hud;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import vorga.phazeclient.implement.features.modules.hud.CoordinatesHud;
import vorga.phazeclient.implement.features.modules.chat.StreamerMode;

import static vorga.phazeclient.implement.hud.HudInfoText.getBiomeColor;
import static vorga.phazeclient.implement.hud.HudInfoText.getDirectionXSign;
import static vorga.phazeclient.implement.hud.HudInfoText.getDirectionZSign;
import static vorga.phazeclient.implement.hud.HudInfoText.getFacing8Point;
import static vorga.phazeclient.implement.hud.HudInfoText.toTitleCase;

final class CoordinatesRenderer {
    private CoordinatesRenderer() {}

    static void draw(
            PhazeGraphics context,
            Minecraft client,
            CoordinatesHud module,
            HudFrame frame
    ) {
        if (!module.isEnabled() || client.player == null || client.level == null) {
            return;
        }

        BlockPos pos = client.player.blockPosition();
        boolean hidden = StreamerMode.getInstance().isHideCoordinatesEnabled();
        boolean horizontal = module.horizontal.isValue();
        boolean signs = module.showDirection.isValue() && module.showAxisSigns.isValue();
        String facing = getFacing8Point(client.player.getViewYRot(0.0f));
        String eastWest = signs ? getDirectionXSign(facing) : "";
        String northSouth = signs ? getDirectionZSign(facing) : "";
        var lines = COORDINATE_LINES;
        lines.clear();
        if (!hidden && module.showX.isValue()) addCoordinate(lines, module, "X", module.coordinate(client.player.getX()), module.valueColorFor("X"));
        if (!hidden && module.showY.isValue()) addCoordinate(lines, module, "Y", module.coordinate(client.player.getY()), module.valueColorFor("Y"));
        if (!hidden && module.showZ.isValue()) addCoordinate(lines, module, "Z", module.coordinate(client.player.getZ()), module.valueColorFor("Z"));
        if (!hidden && module.showChunk.isValue()) addCoordinate(lines, module, "C", SectionPos.sectionRelative(pos.getX()) + "/"
                + SectionPos.sectionRelative(pos.getZ()), module.valueColorFor("C"));
        if (module.showBiome.isValue()) {
            String path = client.level.getBiome(pos).unwrapKey().map(key -> key.identifier().getPath()).orElse("Unknown");
            if (!path.equals(lastBiomePath)) {
                lastBiomePath = path;
                lastBiomeName = toTitleCase(path);
                lastBiomeColor = getBiomeColor(path);
            }
            addCoordinate(lines, module, "Biome", lastBiomeName,
                    module.presetBiomeColor.isValue() ? lastBiomeColor : module.valueColorFor("Biome"));
        }
        if (horizontal && module.showDirection.isValue()) {
            var title = Component.literal(facing).withColor(module.valueColorFor("Facing") & 0xFFFFFF);
            if (!eastWest.isEmpty()) title.append(Component.literal(" " + eastWest).withColor(module.xSignColor.getColor() & 0xFFFFFF));
            if (!northSouth.isEmpty()) title.append(Component.literal(" " + northSouth).withColor(module.zSignColor.getColor() & 0xFFFFFF));
            lines.add(new CoordinateLine("Facing", title));
        }
        if (lines.isEmpty() && !module.showDirection.isValue()) {
            if (!frame.chatEditing()) return;
            lines.add(new CoordinateLine("X", Component.literal("Coordinates")));
        }

        int padding = module.background.isValue() ? 5 : 0;
        int lineHeight = client.font.lineHeight + 2;
        int width = 0, height = 0, cursor = 0;
        for (var line : lines) {
            line.x = module.offsetX(line.row) + (horizontal ? cursor : 0);
            line.y = module.offsetY(line.row) + (horizontal ? 0 : cursor);
            int rowWidth = line.x + client.font.width(line.text);
            int rowHeight = line.y + lineHeight;
            width = Math.max(width, rowWidth);
            height = Math.max(height, rowHeight);
            cursor = horizontal ? rowWidth + 6 : cursor + lineHeight;
        }
        boolean column = module.showDirection.isValue() && !horizontal;
        int facingX = width + module.offsetX("Facing") + 10;
        int facingY = module.offsetY("Facing") + (signs ? lineHeight : Math.max(0, (height - lineHeight) / 2));
        if (column) {
            width = facingX + 10;
            height = Math.max(height, facingY + (signs ? 2 : 1) * lineHeight);
        }
        HudState origin = HudPanelPainter.renderRectHud(context, client, module, "", frame,
                width + 2 * padding, height + (padding == 0 ? 0 : padding + 2));

        context.pose().pushPose();
        try {
            context.pose().scale(frame.inverseGuiScale(), frame.inverseGuiScale(), 1);
            context.pose().translate(origin.x, origin.y, 0);
            context.pose().scale(module.getRenderHudScale(), module.getRenderHudScale(), 1);
            context.pose().translate(padding, padding, 0);
            boolean shadow = module.textShadow.isValue();
            for (var line : lines) {
                context.drawString(client.font, line.text, line.x, line.y, module.textColor.getColor(), shadow);
            }
            if (column) {
                context.drawString(client.font, facing, facingX - client.font.width(facing) / 2, facingY,
                        module.valueColorFor("Facing"), shadow);
                if (!eastWest.isEmpty()) context.drawString(client.font, eastWest, facingX - client.font.width(eastWest) / 2,
                        facingY - lineHeight, module.xSignColor.getColor(), shadow);
                if (!northSouth.isEmpty()) context.drawString(client.font, northSouth, facingX - client.font.width(northSouth) / 2,
                        facingY + lineHeight, module.zSignColor.getColor(), shadow);
            }
        } finally {
            context.pose().popPose();
        }
    }

    // One immutable text tree per active row. Width is measured with the current font every frame.
    private static final java.util.ArrayList<CoordinateLine> COORDINATE_LINES = new java.util.ArrayList<>(6);
    private static final java.util.Map<String, CoordinateLine> COORDINATE_CACHE = new java.util.HashMap<>();
    private static String lastBiomePath, lastBiomeName;
    private static int lastBiomeColor;

    static void clear() {
        COORDINATE_LINES.clear();
        COORDINATE_CACHE.clear();
        lastBiomePath = lastBiomeName = null;
    }

    private static final class CoordinateLine {
        final String row;
        Component text;
        String value;
        int label, brackets, color, x, y;

        CoordinateLine(String row, Component text) {
            this.row = row;
            this.text = text;
        }
    }

    private static void addCoordinate(java.util.List<CoordinateLine> lines, CoordinatesHud module, String row, String value, int color) {
        int brackets = !module.background.isValue() && module.showBrackets.isValue() ? module.bracketColor.getColor() & 0xFFFFFF : -1;
        int label = module.labels.isSelected(row) ? module.labelColorFor(row) & 0xFFFFFF : -1;
        var cached = COORDINATE_CACHE.computeIfAbsent(row, key -> new CoordinateLine(key, null));
        if (!value.equals(cached.value) || cached.color != color || cached.label != label || cached.brackets != brackets) {
            var line = Component.empty();
            if (brackets >= 0) line.append(Component.literal("[").withColor(brackets));
            if (label >= 0) line.append(Component.literal(row + ": ").withColor(label));
            line.append(Component.literal(value).withColor(color & 0xFFFFFF));
            if (brackets >= 0) line.append(Component.literal("]").withColor(brackets));
            cached.value = value;
            cached.color = color;
            cached.label = label;
            cached.brackets = brackets;
            cached.text = line;
        }
        lines.add(cached);
    }
}
