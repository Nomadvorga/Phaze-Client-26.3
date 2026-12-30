package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;

public final class BatchedHudBuffer {
    public static final BatchedHudBuffer INSTANCE = new BatchedHudBuffer();

    private final PhazeOffscreen fbo = new PhazeOffscreen("Phaze batched HUD cache");
    private int lastWidth = -1;
    private int lastHeight = -1;
    private final HudAnimationRefreshClock refreshClock = new HudAnimationRefreshClock();
    private boolean dirty = true;
    private boolean eventDriven;
    private java.util.List<HudBlurPlanner.Rect> blitRegions;
    private boolean hasContent = false;
    private int targetFps = 30;
    private HudCapture capture;

    private BatchedHudBuffer() {
    }

    public void setTargetFps(int fps) {
        this.targetFps = Math.max(1, Math.min(360, fps));

    }

    public int getTargetFps() {
        return targetFps;
    }

    public void setEventDriven(boolean value) {
        if (eventDriven == value) return;
        eventDriven = value;
        if (!value) refreshClock.reset();
    }

    public void discardContent() {
        hasContent = false; blitRegions = null; eventDriven = false; refreshClock.reset(); dirty = true;
    }

    public void setBlitRegions(java.util.List<HudBlurPlanner.Rect> regions) { blitRegions = regions; }

    public void invalidate() {
        dirty = true;
    }

    public boolean hasContent() {
        return hasContent;
    }

    public boolean shouldRefresh(boolean force) { return shouldRefresh(force, System.nanoTime()); }

    public boolean shouldRefresh(boolean force, long frameNanos) {
        Minecraft client = Minecraft.getInstance();
        boolean resized = client != null && client.getWindow() != null
                && (lastWidth != client.getWindow().getWidth()
                || lastHeight != client.getWindow().getHeight());
        if (force || dirty || !hasContent || resized) {
            return true;
        }
        return !eventDriven && refreshClock.due(frameNanos);
    }

    public boolean ensureFramebuffer() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return false;
        }
        int w = mc.getWindow().getWidth();
        int h = mc.getWindow().getHeight();
        if (w <= 0 || h <= 0) {
            return false;
        }

        if (fbo.resize(w, h) || w != lastWidth || h != lastHeight) {
            lastWidth = w;
            lastHeight = h;
            hasContent = false;
            dirty = true;
        }
        return true;
    }

    public void beginCapture(long frameNanos) { beginCapture(); }

    public void beginCapture() {
        openCapture();
    }

    public HudCapture openCapture() {
        if (capture != null && capture.isClosed()) { capture = null; dirty = true; hasContent = false; }
        if (capture != null) throw new IllegalStateException("HUD capture already open");
        BatchedRectangle.flushIfBatching();
        Render2DState state = Render2DState.capture();
        long refreshStarted = System.nanoTime();
        HudCapture next = new HudCapture(state, fbo, () -> {
            capture = null;
            hasContent = true;
            dirty = false;
            refreshClock.captured(refreshStarted);
        }, () -> {
            capture = null;
            hasContent = false;
            dirty = true;
        });
        try {
            if (!ensureFramebuffer()) {
                next.close();
                return null;
            }
            GuiClipState.onDisable();
            fbo.beginCapture();
            BatchedRectangle.setRenderTargetFbHeight(fbo.height());
            capture = next;
            return next;
        } catch (RuntimeException | Error failure) {
            try { next.close(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    public void endCapture(boolean successful) {
        if (successful) endCapture(); else abortCapture();
    }

    public boolean isCaptureActive() { return capture != null && !capture.isClosed(); }

    public void endCapture() {
        if (capture == null) return;
        capture.commit();
        capture.close();
    }

    public void abortCapture() {
        if (capture != null) capture.abort();
    }

    public void blit(vorga.phazeclient.api.system.gfx.PhazeGraphics context) {
        if (context != null) vorga.phazeclient.api.system.shape.batched.GuiBatch.use(context);
        vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
        blit();
    }

    public void blit() {
        if (hasContent) HudBlit.drawRegions(fbo, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST), blitRegions);
    }

    public void cleanup() {
        abortCapture();
        refreshClock.reset();
        hasContent = false;
        dirty = true;
        lastWidth = -1;
        lastHeight = -1;
        fbo.close();
    }
}
