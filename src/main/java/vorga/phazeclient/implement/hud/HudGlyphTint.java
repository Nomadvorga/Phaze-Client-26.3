package vorga.phazeclient.implement.hud;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.EmptyArea;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedSheetGlyph;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.network.chat.Style;

/** Recolors native prepared glyph positions without reordering or reshaping plain labels. */
final class HudGlyphTint implements Font.PreparedText {
    private static final Class<?> GLYPH = glyphType();
    private static final MethodHandle X = getter("x", float.class), Y = getter("y", float.class);
    private static final MethodHandle COLOR = getter("color", int.class), SHADOW = getter("shadowColor", int.class);
    private static final MethodHandle GLYPH_VALUE = getter("glyph", BakedSheetGlyph.class), STYLE = getter("style", Style.class);
    private static final MethodHandle BOLD = getter("boldOffset", float.class), OFFSET = getter("shadowOffset", float.class);
    private final ScreenRectangle bounds;
    private final TextRenderable.Styled[] glyphs;
    private HudGlyphTint(ScreenRectangle bounds, TextRenderable.Styled[] glyphs) { this.bounds = bounds; this.glyphs = glyphs; }
    private static Class<?> glyphType() {
        try { return Class.forName("net.minecraft.client.gui.font.glyphs.BakedSheetGlyph$GlyphInstance"); }
        catch (ClassNotFoundException failure) { throw new ExceptionInInitializerError(failure); }
    }
    private static MethodHandle getter(String name, Class<?> type) {
        try {
            return MethodHandles.privateLookupIn(GLYPH, MethodHandles.lookup())
                    .findVirtual(GLYPH, name, MethodType.methodType(type))
                    .asType(MethodType.methodType(type, TextRenderable.Styled.class));
        } catch (ReflectiveOperationException failure) { throw new ExceptionInInitializerError(failure); }
    }
    private static int shadow(int color) { return color & 0xFF000000 | (color & 0xFCFCFC) >>> 2; }
    static HudGlyphTint recolor(GuiTextRenderState source, int color) {
        int originalColor = (int) HudTextAccess.COLOR.get(source);
        boolean shaded = (boolean) HudTextAccess.SHADOW.get(source);
        int oldShadow = shaded ? shadow(originalColor) : 0, newShadow = shaded ? shadow(color) : 0;
        if ((oldShadow == 0) != (newShadow == 0)) return null;
        var original = (Font.PreparedText) HudTextAccess.PREPARED.get(source);
        TextRenderable.Styled[] positions;
        if (original instanceof HudGlyphTint tinted) positions = tinted.glyphs;
        else {
            var collector = new PlainGlyphs(originalColor, oldShadow);
            original.visit(collector);
            if (!collector.plain || collector.glyphs.isEmpty()) return null;
            positions = collector.glyphs.toArray(TextRenderable.Styled[]::new);
        }
        var result = new TextRenderable.Styled[positions.length];
        try {
            for (int i = 0; i < result.length; i++) {
                var g = positions[i];
                var glyph = (BakedSheetGlyph) GLYPH_VALUE.invokeExact(g);
                result[i] = glyph.createGlyph((float) X.invokeExact(g), (float) Y.invokeExact(g), color, newShadow,
                        (Style) STYLE.invokeExact(g), (float) BOLD.invokeExact(g), (float) OFFSET.invokeExact(g));
                if (!GLYPH.isInstance(result[i])) return null;
            }
        } catch (Throwable failure) { throw new IllegalStateException("Cannot recolor native HUD glyph", failure); }
        return new HudGlyphTint(original.bounds(), result);
    }
    @Override public ScreenRectangle bounds() { return bounds; }
    @Override public void visit(Font.GlyphVisitor visitor) { for (var glyph : glyphs) visitor.acceptGlyph(glyph); }
    private static final class PlainGlyphs implements Font.GlyphVisitor {
        final int color, shadow;
        final ArrayList<TextRenderable.Styled> glyphs = new ArrayList<>();
        boolean plain = true;
        PlainGlyphs(int color, int shadow) { this.color = color; this.shadow = shadow; }
        @Override public void acceptGlyph(TextRenderable.Styled g) {
            try {
                if (plain && GLYPH.isInstance(g) && ((Style) STYLE.invokeExact(g)).equals(Style.EMPTY)
                        && (int) COLOR.invokeExact(g) == color && (int) SHADOW.invokeExact(g) == shadow
                        && glyphs.size() < HudTextDraw.MAX_CACHED_LENGTH) glyphs.add(g);
                else plain = false;
            } catch (Throwable failure) { throw new IllegalStateException("Cannot inspect native HUD glyph", failure); }
        }
        @Override public void acceptEffect(TextRenderable effect) { plain = false; }
        @Override public void acceptRenderable(TextRenderable effect) { plain = false; }
        @Override public void acceptEmptyArea(EmptyArea area) { plain = false; }
    }
}
