package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;

/**
 * Single global texture that captures all of our 2D HUD rendering and is drawn back onto the main
 * target. Modeled after Exordium's BufferedComponent: one capture per refresh interval, the cached
 * texture on skipped frames.
 */
public final class BatchedHudBuffer {
    public static final BatchedHudBuffer INSTANCE = new BatchedHudBuffer();

    private final PhazeOffscreen fbo = new PhazeOffscreen("Phaze batched HUD cache");
    private int lastWidth = -1;
    private int lastHeight = -1;
    private final HudAnimationRefreshClock refreshClock = new HudAnimationRefreshClock(30);
    private boolean dirty = true;
    private boolean hasContent = false;
    private int targetFps = 30;
    private HudCapture capture;

    private BatchedHudBuffer() {
    }

    public void setTargetFps(int fps) {
        this.targetFps = Math.max(1, Math.min(360, fps));
        refreshClock.setFps(this.targetFps);
    }

    public int getTargetFps() {
        return targetFps;
    }

    public void invalidate() {
        dirty = true;
    }

    public boolean hasContent() {
        return hasContent;
    }

    public boolean shouldRefresh(boolean force) {
        Minecraft client = Minecraft.getInstance();
        boolean resized = client != null && client.getWindow() != null
                && (lastWidth != client.getWindow().getWidth()
                || lastHeight != client.getWindow().getHeight());
        if (force || dirty || !hasContent || resized) {
            return true;
        }
        return refreshClock.due(System.nanoTime());
    }

    /**
     * Allocates / resizes the texture if the window size changed. Returns {@code true} if it is
     * ready to use, {@code false} on invalid window state.
     */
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

    public void beginCapture() {
        openCapture();
    }

    /** Null on an invalid/minimized window. The scope restores state even if allocation/clear fails. */
    public HudCapture openCapture() {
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
            // The capture starts unclipped: a clip left open by the caller must not cut the cached HUD.
            // The texture itself is cleared when the committed capture is replayed.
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

    public void endCapture() {
        if (capture == null) return;
        capture.commit();
        capture.close();
    }

    public void abortCapture() {
        if (capture != null) capture.abort();
    }

    /**
     * Draws the cached HUD texture onto the current target using premultiplied alpha. Safe to call
     * every frame. Nearest filtering: this is a full-resolution HUD cache, not a blur surface, and
     * text and 1px HUD strokes have to stay crisp.
     */
    public void blit() {
        if (hasContent) HudBlit.draw(fbo, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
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
