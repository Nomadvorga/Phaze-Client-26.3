package vorga.phazeclient.api.system.font.msdf;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazeGui;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.api.system.shape.batched.GuiDrawStats;

public final class MsdfRenderer {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final Logger LOGGER = LoggerFactory.getLogger("PhazeMsdfText");
    private static Throwable lastFailure;

    private MsdfRenderer() {
    }

    public static void renderText(MsdfFont font, String text, float size, int color, Matrix4f matrix, float x, float y, float z) {
        renderText(font, text, size, color, matrix, x, y, z, MsdfTextMetrics.DEFAULT_THICKNESS, 0.5F);
    }

    public static void renderText(MsdfFont font, String text, float size, int color, Matrix4f matrix, float x, float y, float z, float thickness, float smoothness) {
        render(font, text, size, color, matrix, x, y, z, thickness, smoothness, 0, 0, 0, 0, 0);
    }

    /** One glyph submission with a continuous per-fragment fade, not repeated scissor bands. */
    public static void renderTextFaded(MsdfFont font, String text, float size, int color, Matrix4f matrix,
                                       float x, float y, float z, float left, float right,
                                       float fadeWidth, float leftStrength, float rightStrength) {
        render(font, text, size, color, matrix, x, y, z, MsdfTextMetrics.DEFAULT_THICKNESS, 0.5F,
                left, right, fadeWidth, leftStrength, rightStrength);
    }

    public static boolean isUsingFallback() {
        return lastFailure != null;
    }

    /** Last diagnostic, retained until resource reload so failures are not silently permanent. */
    public static Throwable getLastFailure() {
        return lastFailure;
    }

    public static void onResourcesReloaded() {
        RenderSystem.assertOnRenderThread();
        if (lastFailure != null) LOGGER.info("Resources reloaded; retrying MSDF text rendering");
        lastFailure = null;
        PhazePipelines.onResourcesReloaded();
        GuiBatch.onResourcesReloaded();
    }

    static void reportFailure(Exception failure) {
        if (lastFailure == null) {
            lastFailure = failure;
            LOGGER.error("MSDF text rendering failed; using sized vanilla text until resources reload (F3+T)", failure);
        }
    }

    private static void render(MsdfFont font, String text, float size, int color, Matrix4f matrix,
                               float x, float y, float z, float thickness, float smoothness,
                               float left, float right, float fadeWidth, float leftStrength, float rightStrength) {
        if (text == null || text.isEmpty() || (color >>> 24) == 0 || !Float.isFinite(size) || size <= 0) return;
        RenderSystem.assertOnRenderThread();
        if (isUsingFallback() || font == null || !GuiBatch.isAvailable()) {
            // The fallback is a vanilla text element, so what the batch holds has to land below it.
            BatchedRectangle.flushIfBatching();
            fallback(font, text, size, thickness, color, matrix, x, y, z);
            return;
        }

        if (MsdfBatch.canDefer()) {
            defer(font, text, size, color, matrix, x, y, z, thickness, smoothness,
                    left, right, fadeWidth, leftStrength, rightStrength);
            return;
        }

        // Text must paint over all previously submitted rectangles.
        BatchedRectangle.flushIfBatching();
        GuiDrawStats.msdfDraws++;

        try {
            // Outside a scope the string is a batch of its own: the batch's MSDF branch is the
            // text shader with its per-draw uniforms carried per glyph.
            defer(font, text, size, color, matrix, x, y, z, thickness, smoothness,
                    left, right, fadeWidth, leftStrength, rightStrength);
            BatchedRectangle.flush();
        } catch (Exception failure) {
            reportFailure(failure);
            fallback(font, text, size, thickness, color, matrix, x, y, z);
        }
    }

    /** Appends the string to the shared GUI batch. */
    private static void defer(MsdfFont font, String text, float size, int color, Matrix4f matrix,
                              float x, float y, float z, float thickness, float smoothness,
                              float left, float right, float fadeWidth, float leftStrength, float rightStrength) {
        float penX = x - MsdfTextMetrics.PEN_OFFSET_X;
        float baseline = y + size * MsdfTextMetrics.BASELINE_EM;
        float spacing = thickness * 0.5F * size;
        GuiBatch.Run run = MsdfBatch.begin(font.getTextureView(), font.getSampler(), font.getAtlas().range(), thickness, smoothness,
                left, right, Math.max(0.0F, fadeWidth), leftStrength, rightStrength);
        try {
            font.applyGlyphs(matrix, run, text, size, spacing, 0.0F, penX, baseline, z, color);
        } catch (RuntimeException | Error failure) {
            // A partially written quad would corrupt every later quad of this batch.
            BatchedRectangle.discardPending();
            throw failure;
        }
    }

    /** Sized vanilla text in the string's place. It is a GUI element, so it exists only while the GUI is extracted. */
    private static void fallback(MsdfFont font, String text, float size, float thickness, int color,
                                 Matrix4f matrix, float x, float y, float z) {
        Font textRenderer = MC.font;
        // Vanilla draws alpha below 4 as opaque.
        if (textRenderer == null || (color >>> 24) < 4 || !PhazeGui.isExtracting()) return;
        float scaleY = MsdfTextMetrics.fallbackScaleY(size, textRenderer.lineHeight);
        float targetWidth = font == null ? 0 : font.getRenderedWidth(text, size, thickness);
        float scaleX = MsdfTextMetrics.fallbackScaleX(targetWidth, textRenderer.width(text), scaleY);
        Matrix4f scaled = new Matrix4f(matrix).translate(x, y, z).scale(scaleX, scaleY, 1);
        Matrix3x2f pose = new Matrix3x2f(scaled.m00(), scaled.m01(), scaled.m10(), scaled.m11(), scaled.m30(), scaled.m31());
        GuiRenderState state = MC.gameRenderer.gameRenderState().guiRenderState;
        state.addText(new GuiTextRenderState(textRenderer, FormattedCharSequence.forward(text, Style.EMPTY), pose,
                0, 0, color, 0, false, false, PhazeGraphics.clipArea()));
    }

}
