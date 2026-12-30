package vorga.phazeclient.test;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazeCommand;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.hud.HudCapture;
import vorga.phazeclient.api.system.hud.Render2DState;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import java.util.ArrayList;
import java.util.List;

final class PortGpuCaptureChecks {
    private PortGpuCaptureChecks() {}

    static void verify(Minecraft client) {
        RenderSystem.assertOnRenderThread();
        check(!HudCapture.isActive(), "smoke runs between captures");
        PhazeOffscreen previousCapture = PhazeOffscreen.capturing();
        float previousHeight = BatchedRectangle.getRenderTargetFbHeight();
        var caller = new PhazeOffscreen("phaze/port caller");
        var parent = new PhazeOffscreen("phaze/port parent");
        var child = new PhazeOffscreen("phaze/port child");
        caller.resize(128, 96); parent.resize(80, 64); child.resize(32, 24);
        List<PhazeCommand> submitted = new ArrayList<>();
        List<PhazeCommand> previousRecording = PhazeGfx.record(submitted);
        int[] executed = new int[4];
        try (Render2DState restoreCaller = Render2DState.capture()) {
            caller.beginCapturePreservingContents();
            BatchedRectangle.setRenderTargetFbHeight(96);
            Matrix4f callerView = new Matrix4f().translation(1, 2, 3);
            Matrix4f parentView = new Matrix4f().translation(4, 5, 6);
            RenderSystem.getModelViewStack().set(callerView);
            clip(5, 7, 17, 11);
            HudCapture outer = HudCapture.begin(parent);
            try {
                target(parent, 64);
                PhazeGfx.submit(t -> executed[0]++);
                RenderSystem.getModelViewStack().set(parentView);
                clip(2, 3, 9, 8);
                HudCapture inner = HudCapture.begin(child);
                target(child, 24);
                PhazeGfx.submit(t -> executed[0]++);
                boolean rejected = false;
                try { outer.close(false); } catch (IllegalStateException expected) { rejected = true; }
                check(rejected && !outer.isClosed() && !inner.isClosed(), "out-of-order close cannot corrupt the capture stack");
                RenderSystem.getModelViewStack().identity();
                inner.close(false);
                target(parent, 64);
                check(RenderSystem.getModelViewMatrixCopy().equals(parentView), "child restores the parent view");
                scissor(2, 3, 9, 8);
                outer.close(false);
                check(!outer.wasSuccessful() && !inner.wasSuccessful(), "aborted captures never publish content");
            } finally { HudCapture.abortThrough(outer); }
            target(caller, 96);
            check(RenderSystem.getModelViewMatrixCopy().equals(callerView), "parent restores the caller view");
            scissor(5, 7, 17, 11);
            check(!HudCapture.isActive(), "normal abort restores the capture owner");

            HudCapture owner = HudCapture.begin(parent);
            try {
                HudCapture nested = HudCapture.begin(child);
                HudCapture.abortThrough(owner);
                check(owner.isClosed() && nested.isClosed() && !HudCapture.isActive(), "owner disposal unwinds nested captures first");
                target(caller, 96);
                scissor(5, 7, 17, 11);
            } finally { HudCapture.abortThrough(owner); }

            // Native26 records attachments rather than mutating a global framebuffer. Execute real
            // committed commands and inspect the actual target passed to the GPU submission stream.
            try (HudCapture committedParent = HudCapture.begin(parent)) {
                probe(parent, 1, executed);
                try (HudCapture committedChild = HudCapture.begin(child)) {
                    probe(child, 2, executed);
                    committedChild.commit();
                }
                probe(parent, 1, executed);
                committedParent.commit();
            }
            probe(caller, 3, executed);
            caller.endCapture(true);
            check(PhazeOffscreen.capturing() == previousCapture, "caller restores the previous native recording target");
            PhazeGfx.run(submitted, PhazeGfx.mainTarget());
            check(executed[0] == 0, "aborted command lists never reach a GPU target");
            check(executed[1] == 2 && executed[2] == 1 && executed[3] == 1, "committed nested commands execute once on their own attachments");
        } finally {
            try { HudCapture.abortThrough(null); }
            finally {
                try { child.close(); } finally {
                    try { parent.close(); } finally {
                        try { caller.close(); } finally {
                            PhazeGfx.record(previousRecording);
                            BatchedRectangle.restoreRenderTargetFbHeight(previousHeight);
                        }
                    }
                }
            }
        }
        System.out.println("Port smoke nested GPU capture checks PASSED");
    }

    private static void probe(PhazeOffscreen framebuffer, int slot, int[] executed) {
        TextureTarget nativeTarget;
        try {
            var field = PhazeOffscreen.class.getDeclaredField("target");
            field.setAccessible(true);
            nativeTarget = (TextureTarget) field.get(framebuffer);
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        PhazeGfx.submit(target -> {
            check(target.color() == nativeTarget.getColorTextureView() && target.depth() == nativeTarget.getDepthTextureView(),
                    "GPU color and depth attachments follow committed capture nesting");
            check(target.width() == framebuffer.width() && target.height() == framebuffer.height(), "actual target dimensions follow capture nesting");
            check(target.dynamicTransforms() != null, "committed target carries native transform uniforms");
            executed[slot]++;
        });
    }

    private static void target(PhazeOffscreen framebuffer, int height) {
        check(PhazeOffscreen.capturing() == framebuffer && framebuffer.isCapturing(), "native render stream resolves the innermost capture");
        check(BatchedRectangle.getRenderTargetFbHeight() == height, "raw framebuffer height follows capture nesting");
    }
    private static void clip(int x, int y, int width, int height) {
        GuiClipState.onBox(x, y, width, height); GuiClipState.onEnable();
    }
    private static void scissor(int x, int y, int width, int height) {
        check(GuiClipState.isEnabled() && GuiClipState.boxX() == x && GuiClipState.boxY() == y
                && GuiClipState.boxWidth() == width && GuiClipState.boxHeight() == height, "capture restores the caller scissor");
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
