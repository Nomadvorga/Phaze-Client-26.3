package vorga.phazeclient.api.system.hud;

import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;

public final class HudCapture implements AutoCloseable {
    private static HudCapture active;
    private final HudCapture parent;
    private final Render2DState state;
    private final PhazeOffscreen target;
    private final float previousHeight;
    private final Runnable publish, abort;
    private boolean committed, closed, successful;

    HudCapture(Render2DState state, PhazeOffscreen target, Runnable publish, Runnable abort) {
        this.state = state;
        this.target = target;
        this.publish = publish;
        this.abort = abort;
        previousHeight = BatchedRectangle.getRenderTargetFbHeight();
        parent = active;
        active = this;
    }

    /** Opens a scoped recording; abort discards commands rather than submitting stale geometry. */
    public static HudCapture begin(PhazeOffscreen target) {
        java.util.Objects.requireNonNull(target, "target");
        if (!target.exists() || target.isCapturing()) throw new IllegalStateException("Capture target unavailable");
        BatchedRectangle.flushIfBatching();
        Render2DState state = Render2DState.capture();
        HudCapture capture = new HudCapture(state, target, () -> {}, () -> {});
        try {
            target.beginCapturePreservingContents();
            BatchedRectangle.setRenderTargetFbHeight(target.height());
            return capture;
        } catch (RuntimeException | Error failure) {
            try { capture.close(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    public boolean isClosed() { return closed; }
    public static boolean isActive() { return active != null; }

    public boolean wasSuccessful() { return successful; }

    public void commit() { committed = true; }

    void abort() {
        committed = false;
        close();
    }

    static void abortAll() { abortThrough(null); }

    public static void abortThrough(HudCapture owner) {
        if (owner != null && owner.closed) return;
        Throwable failure = null;
        while (active != null) {
            boolean last = active == owner;
            try { active.abort(); } catch (RuntimeException | Error cleanup) {
                if (failure == null) failure = cleanup; else failure.addSuppressed(cleanup);
            }
            if (last) break;
        }
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
    }

    public void close(boolean successful) {
        if (closed) return;
        if (successful) commit(); else committed = false;
        close();
    }

    @Override
    public void close() {
        if (closed) return;
        if (active != this) throw new IllegalStateException("HUD captures must close in reverse nesting order");
        closed = true;
        Throwable failure = null;
        try {
            if (committed) BatchedRectangle.flushIfBatching();
            else BatchedRectangle.discardPending();
        } catch (RuntimeException | Error thrown) {
            committed = false;
            failure = thrown;
        }
        try {
            target.endCapture(committed);
        } catch (RuntimeException | Error thrown) {
            committed = false;
            failure = combine(failure, thrown);
        } finally {
            BatchedRectangle.restoreRenderTargetFbHeight(previousHeight);
            active = parent;
            try {
                state.close();
            } catch (RuntimeException | Error thrown) {
                committed = false;
                failure = combine(failure, thrown);
            }
        }
        successful = committed && failure == null;
        try {
            if (successful) publish.run(); else abort.run();
        } catch (RuntimeException | Error thrown) {
            failure = combine(failure, thrown);
        }
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
    }

    private static Throwable combine(Throwable primary, Throwable next) {
        if (primary == null) return next;
        if (primary != next) primary.addSuppressed(next);
        return primary;
    }
}
