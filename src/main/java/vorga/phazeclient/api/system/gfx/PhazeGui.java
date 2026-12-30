package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.jetbrains.annotations.Nullable;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;

import java.util.ArrayList;
import java.util.List;

public final class PhazeGui {
    private static final List<PhazeCommand> pending = new ArrayList<>();
    private static @Nullable GuiRenderState extracting;
    private static @Nullable List<PhazeCommand> outerRecording;
    private static boolean closing;
    private static @Nullable Standalone standalone;
    private static boolean standaloneActive;

    /** Independent native queue. A renderer and its atlas live only during each synchronous drain. */
    public static Standalone registerStandalone(GuiRenderState state,
            java.util.function.Supplier<net.minecraft.client.gui.render.GuiRenderer> renderer) {
        if (standaloneActive) throw new IllegalStateException("Standalone GUI capture still open");
        if (standalone != null) standalone.close();
        Standalone scope = new Standalone(java.util.Objects.requireNonNull(state), java.util.Objects.requireNonNull(renderer));
        standalone = scope;
        if (PhazeOffscreen.capturing() != null) beginStandaloneIfRegistered();
        return scope;
    }

    public static final class Standalone implements AutoCloseable {
        private final GuiRenderState state;
        private final java.util.function.Supplier<net.minecraft.client.gui.render.GuiRenderer> renderer;
        private boolean closed;
        private Throwable failure;
        private Standalone(GuiRenderState state, java.util.function.Supplier<net.minecraft.client.gui.render.GuiRenderer> renderer) {
            this.state = state; this.renderer = renderer;
        }
        @Override public void close() {
            if (closed) return;
            if (standalone == this && standaloneActive) throw new IllegalStateException("Close the capture before its GUI scope");
            closed = true;
            if (standalone == this) standalone = null;
        }
    }

    static void beginStandaloneIfRegistered() {
        Standalone scope = standalone;
        if (extracting != null || scope == null) return;
        if (scope.failure != null) throw new IllegalStateException("Previous native GUI drain failed", scope.failure);
        if (!pending.isEmpty()) throw new IllegalStateException("Unfinished native GUI segment");
        extracting = scope.state;
        outerRecording = PhazeOffscreen.capturing() == null ? PhazeGfx.record(pending)
                : PhazeOffscreen.attachStandaloneRecording(pending);
        standaloneActive = true;
    }

    static boolean isStandaloneActive() { return standaloneActive; }

    static void drainStandalone() {
        Standalone scope = standalone;
        if (!standaloneActive || scope == null || PhazeOffscreen.capturing() != null) return;
        standaloneActive = false;
        try (vorga.phazeclient.api.system.hud.Render2DState ignored = vorga.phazeclient.api.system.hud.Render2DState.capture()) {
            endExtract(scope.state);
            // Native atlas/PIP preparation owns its projection and reads the GLOBAL model-view
            // through RenderType.prepare. The capture's GUI -11000 translation is already
            // snapshotted in its markers; leaking it here clips atlas models at near/far +/-1000.
            // GuiRenderer.draw supplies its own GUI translation independently of this stack.
            com.mojang.blaze3d.systems.RenderSystem.getModelViewStack().identity();
            try (var renderer = scope.renderer.get()) {
                renderer.render(); // actual preparation, staging, item atlas, draw and natural state reset
            }
        } catch (RuntimeException | Error failure) {
            scope.failure = failure; // never silently reuse a partially consumed vanilla queue
            throw failure;
        }
    }

    public static void flushStandalone() {
        if (extracting != null) closeSegment(extracting);
        drainStandalone();
    }
    private static @Nullable ScreenRectangle screen;

    private PhazeGui() {
    }

    public static void beginExtract(GuiRenderState state) {
        PhazeGfx.beginFrame();
        GuiBatch.beginFrame();
        PhazeMesh.beginFrame();
        pending.clear();
        extracting = state;
        outerRecording = PhazeGfx.record(pending);
    }

    public static void endExtract(GuiRenderState state) {
        if (extracting != state) return;
        try {
            closeSegment(state);
        } finally {
            extracting = null;
            pending.clear();
            PhazeGfx.record(outerRecording);
            outerRecording = null;
        }
    }

    public static @Nullable GuiRenderState extractingState() { return extracting; }

    public static boolean isExtracting() {
        return extracting != null;
    }

    public static boolean ownsRecording(GuiRenderState state) {
        return extracting != null && extracting == state && !closing && PhazeGfx.recordingInto(pending);
    }

    public static void closeSegment(GuiRenderState state) {
        if (closing || extracting != state) return;
        closing = true;
        try {
            if (GuiBatch.hasPending()) BatchedRectangle.flush();
            PhazeOffscreen capture = PhazeOffscreen.capturing();
            if (capture == null || !capture.embed(state)) flush(state, pending);
        } finally {
            closing = false;
        }
    }

    static void flush(GuiRenderState state, List<PhazeCommand> commands) {
        if (commands.isEmpty()) return;
        List<PhazeCommand> copy = List.copyOf(commands);
        commands.clear();
        state.addGuiElement(new PhazeSegmentState(copy, screen()));
    }

    static boolean flushPending(GuiRenderState state, @Nullable List<PhazeCommand> recording) {
        if (recording != pending) return false;
        flush(state, pending);
        return true;
    }

    static void addMarker(GuiRenderState state, PhazeOffscreen.Embedded capture, boolean begin) {
        state.addGuiElement(new PhazeCaptureMarker(capture, begin, screen()));
    }

    static void endCapture(PhazeOffscreen.Embedded capture, List<PhazeCommand> rest) {
        GuiRenderState state = extracting;
        if (state == null) return;
        boolean outer = closing;
        closing = true;
        try {
            flush(state, rest);
            addMarker(state, capture, false);
        } finally {
            closing = outer;
        }
    }

    private static ScreenRectangle screen() {
        Minecraft minecraft = Minecraft.getInstance();
        int width = minecraft.getWindow().getGuiScaledWidth();
        int height = minecraft.getWindow().getGuiScaledHeight();
        ScreenRectangle rectangle = screen;
        if (rectangle == null || rectangle.width() != width || rectangle.height() != height) {
            screen = rectangle = new ScreenRectangle(0, 0, width, height);
        }
        return rectangle;
    }

    public static void replay(PhazeSegmentState segment, RenderTarget target, GpuBufferSlice dynamicTransforms,
                              @Nullable GpuBufferSlice projection) {
        PhazeGfx.run(segment.commands(), new PhazeTarget(target.getColorTextureView(), target.getDepthTextureView(), dynamicTransforms, projection));
    }
}
