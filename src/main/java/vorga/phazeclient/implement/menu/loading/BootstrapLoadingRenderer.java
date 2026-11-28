package vorga.phazeclient.implement.menu.loading;

import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;

import java.io.IOException;
import java.io.InputStream;

/**
 * Resource-reload-independent loading artwork, including the very first loading frame.
 * Call on the render thread while the GUI is being extracted; the quads join the frame's GUI at
 * that point. Dimensions are real framebuffer pixels, not scaled GUI units. The shaders and font
 * atlases are bundled files, not loaded resources, so they survive resource reloads; call
 * {@link #close()} before the device is destroyed. A later render after close loads them again.
 */
public final class BootstrapLoadingRenderer {
    private static BootstrapLoadingRenderer instance;

    /** Framebuffer pixels to GUI units. */
    private final Matrix4f pixels = new Matrix4f();
    private LoadingFont bold;
    private LoadingFont medium;

    private BootstrapLoadingRenderer() { }

    /** Progress and alpha are clamped to [0, 1]; minimized (zero-sized) targets are skipped. */
    public static void render(int framebufferWidth, int framebufferHeight, float progress, float alpha) {
        if (!Float.isFinite(progress) || !Float.isFinite(alpha)) {
            throw new IllegalArgumentException("Bootstrap loading progress and alpha must be finite");
        }
        if (framebufferWidth <= 0 || framebufferHeight <= 0) return;
        alpha = clamp(alpha, 0, 1);
        if (alpha == 0) return;
        if (instance == null) {
            BootstrapLoadingRenderer renderer = new BootstrapLoadingRenderer();
            try {
                renderer.initialize();
                instance = renderer;
            } catch (IOException | RuntimeException | Error exception) {
                renderer.release();
                throw new IllegalStateException("Failed to initialize independent Phaze loading renderer", exception);
            }
        }
        instance.draw(framebufferWidth, framebufferHeight, clamp(progress, 0, 1), alpha);
    }

    /** Idempotent. Must run on the render thread, outside a render call. */
    public static void close() {
        if (instance == null) return;
        instance.release();
        instance = null;
    }

    private void initialize() throws IOException {
        bold = LoadingFont.load("bold", "PHAZE");
        medium = LoadingFont.load("medium", "CLIENT");
    }

    private void draw(int width, int height, float progress, float alpha) {
        float guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        pixels.scaling(1.0F / guiScale, 1.0F / guiScale, 1.0F);
        rectangle(0, 0, width, height, 0, 79 / 255.0F, 157 / 255.0F, 118 / 255.0F, alpha, 0, 0);

        // Same responsive proportions/limits as SplashOverlayMixin, in framebuffer coordinates.
        float titleSize = Math.min(clamp(height * 0.16F, 32, 180), width * 0.7F / bold.width);
        float subtitleSize = titleSize * 0.36F;
        float gap = Math.max(2, titleSize * 0.035F);
        float logoHeight = titleSize + gap + subtitleSize;
        float logoTop = height * 0.46F - logoHeight / 2;
        word(bold, titleSize, width, logoTop, titleSize, alpha);
        word(medium, subtitleSize, width, logoTop + titleSize + gap, subtitleSize, alpha);

        float barWidth = Math.min(width, Math.max(32, Math.min(width - 48, Math.max(220, width * 0.52F))));
        float barHeight = Math.min(height, clamp(height * 0.009F, 6, 12) + 4.0F);
        float barX = (width - barWidth) / 2;
        float barY = Math.min(height - barHeight, height * 0.82F);
        rectangle(barX, barY, barWidth, barHeight, barHeight / 2,
                1, 1, 1, alpha * 0.20F, alpha * 0.75F, Math.min(1, barHeight / 4));
        if (progress > 0) {
            float fillWidth = barWidth * progress;
            rectangle(barX, barY, fillWidth, barHeight, Math.min(fillWidth, barHeight) / 2,
                    1, 1, 1, alpha, 0, 0);
        }
    }

    private void word(LoadingFont font, float size, int screenWidth, float boxTop, float boxHeight, float alpha) {
        float x = (screenWidth - font.width * size) / 2 - font.left * size;
        float baseline = boxTop + (boxHeight - font.height * size) / 2 - font.top * size;
        float[] params = {font.atlasWidth, font.atlasHeight, font.range, alpha};
        for (LoadingFont.Glyph glyph : font.glyphs) {
            PhazeQuad.submitTextured(PhazePipelines.LOADING_MSDF, pixels, x + glyph.x() * size, baseline + glyph.y() * size,
                    glyph.width() * size, glyph.height() * size,
                    glyph.u(), glyph.v(), glyph.u() + glyph.uw(), glyph.v() + glyph.vh(),
                    font.texture().getTextureView(), font.texture().getSampler(), params);
        }
    }

    private void rectangle(float x, float y, float width, float height, float radius,
                           float red, float green, float blue, float alpha, float borderAlpha, float borderWidth) {
        PhazeQuad.submitTextured(PhazePipelines.LOADING_ROUNDED, pixels, x, y, width, height, 0, 0, 1, 1, null, null,
                new float[]{red, green, blue, alpha, 1, 1, 1, borderAlpha, width, height, radius, borderWidth});
    }

    private void release() {
        if (bold != null) bold.close();
        if (medium != null) medium.close();
    }

    static InputStream resource(String path) throws IOException {
        InputStream stream = BootstrapLoadingRenderer.class.getResourceAsStream(path);
        if (stream == null) throw new IOException("Missing bundled loading resource: " + path);
        return stream;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
