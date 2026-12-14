package vorga.phazeclient.api.system.font;

import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.chars.Char2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import lombok.Getter;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.font.entry.DrawEntry;
import vorga.phazeclient.api.system.font.glyph.Glyph;
import vorga.phazeclient.api.system.font.glyph.FontGlyphMetrics;
import vorga.phazeclient.api.system.font.glyph.GlyphMap;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.base.QuickImports;
import vorga.phazeclient.base.util.color.ColorUtil;
import vorga.phazeclient.base.util.math.MathUtil;
import vorga.phazeclient.base.util.other.StringUtil;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix4f;

import java.awt.*;


public class FontRenderer implements QuickImports {
    private static final int STRING_BUILDER_POOL_SIZE = 16;
    private static final java.util.Queue<StringBuilder> STRING_BUILDER_POOL = new java.util.ArrayDeque<>(STRING_BUILDER_POOL_SIZE);

    static {
        for (int i = 0; i < STRING_BUILDER_POOL_SIZE; i++) {
            STRING_BUILDER_POOL.offer(new StringBuilder(256));
        }
    }

    public static double ANIMATION_TIME = 0.0;

    private final Object2ObjectMap<Identifier, ObjectList<DrawEntry>> GLYPH_PAGE_CACHE = new Object2ObjectOpenHashMap<>();
    private final ObjectList<GlyphMap> maps = new ObjectArrayList<>();
    /**
     * Char-keyed so lookups don't box.
     *
     * <p>This was a {@code HashMap<Character, Glyph>}, which meant every
     * locateGlyph() call autoboxed its argument. {@code Character.valueOf}
     * only caches 0..127, so every Cyrillic character - i.e. most of the
     * Russian UI - allocated a fresh Character per lookup, once per glyph
     * per string per frame.
     */
    private final Char2ObjectOpenHashMap<Glyph> glyphCache = new Char2ObjectOpenHashMap<>();
    @Getter
    private Font font;
    private FontGlyphMetrics metrics;

    public FontRenderer(Font font, float sizePx) {
        this.font = font.deriveFont(sizePx * 2);
        this.metrics = new FontGlyphMetrics(this.font);
    }

    public FontRenderer setFont(Font font) {
        java.util.Objects.requireNonNull(font);
        for (GlyphMap map : maps) {
            Minecraft.getInstance().getTextureManager().release(map.bindToTexture);
        }
        maps.clear();
        glyphCache.clear();
        clearGlyphCache();
        this.font = font;
        this.metrics = new FontGlyphMetrics(font);
        return this;
    }

    static GlyphMap pageFor(char glyph, FontGlyphMetrics metrics, Identifier texture) {
        int base = glyph & ~127;
        return new GlyphMap(base, base + 128, metrics, texture, 5);
    }

    private Glyph locateGlyph(char glyph) {
        Glyph cached = glyphCache.get(glyph);
        if (cached != null) {
            return cached;
        }

        for (GlyphMap map : maps) {
            if (map.contains(glyph)) {
                Glyph found = map.getGlyph(glyph);
                glyphCache.put(glyph, found);
                return found;
            }
        }

        GlyphMap page = pageFor(glyph, metrics, randomIdentifier());
        Glyph result = page.getGlyph(glyph);
        maps.add(page);
        glyphCache.put(glyph, result);
        return result;
    }

    private static StringBuilder acquireStringBuilder() {
        StringBuilder sb = STRING_BUILDER_POOL.poll();
        if (sb == null) {
            sb = new StringBuilder(256);
        } else {
            sb.setLength(0);
        }
        return sb;
    }

    private static void releaseStringBuilder(StringBuilder sb) {
        if (STRING_BUILDER_POOL.size() < STRING_BUILDER_POOL_SIZE) {
            sb.setLength(0);
            STRING_BUILDER_POOL.offer(sb);
        }
    }

    public void drawText(PoseStack matrix, Component text, double x, double y) {
        StringBuilder sb = acquireStringBuilder();
        try {
            findStyle(sb, text);
            drawString(matrix, sb.toString(), x, y, ColorUtil.getText());
        } finally {
            releaseStringBuilder(sb);
        }
    }

    public void findStyle(StringBuilder sb, Component component) {
        Style style = component.getStyle();
        if (component.getSiblings().isEmpty()) {
            if (style.getColor() != null) sb.append(ColorUtil.formatting(style.getColor().getValue()));
            sb.append(component.getString()).append(ChatFormatting.RESET);
        } else component.toFlatList(style).forEach(text -> findStyle(sb, text));
    }

    public void drawStringWithScroll(PoseStack matrix, String text, double x, double y, float width, int color) {
        String separation = "  |  ";
        float textWidth = getStringWidth(text + separation);

        if (textWidth - width < 10) {
            drawString(matrix, text, x, y, color);
            return;
        }

        drawString(matrix, text + separation + text, x - MathUtil.textScrolling(textWidth), y, color);
    }

    private static final class TextCursor {
        private final String text;
        private final boolean applyColors;
        private final int initialColor;
        private int color;
        private int index;

        TextCursor(String text) {
            this(text, false, 0);
        }

        TextCursor(String text, boolean applyColors, int color) {
            this.text = text;
            this.applyColors = applyColors;
            this.initialColor = this.color = color;
        }

        boolean advance() {
            boolean colorFormat = false;
            boolean textColor = false;
            long decimal = -1;
            while (index < text.length()) {
                char c = text.charAt(index++);

                if (c == '§') {
                    colorFormat = true;
                    continue;
                }
                if (colorFormat) {
                    colorFormat = false;
                    if (!applyColors) continue;
                    char code = Character.toUpperCase(c);
                    if (ColorUtil.colorCodes.containsKey(code)) {
                        color = ColorUtil.colorCodes.get(code) | 0xFF000000;
                    } else if (code == 'R') {
                        color = initialColor;
                    }
                    continue;
                }
                if (c == '⏏') {
                    if (textColor && decimal >= 0 && decimal <= Integer.MAX_VALUE) {
                        color = (int) decimal | 0xFF000000;
                    }
                    decimal = -1;
                    textColor = !textColor;
                    continue;
                }
                if (textColor) {
                    // Invalid or overflowing payloads remain hidden without changing color.
                    if (applyColors && decimal <= Integer.MAX_VALUE) {
                        decimal = c >= '0' && c <= '9' ? Math.max(0, decimal) * 10 + (c - '0') : Long.MAX_VALUE;
                    }
                    continue;
                }
                return true;
            }
            return false;
        }
    }

    public void drawString(PoseStack matrix, String text, double x, double y, int color) {
        float xOffset = 0;
        float yOffset = 0;
        int lineStart = 0;
        TextCursor cursor = new TextCursor(text, true, color);
        while (cursor.advance()) {
            int i = cursor.index - 1;
            char c = text.charAt(i);
            if (c == '\n') {
                yOffset += getStringHeight(text.substring(lineStart, i)) - 2;
                xOffset = 0;
                lineStart = i + 1;
                continue;
            }

            Glyph glyph = locateGlyph(c);
            if (glyph != null) {
                if (glyph.value() != ' ') {
                    Identifier i1 = glyph.owner().bindToTexture;
                    DrawEntry entry = new DrawEntry(xOffset, yOffset, cursor.color, glyph);
                    GLYPH_PAGE_CACHE.computeIfAbsent(i1, integer -> new ObjectArrayList<>()).add(entry);
                }
                xOffset += glyph.width();
            }
        }

        if (!GLYPH_PAGE_CACHE.isEmpty()) drawGlyphs(matrix, x, y);
        clearGlyphCache();
    }

    private static String visibleText(String text) {
        if (text.indexOf('§') < 0 && text.indexOf('⏏') < 0) return text;
        StringBuilder visible = new StringBuilder(text.length());
        TextCursor cursor = new TextCursor(text);
        while (cursor.advance()) visible.append(text.charAt(cursor.index - 1));
        return visible.toString();
    }

    public void drawGradientString(PoseStack matrix, String text, double x, double y, int colorStart, int colorEnd) {
        text = visibleText(text);
        float xOffset = 0;
        float yOffset = 0;
        int lineStart = 0;
        int textLength = text.length();

        for (int i = 0; i < textLength; i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                yOffset += getStringHeight(text.substring(lineStart, i)) - 2;
                xOffset = 0;
                lineStart = i + 1;
                continue;
            }
            Glyph glyph = locateGlyph(c);
            if (glyph != null) {
                if (glyph.value() != ' ') {
                    float t = (float) i / Math.max(1, textLength - 1);
                    int color = interpolateColor(colorStart, colorEnd, t);
                    Identifier i1 = glyph.owner().bindToTexture;
                    DrawEntry entry = new DrawEntry(xOffset, yOffset, color, glyph);
                    GLYPH_PAGE_CACHE.computeIfAbsent(i1, integer -> new ObjectArrayList<>()).add(entry);
                }
                xOffset += glyph.width();
            }
        }

        if (!GLYPH_PAGE_CACHE.isEmpty()) drawGlyphs(matrix, x, y);
        clearGlyphCache();
    }

    public void drawAnimatedGradientString(PoseStack matrix, String text, double x, double y,
                                          int colorStart, int colorEnd, double waveLength, double speed) {
        ANIMATION_TIME = System.currentTimeMillis() / 1000.0;
        text = visibleText(text);

        float xOffset = 0;
        float yOffset = 0;
        int lineStart = 0;
        int textLength = text.length();

        for (int i = 0; i < textLength; i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                yOffset += getStringHeight(text.substring(lineStart, i)) - 2;
                xOffset = 0;
                lineStart = i + 1;
                continue;
            }
            Glyph glyph = locateGlyph(c);
            if (glyph != null) {
                if (glyph.value() != ' ') {
                    float t = (float) i / Math.max(1, textLength - 1);

                    double wave = Math.sin(t * waveLength - ANIMATION_TIME * speed);
                    float normalizedWave = (float) ((wave + 1.0) / 2.0);

                    int color = interpolateColor(colorStart, colorEnd, normalizedWave);
                    Identifier i1 = glyph.owner().bindToTexture;
                    DrawEntry entry = new DrawEntry(xOffset, yOffset, color, glyph);
                    GLYPH_PAGE_CACHE.computeIfAbsent(i1, integer -> new ObjectArrayList<>()).add(entry);
                }
                xOffset += glyph.width();
            }
        }

        if (!GLYPH_PAGE_CACHE.isEmpty()) drawGlyphs(matrix, x, y);
        clearGlyphCache();
    }

    public void drawAnimatedGradientString(PoseStack matrix, String text, double x, double y,
                                          int colorStart, int colorEnd) {
        drawAnimatedGradientString(matrix, text, x, y, colorStart, colorEnd, Math.PI, 5.0);
    }

    private void clearGlyphCache() {
        for (ObjectList<DrawEntry> list : GLYPH_PAGE_CACHE.values()) {
            list.clear();
        }
        GLYPH_PAGE_CACHE.clear();
    }

    private void drawGlyphs(PoseStack matrix, double x, double y) {
        matrix.pushPose();
        matrix.translate(x, y - 3F, 0);
        matrix.scale(0.5F, 0.5F, 1);
        Matrix4f matrix4f = matrix.last().pose();

        // Glyph quads join the GUI batch as plain textured quads (texture times color), in page order,
        // so they keep their place between the rectangles submitted before and after them.
        for (Identifier identifier : GLYPH_PAGE_CACHE.keySet()) {
            AbstractTexture page = Minecraft.getInstance().getTextureManager().getTexture(identifier);
            GuiBatch.Run run = GuiBatch.texture(page.getTextureView(), page.getSampler());
            for (DrawEntry drawEntry : GLYPH_PAGE_CACHE.get(identifier)) {
                Glyph glyph = drawEntry.toDraw();
                GlyphMap glyphMap = glyph.owner();

                float u1 = (float) glyph.u() / glyphMap.width;
                float v1 = (float) glyph.v() / glyphMap.height;
                float u2 = (float) (glyph.u() + glyph.width()) / glyphMap.width;
                float v2 = (float) (glyph.v() + glyph.height()) / glyphMap.height;

                run.quad(matrix4f, drawEntry.atX(), drawEntry.atY(), glyph.width(), glyph.height(), 0.0F,
                        u1, v1, u2, v2, ColorUtil.multShaderColor(drawEntry.color()), 0);
            }
        }
        // Outside a batching scope nothing would drain the batch later.
        if (!BatchedRectangle.isBatching()) BatchedRectangle.flush();
        matrix.popPose();
    }

    public void drawCenteredString(PoseStack stack, String s, double x, double y, int color) {
        drawString(stack, s, (int) (x - getStringWidth(s) / 2f), (float) y, color);
    }

    public float getStringWidth(Component text) {
        return text != null ? getStringWidth(text.getString()) : 0;
    }

    public float getStringWidth(String text) {
        float currentLine = 0;
        float maxPreviousLines = 0;
        TextCursor cursor = new TextCursor(text);
        while (cursor.advance()) {
            char c = text.charAt(cursor.index - 1);
            if (c == '\n') {
                maxPreviousLines = Math.max(currentLine, maxPreviousLines);
                currentLine = 0;
                continue;
            }

            currentLine += metrics.get(c).width();
        }

        return Math.max(currentLine, maxPreviousLines) / 2;
    }

    public float getStringHeight(Component text) {
        return getStringHeight(text.getString());
    }

    public float getStringHeight(String text) {
        float currentLine = 0;
        float previous = 0;

        String source = text.isEmpty() ? " " : text;
        TextCursor cursor = new TextCursor(source);
        while (cursor.advance()) {
            char c = source.charAt(cursor.index - 1);
            if (c == '\n') {
                currentLine = (currentLine == 0 ? metrics.get(' ').height() : currentLine);
                previous += currentLine;
                currentLine = 0;
                continue;
            }
            currentLine = Math.max(metrics.get(c).height(), currentLine);
        }

        return currentLine + previous;
    }

    /**
     * Linearly blends two ARGB colors.
     *
     * <p>The result used to be memoized in a static {@code HashMap<Long,
     * Integer>} capped at 10 000 entries. That cache boxed a fresh
     * {@code Long} key on every call (the values are far outside the
     * {@code Long.valueOf} cache range), which cost more than the two dozen
     * arithmetic ops it was avoiding, and retained up to 10 000 boxed pairs
     * for the process lifetime.
     *
     * <p>Side effect of the removal: the cache keyed on {@code t} quantized
     * to 1/100, so gradients were stepped and the value actually returned
     * depended on whichever {@code t} first landed in a bucket. They are now
     * computed continuously, i.e. slightly smoother and deterministic.
     */
    private int interpolateColor(int colorStart, int colorEnd, float t) {
        float startAlpha = (colorStart >> 24 & 255) / 255.0F;
        float startRed = (colorStart >> 16 & 255) / 255.0F;
        float startGreen = (colorStart >> 8 & 255) / 255.0F;
        float startBlue = (colorStart & 255) / 255.0F;

        float endAlpha = (colorEnd >> 24 & 255) / 255.0F;
        float endRed = (colorEnd >> 16 & 255) / 255.0F;
        float endGreen = (colorEnd >> 8 & 255) / 255.0F;
        float endBlue = (colorEnd & 255) / 255.0F;

        float alpha = startAlpha + t * (endAlpha - startAlpha);
        float red = startRed + t * (endRed - startRed);
        float green = startGreen + t * (endGreen - startGreen);
        float blue = startBlue + t * (endBlue - startBlue);

        return ((int) (alpha * 255.0F) << 24) | ((int) (red * 255.0F) << 16) | ((int) (green * 255.0F) << 8) | (int) (blue * 255.0F);
    }

    @Contract(value = "-> new", pure = true)
    public static @NotNull Identifier randomIdentifier() {
        return Identifier.fromNamespaceAndPath("phaze", "temp/" + StringUtil.randomString(32));
    }
}
