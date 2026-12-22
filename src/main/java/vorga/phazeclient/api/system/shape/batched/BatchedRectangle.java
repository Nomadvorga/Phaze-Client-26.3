package vorga.phazeclient.api.system.shape.batched;

import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.joml.Vector4i;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.hud.Render2DState;
import vorga.phazeclient.base.util.color.ColorUtil;

public final class BatchedRectangle {
    private static int scopeDepth = 0;
    private static boolean enabled = true;
    private static boolean flushing;
    private static Render2DState scopeState;
    private static int stateScopeDepth;
    private static final Vector3f SCRATCH_BASE_POS = new Vector3f();
    private static final Vector3f SCRATCH_SIZE = new Vector3f();
    private static final Vector4f SCRATCH_RADIUS = new Vector4f();

    private static float renderTargetFbHeightOverride = -1.0F;

    private BatchedRectangle() {
    }

    public static void beginScope() {
        if (stateScopeDepth == 0) scopeState = Render2DState.join();
        stateScopeDepth++;
        if (!GuiBatch.isAvailable() || (!enabled && scopeDepth == 0)) {
            return;
        }
        scopeDepth++;
    }

    public static void endScope() {
        if (stateScopeDepth <= 0) return;
        try {
            if (scopeDepth > 0 && --scopeDepth == 0) flush();
        } finally {
            if (--stateScopeDepth == 0) {
                Render2DState state = scopeState;
                scopeState = null;
                state.close();
            }
        }
    }

    public static boolean isBatching() {
        return scopeDepth > 0;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static void flushIfBatching() {
        if (isBatching()) {
            flush();
        }
    }

    public static void setRenderTargetFbHeight(float fbHeight) {
        flushIfBatching();
        renderTargetFbHeightOverride = fbHeight;
    }

    public static void clearRenderTargetFbHeight() {
        try {
            flushIfBatching();
        } finally {
            renderTargetFbHeightOverride = -1.0F;
        }
    }

    public static float getRenderTargetFbHeight() { return renderTargetFbHeightOverride; }

    public static void restoreRenderTargetFbHeight(float height) { renderTargetFbHeightOverride = height; }

    public static void discardPending() {
        GuiBatch.discard();
    }

    public static void cleanup() {
        try {
            discardPending();
        } finally {
            scopeDepth = 0;
            stateScopeDepth = 0;
            renderTargetFbHeightOverride = -1.0F;
            Render2DState state = scopeState;
            scopeState = null;
            if (state != null) state.close();
        }
    }

    public static float getActiveFbHeight() {
        if (renderTargetFbHeightOverride > 0.0F) {
            return renderTargetFbHeightOverride;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return 0.0F;
        }
        return mc.getWindow().getHeight();
    }

    public static boolean isFlushing() {
        return flushing;
    }

    public static void flushForForeignDraw() {
        if (flushing || !isBatching() || !GuiBatch.hasPending()) return;
        try (Render2DState state = Render2DState.capture()) {
            flush();
        }
    }

    public static void flush() {
        if (flushing) return;
        flushing = true;
        try (Render2DState state = Render2DState.join()) {
            GuiBatch.draw();
        } finally {
            flushing = false;
        }
    }

    public static void submit(ShapeProperties shape) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return;
        }

        float scale = (float) mc.getWindow().getGuiScale();
        float windowHeight = renderTargetFbHeightOverride > 0.0F
                ? renderTargetFbHeightOverride
                : mc.getWindow().getHeight();
        float globalAlpha = PhazeGfx.getShaderColor()[3];

        Matrix4f matrix = shape.getMatrix().last().pose();
        Vector3f basePos = matrix.transformPosition(shape.getX(), shape.getY(), 0, SCRATCH_BASE_POS).mul(scale);
        Vector3f sizeVec = matrix.getScale(SCRATCH_SIZE).mul(scale);

        float scaledWidth = shape.getWidth() * sizeVec.x;
        float scaledHeight = shape.getHeight() * sizeVec.y;

        float baseX = basePos.x;
        float baseY = windowHeight - scaledHeight - basePos.y;

        Vector4f radius = SCRATCH_RADIUS.set(shape.getRound()).mul(sizeVec.y);
        float softness = Math.max(0.0F, shape.getSoftness());

        Vector4i colors = shape.getColor();
        int color1 = ColorUtil.multAlpha(colors.x, globalAlpha);
        int color2 = ColorUtil.multAlpha(colors.y, globalAlpha);
        int color3 = ColorUtil.multAlpha(colors.z, globalAlpha);
        int color4 = ColorUtil.multAlpha(colors.w, globalAlpha);
        int outlineColor = ColorUtil.multAlpha(shape.getOutlineColor(), globalAlpha);

        try {
            float pixelScale = Math.max(1.0E-4F, Math.min(Math.abs(sizeVec.x), Math.abs(sizeVec.y)));
            float geometryPad = Math.max(softness, Math.max(1.0F, softness) / pixelScale);
            GuiBatch.rect(matrix, shape.getX() - geometryPad / 2.0F, shape.getY() - geometryPad / 2.0F,
                    shape.getWidth() + geometryPad, shape.getHeight() + geometryPad,
                    color2, color4, color1, color3,
                    baseX, baseY, scaledWidth, scaledHeight,
                    radius.x, radius.y, radius.z, radius.w,
                    shape.getThickness(), softness, outlineColor);
        } catch (RuntimeException | Error failure) {
            discardPending();
            throw failure;
        }
    }
}
