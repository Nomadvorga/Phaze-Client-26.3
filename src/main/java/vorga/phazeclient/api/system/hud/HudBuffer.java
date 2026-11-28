package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

public class HudBuffer {
    private static final Set<HudBuffer> BUFFERS = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private HudCapture capture;

    private final FilterMode textureFilter;
    private final HudAnimationRefreshClock refreshClock = new HudAnimationRefreshClock(60);

    public HudBuffer() { this(FilterMode.NEAREST); }

    /** Only the isolated editor texture uses linear filtering for fractional translation/resize. */
    public HudBuffer(FilterMode textureFilter) {
        this.textureFilter = textureFilter;
        BUFFERS.add(this);
    }

    public static void cleanupAll() {
        RuntimeException failure = null;
        for (HudBuffer buffer : BUFFERS.toArray(HudBuffer[]::new)) {
            try { buffer.cleanup(); } catch (RuntimeException e) {
                if (failure == null) failure = e; else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
    }

    public static void abortAllCaptures() {
        HudCapture.abortAll();
    }

    private final PhazeOffscreen framebuffer = new PhazeOffscreen("Phaze HUD cache");
    private long lastRenderTimeMs = 0;
    private long lastLogicUpdateTimeMs = 0;
    private long lastDataUpdateTimeMs = 0;
    private float accumulatedLogicDeltaSeconds = 0.0f;
    private boolean hasContent = false;
    private int lastScreenWidth = 0;
    private int lastScreenHeight = 0;

    public boolean shouldUpdate(int targetFps) {
        if (targetFps <= 0) {
            return true;
        }
        refreshClock.setFps(targetFps);
        Minecraft client = Minecraft.getInstance();
        boolean resized = client != null && client.getWindow() != null
                && (lastScreenWidth != client.getWindow().getWidth()
                || lastScreenHeight != client.getWindow().getHeight());
        return !hasContent || resized || refreshClock.due(System.nanoTime());
    }

    public float getThrottledDelta(int targetFps, float deltaSeconds) {
        if (targetFps <= 0) {
            return deltaSeconds;
        }

        long now = System.currentTimeMillis();
        long intervalMs = 1000L / targetFps;
        accumulatedLogicDeltaSeconds += deltaSeconds;
        if (lastLogicUpdateTimeMs == 0 || now - lastLogicUpdateTimeMs >= intervalMs) {
            float result = accumulatedLogicDeltaSeconds;
            accumulatedLogicDeltaSeconds = 0.0f;
            lastLogicUpdateTimeMs = now;
            return result;
        }
        return 0.0f;
    }

    public boolean shouldUpdateData(int targetFps) {
        if (targetFps <= 0) {
            return true;
        }

        long now = System.currentTimeMillis();
        long intervalMs = 1000L / targetFps;
        if (lastDataUpdateTimeMs == 0 || now - lastDataUpdateTimeMs >= intervalMs) {
            lastDataUpdateTimeMs = now;
            return true;
        }
        return false;
    }

    public void beginCapture() {
        openCapture();
    }

    public HudCapture openCapture() {
        if (capture != null) throw new IllegalStateException("HUD capture already open");
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) return null;
        int width = mc.getWindow().getWidth();
        int height = mc.getWindow().getHeight();
        if (width <= 0 || height <= 0) return null;
        BatchedRectangle.flushIfBatching();
        Render2DState state = Render2DState.capture();
        long refreshStarted = System.nanoTime();
        HudCapture next = new HudCapture(state, framebuffer, () -> {
            capture = null;
            hasContent = true;
            lastRenderTimeMs = System.currentTimeMillis();
            refreshClock.captured(refreshStarted);
        }, () -> { capture = null; hasContent = false; });
        try {
            // Native-resolution HUD caches must not soften text during composition: see sampler().
            if (framebuffer.resize(width, height) || lastScreenWidth != width || lastScreenHeight != height) {
                lastScreenWidth = width;
                lastScreenHeight = height;
                hasContent = false;
            }
            // The capture starts unclipped; the caller's clip comes back when the capture closes.
            GuiClipState.onDisable();
            framebuffer.beginCapture();
            BatchedRectangle.setRenderTargetFbHeight(height);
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

    public boolean hasContent() {
        return hasContent;
    }

    public boolean drawCached() {
        return hasContent && HudBlit.draw(framebuffer, sampler());
    }

    public boolean drawCached(HudCachedTransform captured, float x, float y, float scale) {
        return hasContent && captured != null
                && HudBlit.drawTransformed(framebuffer, sampler(), captured, x, y, scale);
    }

    private GpuSampler sampler() {
        return RenderSystem.getSamplerCache().getClampToEdge(textureFilter);
    }

    public void invalidate() {
        hasContent = false;
        refreshClock.reset();
        lastLogicUpdateTimeMs = 0;
        lastDataUpdateTimeMs = 0;
        accumulatedLogicDeltaSeconds = 0.0f;
    }

    public void cleanup() {
        abortCapture();
        invalidate();
        lastRenderTimeMs = 0L;
        lastScreenWidth = lastScreenHeight = 0;
        framebuffer.close();
        hasContent = false;
    }
}
