package vorga.phazeclient.implement.hud;

import java.util.Objects;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;

/** Two appearances per bounded plain label, including reuse after a color-only change. */
public final class HudLabel implements FormattedCharSequence {
    private final FormattedCharSequence characters;
    private GuiTextRenderState last, alternate;
    HudLabel(FormattedCharSequence characters) { this.characters = characters; }
    @Override public boolean accept(FormattedCharSink visitor) { return characters.accept(visitor); }
    public GuiTextRenderState layout(GuiTextRenderState next) {
        if (HudTextAccess.TEXT.get(next) != this) return next;
        if (!sameGlyphs(last, next)) {
            var previous = alternate;
            alternate = last;
            if (!sameGlyphs(previous, next)) {
                var source = sameLayout(last, next) ? last : sameLayout(previous, next) ? previous : null;
                if (source != null && HudTextAccess.PREPARED.get(source) != null && HudTextAccess.PREPARED.get(next) == null
                        && !(boolean) HudTextAccess.EMPTY.get(next) && (int) HudTextAccess.BACKGROUND.get(next) == 0)
                    project(next, HudGlyphTint.recolor(source, (int) HudTextAccess.COLOR.get(next)));
                return last = next;
            }
            last = previous;
        }
        if (last.pose.equals(next.pose) && Objects.equals(last.scissor, next.scissor)) return last;
        project(next, (Font.PreparedText) HudTextAccess.PREPARED.get(last));
        return last = next;
    }
    private static void project(GuiTextRenderState next, Font.PreparedText glyphs) {
        if (glyphs == null || HudTextAccess.PREPARED.get(next) != null) return;
        var rect = glyphs.bounds();
        if (rect != null) {
            rect = rect.transformMaxBounds(next.pose);
            if (next.scissor != null) rect = next.scissor.intersection(rect);
        }
        HudTextAccess.BOUNDS.set(next, rect);
        HudTextAccess.PREPARED.set(next, glyphs);
    }
    private static boolean sameGlyphs(GuiTextRenderState cached, GuiTextRenderState next) {
        return sameLayout(cached, next) && (int) HudTextAccess.COLOR.get(cached) == (int) HudTextAccess.COLOR.get(next);
    }
    private static boolean sameLayout(GuiTextRenderState cached, GuiTextRenderState next) {
        return cached != null && HudTextAccess.FONT.get(cached) == HudTextAccess.FONT.get(next)
                && (int) HudTextAccess.X.get(cached) == (int) HudTextAccess.X.get(next)
                && (int) HudTextAccess.Y.get(cached) == (int) HudTextAccess.Y.get(next)
                && (int) HudTextAccess.BACKGROUND.get(cached) == (int) HudTextAccess.BACKGROUND.get(next)
                && (boolean) HudTextAccess.SHADOW.get(cached) == (boolean) HudTextAccess.SHADOW.get(next)
                && (boolean) HudTextAccess.EMPTY.get(cached) == (boolean) HudTextAccess.EMPTY.get(next);
    }
}
