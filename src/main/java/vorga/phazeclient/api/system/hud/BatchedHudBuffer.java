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
