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
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import vorga.phazeclient.api.system.shape.implement.Rectangle;
import vorga.phazeclient.base.util.color.ColorUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-component snapshot cache: a heavy GUI component draws its content into its own texture once and
 * draws that texture on later frames for as long as its visual state has not changed. Used by cosmetic
 * previews; module cards have it switched off in {@code ModuleComponent}.
 *
 * <h3>Cache key</h3>
 *
 * Entries are keyed by object identity. Freshness is the caller's business: it stores a hash of every
 * visual input in {@link Snapshot#hash}, skips the cache while animations run, and calls
 * {@link #invalidate} or {@link #clearAll} on lifecycle events (category switch, resize, theme change).
 *
 * <h3>Capture</h3>
 *
 * Between {@link #beginCapture} and {@link #endCapture} the component draws as usual, mod draws and
 * vanilla elements alike, in a card-local coordinate system: {@code (0,0)-(widthGui, heightGui)} fills
 * the texture, y down. The caller translates its pose so the card's corner is the origin. The capture
 * starts unclipped, with a white shader color; what it changed is put back when it ends. The draws are
 * recorded, so the texture is filled later in the frame, when the GUI is drawn (see {@link PhazeOffscreen}).
 *
 * <h3>Limitations</h3>
 *
 * <ul>
 *   <li>A depth attachment exists only when asked for in {@link #getOrCreate(Object, int, int, boolean)}.</li>
 *   <li>Components that sample the screen behind them (blur backdrops) cannot be cached.</li>
 *   <li>Content that changes every frame defeats the cache.</li>
 * </ul>
 */
public final class CardSnapshotCache {
    private static final Rectangle RECTANGLE = new Rectangle();
    /** By identity: two components showing the same module each get their own texture. */
    private static final Map<Object, Snapshot> CACHE = new IdentityHashMap<>();

    /** The open capture; captures of this cache do not nest. */
    private static CaptureState active = null;

    private CardSnapshotCache() {
    }

    public static final class Snapshot {
        PhazeOffscreen fbo;
        int fbWidth;
        int fbHeight;
        boolean useDepth;
        /** {@code hash} is the caller's; {@code populated} is set when a capture completes. */
        public int hash;
        public boolean populated;
        /** Result of the last readback of this snapshot's content; see {@link #hasVisiblePixels}. */
        volatile boolean visible;
        volatile boolean readbackPending;
    }

    /** What the open capture puts back when it ends. */
    private static final class CaptureState {
        Snapshot snapshot;
        float savedTargetHeight;
        Render2DState renderState;
    }

    /**
     * The entry for {@code key} with a texture of the given size. A new or resized texture has
     * {@code populated} cleared; {@link Snapshot#hash} survives a resize.
     */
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

    /** Drops the entry for {@code key} and releases its texture. */
    public static void invalidate(Object key) {
        Snapshot snap = CACHE.get(key);
        if (active != null && active.snapshot == snap) {
            throw new IllegalStateException("Cannot delete an active snapshot");
        }
        CACHE.remove(key);
        if (snap != null && snap.fbo != null) {
            snap.fbo.close();
            snap.fbo = null;
            snap.populated = false;
            snap.visible = false;
        }
    }

    /** Drops every entry: palette change, category switch, window or scale resize. */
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

    /**
     * Starts drawing into the snapshot, {@code widthGui} x {@code heightGui} GUI units filling its texture.
     * Does nothing when the snapshot has no texture. Pair with {@link #endCapture} in a finally block.
     */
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
            GuiClipState.onDisable();
            PhazeGfx.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            // Card-local projection: the card's top-left is the origin and its GUI size fills the texture. The
            // model-view stays the one of the GUI pass that replays the capture, as it was when this drew at once.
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

    /** An interrupted/failed capture must never become a reusable snapshot. */
    public static void endCapture(boolean completed) {
        if (active == null) {
            return;
        }
        CaptureState s = active;
        active = null;

        boolean flushed = false;
        try {
            BatchedRectangle.flushIfBatching();
            flushed = true;
        } finally {
            try {
                // After the batch: a completed capture takes what was just flushed with it.
                s.snapshot.fbo.endCapture(completed && flushed);
            } finally {
                try {
                    BatchedRectangle.restoreRenderTargetFbHeight(s.savedTargetHeight);
                } finally {
                    restoreCaptureState(s);
                    s.snapshot.populated = completed && flushed;
                    if (s.snapshot.populated) requestVisibilityReadback(s.snapshot);
                }
            }
        }
    }

    private static void restoreCaptureState(CaptureState s) {
        s.renderState.close();
    }

    /**
     * Whether the last completed capture left anything visible, so callers can fall back to drawing live
     * instead of showing a blank card. False until the readback of that capture has arrived.
     */
    public static boolean hasVisiblePixels(Snapshot snapshot) {
        return snapshot != null && snapshot.fbo != null && snapshot.visible;
    }

    /** Whether a readback is on its way, so {@link #hasVisiblePixels} may not describe the last capture yet. */
    public static boolean visibilityPending(Snapshot snapshot) {
        return snapshot != null && snapshot.readbackPending;
    }

    /**
     * Reads back the centre of the snapshot once its capture has been replayed and records whether any
     * pixel there is visible. The capture is drawn later in the frame and the read itself is asynchronous,
     * so the answer arrives a frame or more after the capture.
     */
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

    /**
     * Draws the snapshot at {@code x, y, widthGui, heightGui} under the current pose. {@code alpha}
     * multiplies the texel alpha, so a card can fade without being captured again.
     */
    public static void blit(PhazeGraphics context, Snapshot snapshot, float x, float y, float widthGui, float heightGui, float alpha) {
        blitSaturation(context, snapshot, x, y, widthGui, heightGui, alpha, -1.0F);
    }

    public static void blitSaturation(PhazeGraphics context, Snapshot snapshot, float x, float y,
                                      float widthGui, float heightGui, float alpha, float saturation) {
        blitSaturation(context, snapshot, x, y, widthGui, heightGui, alpha, saturation, 0.0F);
    }

    /** Negative saturation uses a plain blit. Corner radius is a fraction of the quad size. */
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

        // The texture's first row is its bottom, so v runs downwards.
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

    /**
     * For captures whose content was blended with separate alpha into the cleared texture and is therefore
     * premultiplied: composites with (ONE, ONE_MINUS_SRC_ALPHA).
     */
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

        // The texture's first row is its bottom, so v runs downwards.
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
        // The rectangle left its coverage in the target's alpha; blending by it clips the snapshot to that shape.
        BatchedRectangle.flushIfBatching();

        Matrix4f matrix = context.pose().last().pose();
        int alphaByte = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
        int color = (alphaByte << 24) | 0x00FFFFFF;

        // The texture's first row is its bottom, so v runs downwards.
        PhazeQuad.submitTextured(PhazePipelines.TEXTURED_MASKED, matrix, x, y, widthGui, heightGui, 0.0F, 1.0F, 1.0F, 0.0F,
                view, linear(), textureParams(color));
    }

    private static GpuTextureView contentView(Snapshot snapshot) {
        return snapshot == null || snapshot.fbo == null || !snapshot.populated ? null : snapshot.fbo.colorView();
    }

    private static GpuSampler linear() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
    }

    /** The {@code PhazeParams} block of {@code phaze:core/textured}: the quad color and the mod's shader color. */
    private static float[] textureParams(int color) {
        float[] modulator = PhazeGfx.getShaderColor();
        return new float[]{
                ColorUtil.redf(color), ColorUtil.greenf(color), ColorUtil.bluef(color), ColorUtil.alphaf(color),
                modulator[0], modulator[1], modulator[2], modulator[3]
        };
    }

    /**
     * Fills the snapshot with the pixel rectangle {@code srcX, srcY, srcWidth, srcHeight} of {@code source},
     * scaled linearly to the snapshot's size, without drawing the source again.
     */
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
