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

/**
 * Keeps mod draws in submission order inside the deferred vanilla GUI.
 *
 * <p>While the GUI is extracted, mod draws are recorded. Whenever vanilla adds something to the
 * {@link GuiRenderState}, the draws recorded since the last such point become one
 * {@link PhazeSegmentState} placed before it. The segment covers the whole screen, so vanilla
 * layers everything submitted earlier below it and everything submitted later above it.</p>
 */
public final class PhazeGui {
    private static final List<PhazeCommand> pending = new ArrayList<>();
    private static @Nullable GuiRenderState extracting;
    private static @Nullable List<PhazeCommand> outerRecording;
    private static boolean closing;
    private static @Nullable ScreenRectangle screen;

    private PhazeGui() {
    }

    /** Start of the frame's GUI extraction into {@code state}. */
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

    /** True while mod draws are recorded for the vanilla GUI pass instead of being drawn at once. */
    public static boolean isExtracting() {
        return extracting != null;
    }

    public static boolean ownsRecording(GuiRenderState state) {
        return extracting != null && extracting == state && !closing && PhazeGfx.recordingInto(pending);
    }

    /** Called before vanilla adds to {@code state}: what the mod drew so far has to land below it. */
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

    /** Places {@code commands}, if there are any, as one segment above everything in {@code state}. */
    static void flush(GuiRenderState state, List<PhazeCommand> commands) {
        if (commands.isEmpty()) return;
        List<PhazeCommand> copy = List.copyOf(commands);
        commands.clear();
        state.addGuiElement(new PhazeSegmentState(copy, screen()));
    }

    /** Flushes the GUI's own recording; false when {@code recording} is some other list. */
    static boolean flushPending(GuiRenderState state, @Nullable List<PhazeCommand> recording) {
        if (recording != pending) return false;
        flush(state, pending);
        return true;
    }

    static void addMarker(GuiRenderState state, PhazeOffscreen.Embedded capture, boolean begin) {
        state.addGuiElement(new PhazeCaptureMarker(capture, begin, screen()));
    }

    /** Closes a capture that was placed in the GUI state: its remaining draws, then the end marker. */
    static void endCapture(PhazeOffscreen.Embedded capture, List<PhazeCommand> rest) {
        GuiRenderState state = extracting;
        // Without the end marker the capture runs to the end of the GUI.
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

    /** Replays one segment between two vanilla draw ranges; no render pass is open here. */
    public static void replay(PhazeSegmentState segment, RenderTarget target, GpuBufferSlice dynamicTransforms,
                              @Nullable GpuBufferSlice projection) {
        PhazeGfx.run(segment.commands(), new PhazeTarget(target.getColorTextureView(), target.getDepthTextureView(), dynamicTransforms, projection));
    }
}
