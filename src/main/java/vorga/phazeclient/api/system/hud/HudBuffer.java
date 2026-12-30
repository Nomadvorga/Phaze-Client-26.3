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

    public HudBuffer() { this(FilterMode.NEAREST); }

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
    private boolean hasContent = false;
    private int lastScreenWidth = 0;
    private int lastScreenHeight = 0;

    public void beginCapture() {
        openCapture();
    }

    public HudCapture openCapture() {
        if (capture != null && capture.isClosed()) { capture = null; hasContent = false; }
        if (capture != null) throw new IllegalStateException("HUD capture already open");
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) return null;
        int width = mc.getWindow().getWidth();
        int height = mc.getWindow().getHeight();
        if (width <= 0 || height <= 0) return null;
        BatchedRectangle.flushIfBatching();
        Render2DState state = Render2DState.capture();
        HudCapture next = new HudCapture(state, framebuffer, () -> {
            capture = null;
            hasContent = true;
        }, () -> { capture = null; hasContent = false; });
        try {
            if (framebuffer.resize(width, height) || lastScreenWidth != width || lastScreenHeight != height) {
                lastScreenWidth = width;
                lastScreenHeight = height;
                hasContent = false;
            }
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

    public boolean hasContent() {
        return hasContent;
    }

    public boolean queueCached(vorga.phazeclient.api.system.gfx.PhazeGraphics context, HudCachedTransform captured, float x, float y, float scale) {
        if (context == null) return false;
        vorga.phazeclient.api.system.shape.batched.GuiBatch.use(context);
        vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
        return drawCached(captured, x, y, scale);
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
    }

    public void cleanup() {
        abortCapture();
        invalidate();
        lastScreenWidth = lastScreenHeight = 0;
        framebuffer.close();
        hasContent = false;
    }
}
