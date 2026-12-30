package vorga.phazeclient.api.system.snapshot;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazeCommand;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazePass;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;
import vorga.phazeclient.api.system.gfx.PhazeTarget;
import vorga.phazeclient.api.system.hud.Render2DState;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.draw.GuiProjection;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import vorga.phazeclient.api.system.shape.implement.Rectangle;
import vorga.phazeclient.base.util.color.ColorUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class CardSnapshotCache {
    private static final Rectangle RECTANGLE = new Rectangle();
    private static final Map<Object, Snapshot> CACHE = new IdentityHashMap<>();

    private static CaptureState active = null;

    private CardSnapshotCache() {
    }

    public static final class Snapshot {
        PhazeOffscreen fbo;
        int fbWidth;
        int fbHeight;
        boolean useDepth;
        public int hash;
        public boolean populated;
        volatile boolean visible;
        volatile boolean readbackPending;
    }

    private static final class CaptureState {
        Snapshot snapshot;
        float savedTargetHeight;
        Render2DState renderState;
        GuiProjection.TargetSize targetSize;
    }

    public static Snapshot getOrCreate(Object key, int fbWidth, int fbHeight) {
        return getOrCreate(key, fbWidth, fbHeight, false);
    }

    public static Snapshot getOrCreate(
            Object key,
            int fbWidth,
            int fbHeight,
            boolean useDepth
    ) {
        if (fbWidth <= 0 || fbHeight <= 0) {
            throw new IllegalArgumentException("Snapshot framebuffer dimensions must be positive");
        }
        Snapshot snap = CACHE.computeIfAbsent(key, k -> new Snapshot());
        if (snap.fbo == null
                || snap.fbWidth != fbWidth
                || snap.fbHeight != fbHeight
                || snap.useDepth != useDepth) {
            if (active != null && active.snapshot == snap) {
                throw new IllegalStateException("Cannot resize an active snapshot");
            }
            if (snap.fbo != null && snap.useDepth != useDepth) {
                snap.fbo.close();
                snap.fbo = null;
            }
            if (snap.fbo == null) snap.fbo = new PhazeOffscreen("Phaze card snapshot", useDepth);
            snap.fbo.resize(fbWidth, fbHeight);
            snap.populated = false;
            snap.visible = false;
            snap.fbWidth = fbWidth;
            snap.fbHeight = fbHeight;
            snap.useDepth = useDepth;
        }
        return snap;
    }

    public static void invalidate(Object key) {
        Snapshot snap = CACHE.get(key);
        if (active != null && active.snapshot == snap) {
            endCapture(false);
        }
        CACHE.remove(key);
        if (snap != null && snap.fbo != null) {
            snap.fbo.close();
            snap.fbo = null;
            snap.populated = false;
            snap.visible = false;
        }
    }

    public static void clearAll() {
        endCapture(false);
        List<Snapshot> snapshots = new ArrayList<>(CACHE.values());
        CACHE.clear();
        for (Snapshot s : snapshots) {
            if (s.fbo != null) {
                s.fbo.close();
                s.fbo = null;
                s.populated = false;
                s.visible = false;
            }
        }
    }

    public static void beginCapture(Snapshot snapshot, float widthGui, float heightGui) {
        if (active != null) throw new IllegalStateException("Snapshot captures cannot be nested");
        if (!(widthGui > 0) || !(heightGui > 0) || !Float.isFinite(widthGui) || !Float.isFinite(heightGui)) {
            throw new IllegalArgumentException("Snapshot dimensions must be positive");
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || snapshot == null || snapshot.fbo == null || !snapshot.fbo.exists()) {
            return;
        }

        BatchedRectangle.flushIfBatching();

        CaptureState s = new CaptureState();
        s.snapshot = snapshot;
        s.renderState = Render2DState.capture();
        s.savedTargetHeight = BatchedRectangle.getRenderTargetFbHeight();
        active = s;
        snapshot.populated = false;
        try {
            s.targetSize = GuiProjection.targetSize(widthGui, heightGui);
            GuiClipState.onDisable();
            PhazeGfx.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            snapshot.fbo.beginCapture(PhazeOffscreen.ortho(widthGui, heightGui, 1000.0F, 21000.0F), null);
            BatchedRectangle.setRenderTargetFbHeight(snapshot.fbHeight);
        } catch (RuntimeException | Error failure) {
            try {
                endCapture(false);
            } catch (RuntimeException | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    public static void endCapture() {
        endCapture(true);
    }

    public static void endCapture(boolean completed) {
        endCapture(completed, true);
    }

    public static void endCapture(boolean completed, boolean checkVisibility) {
        if (active == null) {
            return;
        }
        CaptureState s = active;
        active = null;

        boolean flushed = false;
        try {
            if (completed) {
                BatchedRectangle.flushIfBatching();
                flushed = true;
            } else {
                BatchedRectangle.discardPending();
            }
        } finally {
            try {
                s.snapshot.fbo.endCapture(completed && flushed);
            } finally {
                try {
                    BatchedRectangle.restoreRenderTargetFbHeight(s.savedTargetHeight);
                } finally {
                    restoreCaptureState(s);
                    s.snapshot.populated = completed && flushed;
                    if (checkVisibility && s.snapshot.populated) requestVisibilityReadback(s.snapshot);
                }
            }
        }
    }

    private static void restoreCaptureState(CaptureState s) {
        try {
            if (s.targetSize != null) s.targetSize.close();
        } finally {
            s.renderState.close();
        }
    }

    public static boolean hasVisiblePixels(Snapshot snapshot) {
        return snapshot != null && snapshot.fbo != null && snapshot.visible;
    }

    public static boolean visibilityPending(Snapshot snapshot) {
        return snapshot != null && snapshot.readbackPending;
    }

    private static void requestVisibilityReadback(Snapshot snapshot) {
        if (snapshot.readbackPending || snapshot.fbo == null) return;
        GpuTextureView view = snapshot.fbo.colorView();
        if (view == null) return;
        int readWidth = Math.min(snapshot.fbWidth, 32);
        int readHeight = Math.min(snapshot.fbHeight, 32);
        int readX = (snapshot.fbWidth - readWidth) / 2;
        int readY = (snapshot.fbHeight - readHeight) / 2;
        snapshot.readbackPending = true;
        PhazeGfx.submit((PhazeCommand) (PhazeTarget target) -> {
            if (view.isClosed()) {
                snapshot.readbackPending = false;
                return;
            }
            GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Phaze snapshot readback",
                    GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) readWidth * readHeight * 4);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(view.texture(), buffer, 0L, () -> {
                boolean visible = false;
                try (GpuBufferSlice.MappedView read = buffer.map(true, false)) {
                    ByteBuffer pixels = read.data();
                    for (int i = 3; i < readWidth * readHeight * 4; i += 4) {
                        if ((pixels.get(i) & 0xFF) > 2) {
                            visible = true;
                            break;
                        }
                    }
                    snapshot.visible = visible;
                } finally {
                    buffer.close();
                    snapshot.readbackPending = false;
                }
            }, 0, readX, readY, readWidth, readHeight);
        });
    }

    public static void blit(PhazeGraphics context, Snapshot snapshot, float x, float y, float widthGui, float heightGui, float alpha) {
        blitSaturation(context, snapshot, x, y, widthGui, heightGui, alpha, -1.0F);
    }

    public static void blitSaturation(PhazeGraphics context, Snapshot snapshot, float x, float y,
                                      float widthGui, float heightGui, float alpha, float saturation) {
        blitSaturation(context, snapshot, x, y, widthGui, heightGui, alpha, saturation, 0.0F);
    }

    public static void blitSaturation(PhazeGraphics context, Snapshot snapshot, float x, float y,
                                      float widthGui, float heightGui, float alpha, float saturation, float cornerRadius) {
        GpuTextureView view = contentView(snapshot);
        if (view == null) {
            return;
        }

        BatchedRectangle.flushIfBatching();

        Matrix4f matrix = context.pose().last().pose();

        int alphaByte = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
        int color = (alphaByte << 24) | 0x00FFFFFF;

        if (saturation < 0) {
            PhazeQuad.submitTextured(PhazePipelines.TEXTURED, matrix, x, y, widthGui, heightGui, 0.0F, 1.0F, 1.0F, 0.0F,
                    view, linear(), textureParams(color));
        } else {
            float[] modulator = PhazeGfx.getShaderColor();
            PhazeQuad.submitTextured(PhazePipelines.SNAPSHOT_SATURATION, matrix, x, y, widthGui, heightGui,
                    0.0F, 1.0F, 1.0F, 0.0F, view, linear(), new float[]{
                            modulator[0], modulator[1], modulator[2], modulator[3] * ColorUtil.alphaf(color),
                            saturation, cornerRadius, 0.0F, 0.0F});
        }
    }

    public static void blitPremultiplied(PhazeGraphics context, Snapshot snapshot, float x, float y,
                                         float widthGui, float heightGui, float alpha) {
        GpuTextureView view = contentView(snapshot);
        if (view == null) {
            return;
        }
        BatchedRectangle.flushIfBatching();

        Matrix4f matrix = context.pose().last().pose();
        int channel = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
        int color = channel << 24 | channel << 16 | channel << 8 | channel;

        PhazeQuad.submitTextured(PhazePipelines.TEXTURED_PREMULTIPLIED_QUAD, matrix, x, y, widthGui, heightGui, 0.0F, 1.0F, 1.0F, 0.0F,
                view, linear(), textureParams(color));
    }

    public static void blitRounded(
            PhazeGraphics context,
            Snapshot snapshot,
            float x,
            float y,
            float widthGui,
            float heightGui,
            float alpha,
            float round,
            int backgroundColor
    ) {
        GpuTextureView view = contentView(snapshot);
        if (view == null) {
            return;
        }

        BatchedRectangle.flushIfBatching();
        RECTANGLE.render(ShapeProperties.create(context.pose(), x, y, widthGui, heightGui)
                .round(round)
                .color(backgroundColor)
                .build());
        BatchedRectangle.flushIfBatching();

        Matrix4f matrix = context.pose().last().pose();
        int alphaByte = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
        int color = (alphaByte << 24) | 0x00FFFFFF;

        PhazeQuad.submitTextured(PhazePipelines.TEXTURED_MASKED, matrix, x, y, widthGui, heightGui, 0.0F, 1.0F, 1.0F, 0.0F,
                view, linear(), textureParams(color));
    }

    private static GpuTextureView contentView(Snapshot snapshot) {
        return snapshot == null || snapshot.fbo == null || !snapshot.populated ? null : snapshot.fbo.colorView();
    }

    private static GpuSampler linear() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
    }

    private static float[] textureParams(int color) {
        float[] modulator = PhazeGfx.getShaderColor();
        return new float[]{
                ColorUtil.redf(color), ColorUtil.greenf(color), ColorUtil.bluef(color), ColorUtil.alphaf(color),
                modulator[0], modulator[1], modulator[2], modulator[3]
        };
    }

    public static void copyRegionFromFramebuffer(Snapshot snapshot, RenderTarget source, int srcX, int srcY, int srcWidth, int srcHeight) {
        if (snapshot == null || snapshot.fbo == null || source == null || srcWidth <= 0 || srcHeight <= 0) {
            return;
        }
        GpuTextureView from = source.getColorTextureView();
        GpuTextureView to = snapshot.fbo.colorView();
        if (from == null || to == null) {
            return;
        }

        BatchedRectangle.flushIfBatching();
        PhazePass.copy(from, linear(), srcX, srcY, srcWidth, srcHeight, to, 0, 0, snapshot.fbWidth, snapshot.fbHeight);
        snapshot.populated = true;
    }
}
