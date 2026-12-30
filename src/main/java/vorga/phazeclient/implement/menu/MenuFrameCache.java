package vorga.phazeclient.implement.menu;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.animation.FrameRepaint;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazeGui;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import vorga.phazeclient.api.system.shape.batched.GuiDrawStats;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public final class MenuFrameCache {
    static final long IDLE_REFRESH_NANOS = 250_000_000L;
    static final long INPUT_SETTLE_NANOS = 150_000_000L;
    private static final AtomicLong resources = new AtomicLong();
    private static boolean enabled = true;
    private static MenuFrameCache capturing;

    private final PhazeOffscreen under = new PhazeOffscreen("phaze/menu_frame_under");
    private final PhazeOffscreen over = new PhazeOffscreen("phaze/menu_frame_over");
    private final State state = new State();
    private int cursorShape = CursorManager.SHAPE_ARROW;
    private int cursorPriority;
    private long resourceVersion = resources.get();
    private PhazeOffscreen capture;
    private FrameTarget target;
    private Island island;

    static final class State {
        private long key, version, epoch, repaintAtNanos, liveUntilNanos;
        private boolean valid, settling;

        boolean mayReplay(long now, long nextKey, long nextVersion) {
            if (settling && now - liveUntilNanos >= 0) settling = false;
            return valid && !settling && nextKey == key && nextVersion == version
                    && repaintAtNanos != Long.MIN_VALUE && now - repaintAtNanos < 0;
        }

        long begin() {
            valid = false;
            return ++epoch;
        }

        void complete(long token, long key, long now, long deadline, long beforeVersion,
                      long afterVersion, boolean successful) {
            if (token != epoch) return;
            this.key = key;
            version = beforeVersion;
            repaintAtNanos = deadline == Long.MIN_VALUE ? Long.MIN_VALUE
                    : deadline == Long.MAX_VALUE || deadline - now > IDLE_REFRESH_NANOS
                    ? now + IDLE_REFRESH_NANOS : deadline;
            valid = successful && beforeVersion == afterVersion;
        }

        void invalidate(long now) {
            epoch++;
            valid = false;
            settling = true;
            liveUntilNanos = now + INPUT_SETTLE_NANOS;
        }

        void release() {
            epoch++;
            valid = settling = false;
        }
    }

    record Clip(boolean enabled, int x, int y, int width, int height, List<ScreenRectangle> vanilla) {
        static Clip current(PhazeGraphics context) {
            return new Clip(GuiClipState.isEnabled(), GuiClipState.boxX(), GuiClipState.boxY(),
                    GuiClipState.boxWidth(), GuiClipState.boxHeight(), List.copyOf(context.vanilla().scissorStack.stack));
        }

        boolean matches(PhazeGraphics context) {
            return enabled == GuiClipState.isEnabled() && (!enabled || x == GuiClipState.boxX() && y == GuiClipState.boxY()
                    && width == GuiClipState.boxWidth() && height == GuiClipState.boxHeight())
                    && vanilla.equals(List.copyOf(context.vanilla().scissorStack.stack));
        }

        void apply(PhazeGraphics context) {
            var stack = context.vanilla().scissorStack.stack;
            stack.clear();
            stack.addAll(vanilla);
            GuiClipState.onBox(x, y, width, height);
            if (enabled) GuiClipState.onEnable(); else GuiClipState.onDisable();
        }
    }

    private record FrameTarget(RenderTarget main, GpuTextureView color, GpuTextureView depth,
                               int width, int height, int scaledWidth, int scaledHeight,
                               int guiScale, Matrix4f matrix, Clip clip) {
        static FrameTarget current(PhazeGraphics context) {
            Minecraft client = Minecraft.getInstance();
            RenderTarget main = client.gameRenderer.mainRenderTarget();
            var window = client.getWindow();
            return new FrameTarget(main, main.getColorTextureView(), main.getDepthTextureView(),
                    main.width, main.height, window.getGuiScaledWidth(), window.getGuiScaledHeight(),
                    window.getGuiScale(), new Matrix4f(context.pose().last().pose()), Clip.current(context));
        }

        boolean matches(PhazeGraphics context) {
            Minecraft client = Minecraft.getInstance();
            var window = client.getWindow();
            return main == client.gameRenderer.mainRenderTarget() && color == main.getColorTextureView()
                    && depth == main.getDepthTextureView() && width == main.width && height == main.height
                    && width == window.getWidth() && height == window.getHeight()
                    && scaledWidth == window.getGuiScaledWidth() && scaledHeight == window.getGuiScaledHeight()
                    && guiScale == window.getGuiScale() && matrix.equals(context.pose().last().pose()) && clip.matches(context);
        }
    }

    record Island(Consumer<PhazeGraphics> draw, Matrix4f matrix, Clip clip) {
        void run(PhazeGraphics context) {
            run(context, value -> value.apply(context), BatchedRectangle::flushIfBatching, BatchedRectangle::discardPending);
        }

        void run(PhazeGraphics context, Consumer<Clip> apply, Runnable drain, Runnable discard) {
            Clip outer = Clip.current(context);
            long parentDeadline = FrameRepaint.deadline();
            var pose = context.pose();
            pose.pushPose();
            Throwable failure = null;
            try {
                pose.setIdentity();
                pose.mulPose(matrix);
                apply.accept(clip);
                draw.accept(context);
                drain.run();
            } catch (RuntimeException | Error problem) {
                failure = problem;
                try { discard.run(); }
                catch (RuntimeException | Error cleanup) { problem.addSuppressed(cleanup); }
                throw problem;
            } finally {
                restore(failure, pose::popPose, () -> apply.accept(outer),
                        () -> { FrameRepaint.reset(); FrameRepaint.at(parentDeadline); });
            }
        }
    }

    private static void restore(Throwable failure, Runnable... actions) {
        Throwable first = failure;
        for (Runnable action : actions) {
            try { action.run(); }
            catch (RuntimeException | Error cleanup) {
                if (first == null) first = cleanup;
                else if (first != cleanup) first.addSuppressed(cleanup);
            }
        }
        if (failure == null) {
            if (first instanceof RuntimeException problem) throw problem;
            if (first instanceof Error problem) throw problem;
        }
    }

    static void setEnabled(boolean value) { enabled = value; }

    public static void onResourcesReloaded() {
        resources.incrementAndGet();
        FrameRepaint.invalidate();
    }

    public static void island(PhazeGraphics context, Consumer<PhazeGraphics> draw) {
        MenuFrameCache cache = capturing;
        if (cache == null || cache.island != null) {
            draw.accept(context);
            if (cache != null) FrameRepaint.now();
            return;
        }
        cache.splitAt(context, draw);
    }

    void invalidate() { state.invalidate(System.nanoTime()); }

    private static boolean canCapture(PhazeGraphics context) {
        if (capturing != null || PhazeOffscreen.capturing() != null || BatchedRectangle.isFlushing()
                || !PhazeGui.ownsRecording(context.vanilla().guiRenderState)) return false;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null || client.gameRenderer == null) return false;
        RenderTarget main = client.gameRenderer.mainRenderTarget();
        return main != null && main.getColorTextureView() != null && main.width > 0 && main.height > 0
                && main.width == client.getWindow().getWidth() && main.height == client.getWindow().getHeight();
    }

    void render(PhazeGraphics context, long key, boolean cacheable, Runnable content) {
        long generation = resources.get();
        if (resourceVersion != generation) {
            release();
            resourceVersion = generation;
        }
        long now = System.nanoTime(), version = FrameRepaint.version();
        if (!enabled || !cacheable || !canCapture(context)) {
            state.begin();
            island = null;
            content.run();
            return;
        }
        if (state.mayReplay(now, key, version) && target != null && target.matches(context)) {
            try {
                replay(context);
                CursorManager.replayRequest(cursorShape, cursorPriority);
                GuiDrawStats.menuReplays++;
                return;
            } catch (RuntimeException | Error failure) {
                state.begin();
                throw failure;
            }
        }

        int shapeBefore = CursorManager.requestedShape(), priorityBefore = CursorManager.requestedPriority();
        long token = state.begin();
        island = null;
        FrameTarget frame = FrameTarget.current(context);
        target = frame;
        long parentDeadline = FrameRepaint.deadline();
        FrameRepaint.reset();
        try {
            openCapture(under);
            capturing = this;
            content.run();
            boolean changed = CursorManager.requestedShape() != shapeBefore || CursorManager.requestedPriority() != priorityBefore;
            cursorShape = changed ? CursorManager.requestedShape() : CursorManager.SHAPE_ARROW;
            cursorPriority = changed ? CursorManager.requestedPriority() : 0;
            closeCapture(true);
            if (target != frame) return;
            drawCached(island == null ? under : over);
            GuiDrawStats.menuCaptures++;
            long deadline = FrameRepaint.deadline();
            boolean complete = frame.matches(context) && under.exists() && (island == null || over.exists());
            PhazeGfx.submit(output -> state.complete(token, key, now, deadline, version, FrameRepaint.version(),
                    complete && output.color() == frame.color && output.depth() == frame.depth));
        } catch (RuntimeException | Error failure) {
            try { closeCapture(false); }
            catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        } finally {
            capturing = null;
            frame.clip.apply(context);
            FrameRepaint.reset();
            FrameRepaint.at(parentDeadline);
        }
    }

    private void openCapture(PhazeOffscreen layer) {
        BatchedRectangle.flush();
        layer.resize(target.width, target.height);
        layer.beginWindowCapture();
        capture = layer;
    }

    private void closeCapture(boolean commit) {
        PhazeOffscreen open = capture;
        if (open == null) return;
        if (commit) {
            if (PhazeOffscreen.capturing() != open) throw new IllegalStateException("Unbalanced menu capture");
            BatchedRectangle.flush();
        } else {
            BatchedRectangle.discardPending();
            while (open.isCapturing() && PhazeOffscreen.capturing() != open && PhazeOffscreen.capturing() != null) {
                PhazeOffscreen.capturing().endCapture(false);
            }
        }
        capture = null;
        open.endCapture(commit);
    }

    private static void drawCached(PhazeOffscreen layer) {
        boolean enabled = GuiClipState.isEnabled();
        GuiClipState.onDisable();
        try {
            layer.blit(RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        } finally {
            if (enabled) GuiClipState.onEnable();
        }
    }

    private void splitAt(PhazeGraphics context, Consumer<PhazeGraphics> draw) {
        Island split = new Island(draw, new Matrix4f(context.pose().last().pose()), Clip.current(context));
        closeCapture(true);
        drawCached(under);
        island = split;
        split.run(context);
        if (target != null) openCapture(over);
    }

    private void replay(PhazeGraphics context) {
        drawCached(under);
        if (island != null) {
            island.run(context);
            drawCached(over);
        }
    }

    void release() {
        state.release();
        target = null;
        island = null;
        try { closeCapture(false); }
        finally {
            try { under.close(); }
            finally { over.close(); }
        }
    }
}
