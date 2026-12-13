package vorga.phazeclient.implement.menu.loading;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.lwjgl.system.MemoryUtil;
import vorga.phazeclient.api.system.cache.ClientAssetCache;
import vorga.phazeclient.api.system.font.msdf.FontData;
import vorga.phazeclient.api.system.gfx.PhazeTextures;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/** Reusable text layouts, backed by independently owned, persistently cached atlas pixels. */
final class LoadingFont {
    record Glyph(float x, float y, float width, float height, float u, float v, float uw, float vh) { }
    record Layout(Glyph[] glyphs, float left, float top, float width, float height) { }

    final Glyph[] glyphs;
    final float left;
    final float top;
    final float width;
    final float height;
    final float range;
    final int atlasWidth;
    final int atlasHeight;
    private DynamicTexture texture;

    private final Map<Integer, FontData.GlyphData> byCodepoint = new HashMap<>();
    private final Map<Long, Float> kerning = new HashMap<>();
    private final Map<String, Layout> layouts = new HashMap<>();

    private LoadingFont(FontData data, String word) {
        atlasWidth = (int) data.atlas().width();
        atlasHeight = (int) data.atlas().height();
        range = data.atlas().range();
        if (atlasWidth <= 0 || atlasHeight <= 0 || !Float.isFinite(range) || range <= 0) {
            throw new IllegalArgumentException("Invalid loading atlas");
        }
        for (var glyph : data.glyphs()) byCodepoint.put(glyph.unicode(), glyph);
        if (data.kernings() != null) for (var pair : data.kernings()) {
            kerning.put(pairKey(pair.leftChar(), pair.rightChar()), pair.advance());
        }
        Layout layout = layout(word);
        glyphs = layout.glyphs(); left = layout.left(); top = layout.top();
        width = layout.width(); height = layout.height();
    }

    Layout layout(String word) {
        return layouts.computeIfAbsent(word, this::createLayout);
    }

    private Layout createLayout(String word) {
        var glyphs = new ArrayList<Glyph>();
        float pen = 0, minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < word.length(); i++) {
            int codepoint = word.charAt(i);
            var glyph = byCodepoint.get(codepoint);
            if (glyph == null) throw new IllegalArgumentException("Missing glyph '" + word.charAt(i) + "'");
            if (i > 0) pen += kerning.getOrDefault(pairKey(word.charAt(i - 1), codepoint), 0.0F);
            var plane = glyph.planeBounds();
            var uv = glyph.atlasBounds();
            if (plane == null || uv == null) { pen += glyph.advance(); continue; }
            float x = pen + plane.left();
            float y = -plane.top();
            float w = plane.right() - plane.left();
            float h = plane.top() - plane.bottom();
            // NativeImage rows are top-down; JSON atlas coordinates are bottom-up.
            glyphs.add(new Glyph(x, y, w, h, uv.left() / atlasWidth,
                    1.0F - uv.top() / atlasHeight,
                    (uv.right() - uv.left()) / atlasWidth,
                    (uv.top() - uv.bottom()) / atlasHeight));
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x + w);
            maxY = Math.max(maxY, y + h);
            pen += glyph.advance();
        }
        if (glyphs.isEmpty()) return new Layout(new Glyph[0], 0, 0, 0, 0);
        return new Layout(glyphs.toArray(Glyph[]::new), minX, minY, maxX - minX, maxY - minY);
    }

    static LoadingFont load(String name, String word) throws IOException {
        String base = "/assets/minecraft/msdf/" + name;
        LoadingFont font;
        try (InputStream stream = BootstrapLoadingRenderer.resource(base + ".json")) {
            font = new LoadingFont(FontData.loadCached("bootstrap/" + name, stream.readAllBytes()), word);
        } catch (RuntimeException | IOException exception) {
            throw new IOException("Cannot read bootstrap MSDF metadata " + base + ".json", exception);
        }
        NativeImage image = null;
        try {
            int length = Math.multiplyExact(Math.multiplyExact(font.atlasWidth, font.atlasHeight), 4);
            var cache = ClientAssetCache.get();
            String key = "loading-atlas/" + name;
            byte[] rgba = cache.read(key, "rgba-v1");
            if (rgba != null && rgba.length == length) {
                image = new NativeImage(font.atlasWidth, font.atlasHeight, false);
                MemoryUtil.memByteBuffer(image.getPointer(), length).put(rgba);
            } else {
                try (InputStream stream = BootstrapLoadingRenderer.resource(base + ".png")) {
                    image = NativeImage.read(stream);
                }
                if (image.getWidth() != font.atlasWidth || image.getHeight() != font.atlasHeight) {
                    throw new IOException("Atlas dimensions disagree with JSON: " + base);
                }
                rgba = new byte[length];
                MemoryUtil.memByteBuffer(image.getPointer(), length).get(rgba);
                cache.write(key, "rgba-v1", rgba);
            }
            // Linear RGBA8 is essential: sRGB decoding would corrupt the distance field.
            font.texture = PhazeTextures.dynamic("Phaze loading atlas " + name, image, true, true);
            return font;
        } catch (RuntimeException | IOException | Error exception) {
            if (font.texture != null) font.close();
            else if (image != null) image.close();
            throw new IOException("Cannot upload bootstrap MSDF atlas " + base + ".png", exception);
        }
    }

    DynamicTexture texture() {
        return texture;
    }

    void close() {
        if (texture != null) texture.close();
        texture = null;
    }

    private static long pairKey(int first, int second) {
        return ((long) first << 32) | (second & 0xFFFFFFFFL);
    }
}
