package vorga.phazeclient.api.system.font;

import java.awt.Font;
import vorga.phazeclient.api.system.font.glyph.FontGlyphMetrics;
import vorga.phazeclient.api.system.font.glyph.GlyphMap;

public final class FontRendererChecks {
    public static void main(String[] args) throws ReflectiveOperationException {
        com.mojang.blaze3d.systems.RenderSystem.initRenderThread();
        FontRenderer renderer = new FontRenderer(new Font(Font.DIALOG, Font.PLAIN, 12), 9);
        FontGlyphMetrics metrics = new FontGlyphMetrics(renderer.getFont());
        float width = metrics.get('A').width() / 2f;
        float height = metrics.get('A').height();
        if (width <= 0 || height <= 0) throw new AssertionError("Missing A metrics");
        for (String text : new String[]{"A", "⏏123⏏A", "§aA§r", "§§aA", "⏏bad⏏A", "A⏏123", "⏏12\n3⏏A"}) {
            if (renderer.getStringWidth(text) != width || renderer.getStringHeight(text) != height) {
                throw new AssertionError("Marker affected metrics for " + text);
            }
        }
        if (renderer.getStringWidth("§aA\n⏏123⏏AA") != 2 * width
                || renderer.getStringHeight("A\n§rA") != 2 * height
                || renderer.getStringHeight("§r⏏123⏏") != 0) {
            throw new AssertionError("Formatting affected line metrics");
        }
        var generate = FontRenderer.class.getDeclaredMethod("generateMap", int.class, int.class);
        generate.setAccessible(true);
        GlyphMap last = (GlyphMap) generate.invoke(renderer, 0xFF80, 0x10000);
        if (last.contains('\uff7f') || !last.contains('\uff80') || !last.contains(Character.MAX_VALUE)) {
            throw new AssertionError("Incorrect final glyph page bounds");
        }
        renderer.setFont(renderer.getFont().deriveFont(36f));
        if (renderer.getStringWidth("A") <= width) throw new AssertionError("Stale font metrics");
    }
}
