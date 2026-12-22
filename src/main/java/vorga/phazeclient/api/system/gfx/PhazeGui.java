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
