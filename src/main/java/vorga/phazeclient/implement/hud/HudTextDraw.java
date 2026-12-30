package vorga.phazeclient.implement.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.locale.Language;
import net.minecraft.util.Mth;

import java.util.LinkedHashMap;
import java.util.Map;

import static vorga.phazeclient.implement.hud.HudStyle.*;

public final class HudTextDraw {
    private HudTextDraw() { }
    static final int HUD_TEXT_WIDTH_CACHE_MAX = 512;
    static final int ORDERED_TEXT_CACHE_MAX = 256;
    static final int MAX_CACHED_LENGTH = 128;
    static final Map<String, Float> HUD_TEXT_WIDTH_CACHE = cache(HUD_TEXT_WIDTH_CACHE_MAX);
    private static final Map<String, FormattedCharSequence> ORDERED_TEXT = cache(ORDERED_TEXT_CACHE_MAX);
    private static Language cachedLanguage;
    private static Font cachedRenderer;
    private static boolean cachedUnicode, cachedJapanese;
    private static long widthRevision;

    private static <T> Map<String, T> cache(int limit) {
        return new LinkedHashMap<>(limit, 0.75F, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, T> entry) { return size() > limit; }
        };
    }

    static long widthRevision() { return widthRevision; }

    public static void invalidateWidths() {
        HUD_TEXT_WIDTH_CACHE.clear();
        ORDERED_TEXT.clear();
        cachedLanguage = null;
        cachedRenderer = null;
        widthRevision++;
    }

    private static Language syncResources(Font renderer) {
        Language language = Language.getInstance();
        Minecraft client = Minecraft.getInstance();
        var options = client == null ? null : client.options;
        boolean unicode = options != null && options.forceUnicodeFont().get();
        boolean japanese = options != null && options.japaneseGlyphVariants().get();
        if (language != cachedLanguage || renderer != cachedRenderer
                || unicode != cachedUnicode || japanese != cachedJapanese) {
            if (cachedLanguage != null) invalidateWidths();
            cachedLanguage = language;
            cachedRenderer = renderer;
            cachedUnicode = unicode;
            cachedJapanese = japanese;
        }
        return language;
    }

    private static boolean plainLabel(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00A7') return false;
            switch (Character.getType(c)) {
                case Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
                     Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED -> { return false; }
            }
        }
        return true;
    }

    static float getHudTextWidth(Minecraft client, String text, float textSize) {
        syncResources(client.font);
        if (text == null || text.isEmpty() || text.length() > MAX_CACHED_LENGTH)
            return client.font.width(text) * (textSize / HUD_TEXT_SIZE);
        Float cached = HUD_TEXT_WIDTH_CACHE.get(text);
        if (cached != null) return cached * (textSize / HUD_TEXT_SIZE);
        float width = client.font.width(text);
        if (plainLabel(text)) HUD_TEXT_WIDTH_CACHE.put(text, width);
        return width * (textSize / HUD_TEXT_SIZE);
    }

    // Preserve vanilla ordering. Only plain labels are eligible for layout reuse in DrawContextBatchMixin.
    static FormattedCharSequence orderedText(Font renderer, String text) {
        Language language = syncResources(renderer);
        if (language.getClass() != ClientLanguage.class || renderer.getClass() != Font.class
                || text == null || text.isEmpty() || text.length() > MAX_CACHED_LENGTH) return null;
        FormattedCharSequence cached = ORDERED_TEXT.get(text);
        if (cached != null) return cached;
        if (!plainLabel(text)) return null;
        FormattedCharSequence ordered = new HudLabel(language.getVisualOrder(FormattedText.of(text)));
        ORDERED_TEXT.put(text, ordered);
        return ordered;
    }

    private static void draw(PhazeGraphics context, Font renderer, String text, int x, int y, int color, boolean shadow) {
        FormattedCharSequence ordered = context.getClass() == PhazeGraphics.class ? orderedText(renderer, text) : null;
        if (ordered != null) context.drawString(renderer, ordered, x, y, color, shadow);
        else context.drawString(renderer, text, x, y, color, shadow);
    }

    static void renderHudTextWithAlpha(PhazeGraphics context, Minecraft client, String text, float x, float y,
                                      float size, boolean shadow, int alpha) {
        renderHudTextColoredWithAlpha(context, client, text, x, y, size, shadow, HUD_TEXT_COLOR, alpha);
    }
    static void renderHudTextColoredWithAlpha(PhazeGraphics context, Minecraft client, String text, float x, float y,
                                             float size, boolean shadow, int rgb, int alpha) {
        if (alpha <= 0) return;
        int color = Mth.clamp(alpha, 0, 255) << 24 | rgb & 0xFFFFFF;
        if (size == HUD_TEXT_SIZE) {
            draw(context, client.font, text, Math.round(x), Math.round(y), color, shadow);
            return;
        }
        context.pose().pushPose();
        try {
            context.pose().translate(x, y, 0);
            context.pose().scale(size / HUD_TEXT_SIZE, size / HUD_TEXT_SIZE, 1);
            draw(context, client.font, text, 0, 0, color, shadow);
        } finally { context.pose().popPose(); }
    }
    static void renderHudText(PhazeGraphics context, Minecraft client, String text, float x, float y, float size, boolean shadow) {
        renderHudTextWithAlpha(context, client, text, x, y, size, shadow, 255);
    }
    static void renderHudTextColored(PhazeGraphics context, Minecraft client, String text, float x, float y,
                                    float size, boolean shadow, int rgb) {
        renderHudTextColoredWithAlpha(context, client, text, x, y, size, shadow, rgb, 255);
    }
    static void renderScaledHudText(PhazeGraphics context, Minecraft client, String text, float x, float y,
                                    float textX, float textY, float size, float scale, boolean shadow) {
        renderScaledHudTextWithAlpha(context, client, text, x, y, textX, textY, size, scale, shadow, 255);
    }
    static void renderScaledHudTextWithAlpha(PhazeGraphics context, Minecraft client, String text, float x, float y,
                                             float textX, float textY, float size, float scale, boolean shadow, int alpha) {
        context.pose().pushPose();
        try {
            context.pose().translate(x, y, 0);
            context.pose().scale(scale, scale, 1);
            renderHudTextWithAlpha(context, client, text, textX, textY, size, shadow, alpha);
        } finally { context.pose().popPose(); }
    }
    static void renderScaledHudTextColored(PhazeGraphics context, Minecraft client, String text, float x, float y,
                                           float textX, float textY, float size, float scale, boolean shadow, int rgb) {
        renderScaledHudTextColoredWithAlpha(context, client, text, x, y, textX, textY, size, scale, shadow, rgb, 255);
    }
    static void renderScaledHudTextColoredWithAlpha(PhazeGraphics context, Minecraft client, String text, float x, float y,
                                                    float textX, float textY, float size, float scale, boolean shadow, int rgb, int alpha) {
        context.pose().pushPose();
        try {
            context.pose().translate(x, y, 0);
            context.pose().scale(scale, scale, 1);
            renderHudTextColoredWithAlpha(context, client, text, textX, textY, size, shadow, rgb, alpha);
        } finally { context.pose().popPose(); }
    }
}
