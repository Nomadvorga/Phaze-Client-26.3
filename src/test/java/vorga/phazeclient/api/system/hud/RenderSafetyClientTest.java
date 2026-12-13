package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import org.joml.Matrix4f;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;

import java.util.Arrays;

/** RenderPearl regression fixture. Root suite registers this client-gametest entrypoint. */
public final class RenderSafetyClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(client -> {
            HudRenderLifecycle.cleanup();
            try (Render2DState original = Render2DState.capture()) {
                HudBuffer nested = new HudBuffer();
                HudBuffer grandchild = new HudBuffer();
                try {
                    GuiClipState.onBox(5, 6, 9, 10);
                    GuiClipState.onEnable();
                    PhazeGfx.setShaderColor(0.25F, 0.5F, 0.75F, 0.375F);
                    BatchedRectangle.restoreRenderTargetFbHeight(48);
                    Snapshot expected = Snapshot.read();

                    RuntimeException injected = new RuntimeException("injected capture render failure");
                    try (HudCapture capture = BatchedHudBuffer.INSTANCE.openCapture()) {
                        check(capture != null, "capture ready");
                        var active = PhazeOffscreen.capturing();
                        check(active != null && active.isCapturing() && PhazeGfx.isRecording(), "batch recording active");
                        check(active.colorView() != client.gameRenderer.mainRenderTarget().getColorTextureView(), "world blur source is separate");
                        PhazeGfx.setShaderColor(0, 0, 0, 0);
                        GuiClipState.onDisable();
                        RenderSystem.getModelViewStack().translate(1, 2, 3);
                        throw injected;
                    } catch (RuntimeException failure) {
                        check(failure == injected, "original failure preserved");
                    }
                    expected.assertCurrent("abort");
                    check(!BatchedHudBuffer.INSTANCE.hasContent(), "partial capture is never cached");
                    check(PhazeOffscreen.capturing() == null && !PhazeGfx.isRecording(), "abort restores capture sentinel");
                    check(BatchedRectangle.getRenderTargetFbHeight() == 48, "abort restores parent height");

                    try (HudCapture batch = BatchedHudBuffer.INSTANCE.openCapture()) {
                        check(batch != null, "second capture ready after failure");
                        var parent = PhazeOffscreen.capturing();
                        var parentFramebuffer = parent.colorView();
                        float parentHeight = BatchedRectangle.getRenderTargetFbHeight();
                        Snapshot parentState = Snapshot.read();
                        try (HudCapture child = nested.openCapture()) {
                            check(child != null, "nested capture ready");
                            check(PhazeOffscreen.capturing() != parent, "child owns its target");
                            var childFramebuffer = PhazeOffscreen.capturing();
                            check(parent.isCapturing() && childFramebuffer.isCapturing(), "both recorders remain live");
                            try (HudCapture inner = grandchild.openCapture()) {
                                check(inner != null && PhazeOffscreen.capturing() != childFramebuffer, "third level owns its target");
                                throw injected;
                            } catch (RuntimeException failure) {
                                check(failure == injected, "nested capture preserves the original exception");
                            }
                            check(PhazeOffscreen.capturing() == childFramebuffer, "grandchild abort restores the child framebuffer reference");
                            check(!grandchild.hasContent(), "failed grandchild is not published");
                            child.commit();
                        }
                        parentState.assertCurrent("nested close");
                        check(PhazeOffscreen.capturing() == parent, "nested close restores parent redirect");
                        check(PhazeOffscreen.capturing().colorView() == parentFramebuffer, "nested close preserves the parent texture");
                        check(BatchedRectangle.getRenderTargetFbHeight() == parentHeight, "nested close restores parent height");
                        batch.commit();
                    }
                    expected.assertCurrent("commit");
                    check(BatchedHudBuffer.INSTANCE.hasContent(), "completed capture published");
                    BatchedHudBuffer.INSTANCE.blit();
                    expected.assertCurrent("blit");

                    // An injected error after beginScope must not poison future nesting or height state.
                    BatchedRectangle.beginScope();
                    try {
                        throw injected;
                    } catch (RuntimeException failure) {
                        check(failure == injected, "batch failure propagated");
                    } finally {
                        BatchedRectangle.endScope();
                    }
                    check(!BatchedRectangle.isBatching(), "batch scope unwound");
                    expected.assertCurrent("batch scope");
                    try (var bytes = new ByteBufferBuilder(128)) {
                        BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION);
                        builder.addVertex(0, 0, 0); builder.addVertex(0, 1, 0); builder.addVertex(1, 1, 0); builder.addVertex(1, 0, 0);
                        try (MeshData built = builder.buildOrThrow()) {
                            check(built.drawState().vertexCount() == 4, "builder usable after capture failure");
                        }
                    }

                    HudRenderLifecycle.cleanup();
                    // Shutdown/reload can interrupt an unfinished child. Disposal must unwind it first.
                    try (HudCapture batch = BatchedHudBuffer.INSTANCE.openCapture();
                         HudCapture child = nested.openCapture();
                         HudCapture inner = grandchild.openCapture()) {
                        check(batch != null && child != null && inner != null, "lifecycle interrupt has three live scopes");
                        HudRenderLifecycle.cleanup();
                        check(PhazeOffscreen.capturing() == null && !PhazeGfx.isRecording(),
                                "interrupted lifecycle clears every framebuffer reference");
                        expected.assertCurrent("interrupted lifecycle");
                    }
                    HudRenderLifecycle.cleanup();
                    check(PhazeOffscreen.capturing() == null && !PhazeGfx.isRecording(), "repeated lifecycle clears redirect");
                    check(BatchedRectangle.getRenderTargetFbHeight() == -1, "lifecycle clears height override");
                    check(!BatchedHudBuffer.INSTANCE.hasContent() && !nested.hasContent(), "lifecycle invalidates all HUD caches");
                } finally {
                    nested.cleanup();
                    grandchild.cleanup();
                    BatchedHudBuffer.INSTANCE.cleanup();
                    BatchedRectangle.restoreRenderTargetFbHeight(-1);
                }
            }
        });
        System.out.println("HUD/2D GPU render safety checks passed");
    }

    record Snapshot(PhazeOffscreen target, boolean recording, boolean clip, int x, int y, int width, int height,
                    Object projection, Matrix4f modelView, float[] color) {
        static Snapshot read() {
            return new Snapshot(PhazeOffscreen.capturing(), PhazeGfx.isRecording(), GuiClipState.isEnabled(),
                    GuiClipState.boxX(), GuiClipState.boxY(), GuiClipState.boxWidth(), GuiClipState.boxHeight(),
                    RenderSystem.getProjectionMatrixBuffer(), new Matrix4f(RenderSystem.getModelViewStack()),
                    PhazeGfx.getShaderColor().clone());
        }

        void assertCurrent(String stage) {
            var current = read();
            check(target == current.target && recording == current.recording, stage + " target and recorder");
            check(clip == current.clip && x == current.x && y == current.y && width == current.width && height == current.height,
                    stage + " clip state");
            check(projection == current.projection && modelView.equals(current.modelView), stage + " transforms");
            check(Arrays.equals(color, current.color), stage + " shader color");
        }
    }

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
    }
}
