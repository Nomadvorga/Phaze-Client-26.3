package vorga.phazeclient.implement.menu.components.implement.other;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeTarget;
import vorga.phazeclient.api.system.gfx.PhazeUniforms;
import vorga.phazeclient.api.system.gfx.PhazeCommand;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import org.joml.Vector3f;
import vorga.phazeclient.api.system.animation.Animation;
import vorga.phazeclient.implement.messenger.model.Attachment;
import vorga.phazeclient.implement.messenger.model.ChatUser;
import vorga.phazeclient.implement.messenger.model.Message;
import vorga.phazeclient.api.system.animation.Direction;
import vorga.phazeclient.api.system.font.msdf.MsdfBatch;
import vorga.phazeclient.api.system.font.msdf.MsdfRenderer;
import vorga.phazeclient.api.system.hud.Render2DState;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.base.util.MessengerService;
import vorga.phazeclient.base.util.render.GuiMatrix;
import vorga.phazeclient.base.util.render.ScissorBounds;
import vorga.phazeclient.base.util.render.ScissorManager;
import vorga.phazeclient.testsupport.ClientGpu;

import java.lang.reflect.Field;

public final class MessengerViewportClientTest implements FabricClientGameTest {
    private static final float LEFT = 12.25F, TOP = 32.25F, WIDTH = 150.0F, BOTTOM = 80.75F;
    private static final Message WAYPOINT = new Message(7654321L, 1L,
            "offline-fixture", "OfflineFixture", "Fixture waypoint",
            new Attachment("waypoint", "fixture-world", "minecraft:overworld", 12, 64, -34,
                    null, null, 0x55AAFF, 15, null), 1_700_000_000_000L);
    private int checks;
    private final java.util.List<PhazeCommand> commands = new java.util.ArrayList<>();
    private org.joml.Matrix4f projection;

    private byte[] readPixels(PhazeOffscreen target) {
        GuiBatch.flush();
        PhazeGfx.run(commands, new PhazeTarget(target.colorView(), null,
                RenderSystem.getDynamicUniforms().writeTransform(new org.joml.Matrix4f()),
                PhazeUniforms.write(projection.get(new float[16]))));
        commands.clear();
        return ClientGpu.readRgba(target);
    }

    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(this::verify);
        System.out.println("Messenger viewport pixel checks passed: " + checks);
    }

    private void verify(Minecraft client) {
        GuiBatch.flush();
        PhazeGraphics previousContext = GuiBatch.currentContext();
        PhazeOffscreen target = ClientGpu.framebuffer("messenger-viewport-check",
                client.getWindow().getWidth(), client.getWindow().getHeight(), false);
        MessengerService offline = offlineService();
        var previousCommands = PhazeGfx.record(commands);
        float previousHeight = BatchedRectangle.getRenderTargetFbHeight();
        try (Render2DState ignored = Render2DState.capture()) {
            GuiClipState.onDisable();
            BatchedRectangle.setRenderTargetFbHeight(target.height());
            double windowScale = client.getWindow().getGuiScale();
            float logicalWidth = (float) (target.width() / windowScale);
            float logicalHeight = (float) (target.height() / windowScale);
            projection = ClientGpu.orthoYDown(logicalWidth, logicalHeight);
            MessengerViewComponent view = new MessengerViewComponent(offline);
            float fit = Math.min(1.25F, Math.min((logicalWidth - 14.0F) / 200.0F, (logicalHeight - 14.0F) / 128.0F));
            check(fit > 0.0F, "the client framebuffer has room for the fixture");
            for (float menuScale : new float[]{fit, fit * 0.73F}) {
                PhazeGraphics draw = ClientGpu.context(client);
                draw.pose().translate(5.25F, 3.75F, 0);
                draw.pose().scale(menuScale, menuScale, 1);
                GuiBatch.use(draw);
                ScissorBounds clip = bounds(draw, windowScale, target.height());
                for (Primitive primitive : Primitive.values()) {
                    byte[] reference = capture(target, view, draw, primitive, false);
                    byte[] clipped = capture(target, view, draw, primitive, true);
                    verifyPixels(target, reference, clipped, clip, primitive + " scale=" + menuScale);
                }
                verifyHeaderAndInput(target, view, draw, clip, windowScale);
                verifyInputHover(view, draw);
                // Execute this frame before clearing the target for the next reference capture.
                readPixels(target);
            }
        } finally {
            GuiBatch.flush();
            GuiBatch.use(previousContext);
            PhazeGfx.record(previousCommands);
            BatchedRectangle.restoreRenderTargetFbHeight(previousHeight);
            target.close();
            offline.stop();
        }
    }

    private void verifyInputHover(MessengerViewComponent view, PhazeGraphics draw) {
        view.paint.setOpen(true);
        BatchedRectangle.beginScope();
        try {
            MessageComposer composer = view.nav.fields.composer;
            composer.replaceSelection("draft");
            Field animations = MessengerPainter.class.getDeclaredField("hoverAnimations");
            animations.setAccessible(true);
            var hover = (java.util.Map<?, ?>) animations.get(view.paint);
            int sendX = (int) (LEFT + WIDTH - MessengerLayout.SEND_WIDTH / 2);
            int sendY = (int) (120 - MessengerLayout.INPUT_HEIGHT / 2);
            view.renderCenter(draw, LEFT, 0.0F, WIDTH, 120.0F, sendX, sendY);
            check(hover.get("input:send") instanceof Animation animation && animation.isDirection(Direction.FORWARDS),
                    "the clipped message list leaves the send button hover active under the pointer");
            view.renderCenter(draw, LEFT, 0.0F, WIDTH, 120.0F, sendX, 60);
            check(hover.get("input:send") instanceof Animation animation && animation.isDirection(Direction.BACKWARDS),
                    "moving the pointer into the list clears the send button hover");
            composer.reset();
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Could not inspect the offline composer hover state", failure);
        } finally {
            BatchedRectangle.endScope();
            GuiBatch.flush();
            view.paint.setOpen(false);
        }
    }

    private byte[] capture(PhazeOffscreen target, MessengerViewComponent view, PhazeGraphics context,
                           Primitive primitive, boolean clipped) {
        ClientGpu.clear(target, 0x00000000);
        BatchedRectangle.beginScope();
        try {
            check(MsdfBatch.canDefer() && !MsdfRenderer.isUsingFallback(),
                    "the fixture exercises the native MSDF stream, rather than fallback text");
            ScissorManager scissor = clipped ? view.paint.pushViewportClip(context, LEFT, TOP, WIDTH, BOTTOM) : null;
            try {
                if (clipped) verifyPhysicalClip(context, target);
                primitive.draw(view, context, TOP);
                primitive.draw(view, context, BOTTOM);
            } finally {
                if (scissor != null) view.paint.popViewportClip(scissor);
            }
        } finally {
            BatchedRectangle.endScope();
            GuiBatch.flush();
        }
        return readPixels(target);
    }

    private void verifyPhysicalClip(PhazeGraphics context, PhazeOffscreen target) {
        ScissorBounds expected = bounds(context, Minecraft.getInstance().getWindow().getGuiScale(), target.height());
        ScissorBounds actual = new ScissorBounds(GuiClipState.boxX(), GuiClipState.boxY(),
                GuiClipState.boxWidth(), GuiClipState.boxHeight());
        check(GuiClipState.isEnabled() && actual.equals(expected),
                "native GUI synchronization preserves the exact physical viewport: " + actual + " != " + expected);
        check(context.vanilla().scissorStack.peek() != null,
                "the same viewport also remains present in the native GUI scissor stack");
    }

    private void verifyPixels(PhazeOffscreen target, byte[] reference, byte[] clipped,
                              ScissorBounds clip, String label) {
        int referenceAbove = 0, referenceBelow = 0, outside = 0, visibleUpper = 0, visibleLower = 0, changedInside = 0;
        int middle = clip.y() + clip.height() / 2;
        for (int y = 0; y < target.height(); y++) {
            for (int x = 0; x < target.width(); x++) {
                int index = (y * target.width() + x) * 4;
                int expectedAlpha = reference[index + 3] & 255, actualAlpha = clipped[index + 3] & 255;
                if (expectedAlpha > 2 && y >= clip.y() + clip.height()) referenceAbove++;
                if (expectedAlpha > 2 && y < clip.y()) referenceBelow++;
                boolean inside = x >= clip.x() && x < clip.x() + clip.width()
                        && y >= clip.y() && y < clip.y() + clip.height();
                if (!inside && actualAlpha > 2) outside++;
                if (!inside) continue;
                if (actualAlpha > 2) {
                    if (y >= middle) visibleUpper++;
                    else visibleLower++;
                }
                for (int channel = 0; channel < 4; channel++) {
                    if (Math.abs((reference[index + channel] & 255) - (clipped[index + channel] & 255)) > 2) {
                        changedInside++;
                        break;
                    }
                }
            }
        }
        check(referenceAbove > 4 && referenceBelow > 4, label + " actually crosses both viewport edges without clipping");
        check(outside == 0, label + " leaves no pixels above the header boundary or below into the compose area");
        check(visibleUpper > 4 && visibleLower > 4, label + " retains both partially visible primitives");
        check(changedInside == 0, label + " preserves the visible primitive, rounded shape, text and opacity");
    }

    private void verifyHeaderAndInput(PhazeOffscreen target, MessengerViewComponent view, PhazeGraphics context,
                                      ScissorBounds clip, double windowScale) {
        ClientGpu.clear(target, 0x00000000);
        BatchedRectangle.beginScope();
        try {
            view.paint.drawChatCard(context, LEFT, 4.0F, WIDTH, 14.0F, 0.0F);
            ScissorManager scissor = view.paint.pushViewportClip(context, LEFT, TOP, WIDTH, BOTTOM);
            try {
                verifyPhysicalClip(context, target);
                for (Primitive primitive : Primitive.values()) primitive.draw(view, context, BOTTOM);
            } finally {
                view.paint.popViewportClip(scissor);
            }
            byte[] beforeInput = readPixels(target);
            check(count(beforeInput, target, clip.x(), 0, clip.width(), clip.y()) == 0,
                    "native text, avatar and waypoint leave the compose area clear before input is drawn");
            view.composerPanel.renderInput(context, LEFT, BOTTOM + 10.0F, WIDTH, Integer.MIN_VALUE, Integer.MIN_VALUE);
            GuiBatch.flush();
        } finally {
            BatchedRectangle.endScope();
            GuiBatch.flush();
        }
        byte[] pixels = readPixels(target);
        check(count(pixels, target, clip.x(), clip.y() + clip.height(), clip.width(),
                        target.height() - clip.y() - clip.height()) > 4,
                "a header queued before push remains visible above the viewport");
        float sendWidth = MessengerLayout.SEND_WIDTH, inputHeight = MessengerLayout.INPUT_HEIGHT;
        ScissorBounds input = region(context, windowScale, target.height(), LEFT, BOTTOM + 10.0F,
                WIDTH - sendWidth - MessengerLayout.GAP, inputHeight);
        ScissorBounds send = region(context, windowScale, target.height(),
                LEFT + WIDTH - sendWidth, BOTTOM + 10.0F, sendWidth, inputHeight);
        check(count(pixels, target, input.x(), input.y(), input.width(), input.height()) > 4,
                "the real compose field remains visible below the restored viewport clip");
        check(count(pixels, target, send.x(), send.y(), send.width(), send.height()) > 4,
                "the real Send button remains visible below the restored viewport clip");
    }

    private static int count(byte[] pixels, PhazeOffscreen target, int x, int y, int width, int height) {
        int count = 0;
        for (int row = Math.max(0, y); row < Math.min(target.height(), y + height); row++) {
            for (int column = Math.max(0, x); column < Math.min(target.width(), x + width); column++) {
                if ((pixels[(row * target.width() + column) * 4 + 3] & 255) > 2) count++;
            }
        }
        return count;
    }

    private static ScissorBounds bounds(PhazeGraphics context, double scale, int framebufferHeight) {
        return region(context, scale, framebufferHeight, LEFT, TOP, WIDTH, BOTTOM - TOP);
    }

    private static ScissorBounds region(PhazeGraphics context, double scale, int framebufferHeight,
                                       float left, float top, float width, float height) {
        Vector3f topLeft = GuiMatrix.mat4(context.pose()).transformPosition(left, top, 0, new Vector3f());
        Vector3f bottomRight = GuiMatrix.mat4(context.pose()).transformPosition(left + width, top + height, 0, new Vector3f());
        return ScissorBounds.physical(topLeft.x, topLeft.y, bottomRight.x - topLeft.x,
                bottomRight.y - topLeft.y, scale, framebufferHeight);
    }

    private enum Primitive {
        TEXT {
            @Override void draw(MessengerViewComponent view, PhazeGraphics context, float edge) {
                view.paint.drawText(context, "MMMMMM", LEFT + 8.0F, edge - 5.0F, 14.0F, 0xFFFFFFFF, true);
            }
        },
        AVATAR {
            @Override void draw(MessengerViewComponent view, PhazeGraphics context, float edge) {
                view.paint.drawHead(context, 0, LEFT + 8.0F, edge - 12.0F, 24.0F);
            }
        },
        WAYPOINT_CARD {
            @Override void draw(MessengerViewComponent view, PhazeGraphics context, float edge) {
                MessageTimeline.Row messageView = new MessageTimeline.Row(WAYPOINT, false, java.util.List.of());
                view.messages.renderAttachment(context, messageView, LEFT + 8.0F, edge - 13.0F,
                        WIDTH - 16.0F, Integer.MIN_VALUE, Integer.MIN_VALUE);
            }
        };

        abstract void draw(MessengerViewComponent view, PhazeGraphics context, float edge);
    }

    private static MessengerService offlineService() {
        try {
            var constructor = MessengerService.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            MessengerService service = constructor.newInstance();
            set(service, "currentUser", new ChatUser("offline-fixture", "OfflineFixture"));
            return service;
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Could not create the offline messenger fixture", failure);
        }
    }

    private static void set(Object target, String name, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Could not set messenger fixture field: " + name, failure);
        }
    }

    private void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
