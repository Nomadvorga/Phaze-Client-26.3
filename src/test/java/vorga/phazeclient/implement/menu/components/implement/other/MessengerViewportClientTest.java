package vorga.phazeclient.implement.menu.components.implement.other;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.font.msdf.MsdfBatch;
import vorga.phazeclient.api.system.font.msdf.MsdfRenderer;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.base.util.MessengerService;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;

/** Pixel regression for the messenger's batched list, using only offline fixtures. */
public final class MessengerViewportClientTest implements FabricClientGameTest {
    // Both fractional menu scales map these edges exactly onto GUI coordinates.
    private static final int LEFT = 16, TOP = 32, WIDTH = 144, BOTTOM = 80;
    private static final Method DRAW_TEXT = method("drawText", PhazeGraphics.class, String.class,
            float.class, float.class, float.class, int.class, boolean.class);
    private static final Method HEAD = method("drawHead", PhazeGraphics.class,
            int.class, float.class, float.class, float.class);
    private static final Method DRAW_CARD = method("drawChatCard", PhazeGraphics.class,
            float.class, float.class, float.class, float.class, float.class);
    private static final Method MESSAGE_VIEW = method("view", MessengerService.Message.class);
    private static final Method ATTACHMENT = method("renderAttachment", PhazeGraphics.class,
            MESSAGE_VIEW.getReturnType(), float.class, float.class, float.class, int.class, int.class);
    private static final Method INPUT = method("renderInput", PhazeGraphics.class,
            float.class, float.class, float.class, int.class, int.class);
    private static final MessengerService.Message WAYPOINT = new MessengerService.Message(7654321L, 1L,
            "offline-fixture", "OfflineFixture", "Fixture waypoint",
            new MessengerService.Attachment("waypoint", "fixture-world", "minecraft:overworld", 12, 64, -34,
                    null, null, 0x55AAFF, 15, null), 1_700_000_000_000L);
    private int checks;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        var saved = context.computeOnClient(client -> client.gui.screen());
        var offline = offlineService();
        try {
            var view = context.computeOnClient(client -> {
                var fixture = new MessengerViewComponent();
                set(fixture, "service", offline);
                return fixture;
            });
            for (float scale : new float[]{1.25F, 0.875F}) {
                double pixels = context.computeOnClient(client -> (double) client.getWindow().getGuiScale()) * scale;
                for (Primitive primitive : Primitive.values()) {
                    String label = "messenger-" + scale + "-" + primitive;
                    try (var reference = capture(context, () -> new Fixture(view, scale, primitive, false, false), label + "-reference");
                         var clipped = capture(context, () -> new Fixture(view, scale, primitive, true, false), label + "-clip")) {
                        verifyPixels(reference, clipped, pixels, label);
                    }
                }
                try (var before = capture(context, () -> new Fixture(view, scale, null, true, false), "messenger-before-" + scale);
                     var after = capture(context, () -> new Fixture(view, scale, null, true, true), "messenger-after-" + scale)) {
                    check(count(before, pixels, LEFT, BOTTOM, WIDTH, 40) == 0, "compose area is clear before input");
                    check(count(after, pixels, LEFT, 0, WIDTH, TOP) > 4, "pending header survives clip push");
                    float send = constant("SEND_WIDTH"), height = constant("INPUT_HEIGHT");
                    check(count(after, pixels, LEFT, BOTTOM + 10, WIDTH - send - constant("GAP"), height) > 4,
                            "compose field visible after clip pop");
                    check(count(after, pixels, LEFT + WIDTH - send, BOTTOM + 10, send, height) > 4,
                            "Send button visible after clip pop");
                }
            }
        } catch (IOException error) {
            throw new AssertionError("Cannot read messenger screenshot", error);
        } finally {
            context.runOnClient(client -> client.gui.setScreen(saved));
            offline.stop();
        }
        System.out.println("Messenger viewport pixel checks passed: " + checks);
    }

    private static NativeImage capture(ClientGameTestContext context, java.util.function.Supplier<Fixture> fixture, String label) throws IOException {
        context.runOnClient(client -> client.gui.setScreen(fixture.get()));
        context.waitTicks(2);
        try (var input = Files.newInputStream(context.takeScreenshot(label))) {
            return NativeImage.read(input);
        }
    }

    private static final class Fixture extends Screen {
        private final MessengerViewComponent view;
        private final float scale;
        private final Primitive primitive;
        private final boolean clipped, input;

        Fixture(MessengerViewComponent view, float scale, Primitive primitive, boolean clipped, boolean input) {
            super(Component.literal("Messenger viewport"));
            this.view = view;
            this.scale = scale;
            this.primitive = primitive;
            this.clipped = clipped;
            this.input = input;
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            PhazeGraphics context = PhazeGraphics.of(graphics);
            context.fill(0, 0, width, height, 0xFF000000);
            context.pose().pushPose();
            BatchedRectangle.beginScope();
            try {
                if (!MsdfBatch.canDefer() || MsdfRenderer.isUsingFallback()) {
                    throw new AssertionError("Messenger requires the native batched MSDF stream");
                }
                context.pose().scale(scale, scale, 1);
                if (primitive == null) invoke(DRAW_CARD, view, context, (float) LEFT, 4F, (float) WIDTH, 14F, 0F);
                if (clipped) context.enableScissor(LEFT, TOP, LEFT + WIDTH, BOTTOM);
                try {
                    if (primitive != null) {
                        primitive.draw(view, context, TOP + 0.25F);
                        primitive.draw(view, context, BOTTOM + 0.75F);
                    } else {
                        for (Primitive item : Primitive.values()) item.draw(view, context, BOTTOM);
                    }
                } finally {
                    if (clipped) context.disableScissor();
                }
                if (input) invoke(INPUT, view, context, (float) LEFT, BOTTOM + 10F, (float) WIDTH,
                        Integer.MIN_VALUE, Integer.MIN_VALUE);
            } finally {
                BatchedRectangle.endScope();
                context.pose().popPose();
            }
        }
    }

    // A black backing makes the composited RGB channels measure coverage even in opaque screenshots.
    private static boolean visible(int pixel) {
        return (pixel & 255) > 2 || (pixel >> 8 & 255) > 2 || (pixel >> 16 & 255) > 2;
    }

    private static int count(NativeImage image, double scale, float x, float y, float width, float height) {
        int total = 0;
        for (int row = (int) Math.ceil(y * scale); row < (int) ((y + height) * scale); row++) {
            for (int col = (int) Math.ceil(x * scale); col < (int) ((x + width) * scale); col++) {
                if (visible(image.getPixel(col, row))) total++;
            }
        }
        return total;
    }

    private void verifyPixels(NativeImage reference, NativeImage clipped, double scale, String label) {
        int above = 0, below = 0, upper = 0, lower = 0, outside = 0, changed = 0;
        int left = (int) (LEFT * scale), right = (int) ((LEFT + WIDTH) * scale);
        int top = (int) (TOP * scale), bottom = (int) (BOTTOM * scale);
        check(reference.getWidth() >= 176 * scale && reference.getHeight() >= 120 * scale, "fixture fits framebuffer");
        for (int y = 0; y < 120 * scale; y++) {
            for (int x = 0; x < 176 * scale; x++) {
                int expected = reference.getPixel(x, y), actual = clipped.getPixel(x, y);
                if (visible(expected) && y < top) above++;
                if (visible(expected) && y >= bottom) below++;
                if (x < left || x >= right || y < top || y >= bottom) {
                    if (visible(actual)) outside++;
                    continue;
                }
                if (visible(actual)) {
                    if (y < (top + bottom) / 2) upper++;
                    else lower++;
                }
                for (int shift = 0; shift < 24; shift += 8) {
                    if (Math.abs((expected >> shift & 255) - (actual >> shift & 255)) > 2) {
                        changed++;
                        break;
                    }
                }
            }
        }
        check(above > 4 && below > 4, label + " crosses both boundaries without clipping");
        check(outside == 0, label + " leaked pixels outside viewport: " + outside);
        check(upper > 4 && lower > 4, label + " retains both partially visible primitives");
        check(changed == 0, label + " changed pixels inside viewport: " + changed);
    }

    private static float constant(String name) {
        try {
            Field field = MessengerViewComponent.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.getFloat(null);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Messenger fixture constant is missing: " + name, failure);
        }
    }

    private enum Primitive {
        TEXT {
            @Override void draw(MessengerViewComponent view, PhazeGraphics context, float edge) {
                invoke(DRAW_TEXT, view, context, "MMMMMM", LEFT + 8.0F, edge - 5.0F, 14.0F, 0xFFFFFFFF, true);
            }
        },
        AVATAR {
            @Override void draw(MessengerViewComponent view, PhazeGraphics context, float edge) {
                // Bundled Steve atlas cell: no account lookup or network request.
                invoke(HEAD, view, context, 0, LEFT + 8.0F, edge - 12.0F, 24.0F);
            }
        },
        WAYPOINT_CARD {
            @Override void draw(MessengerViewComponent view, PhazeGraphics context, float edge) {
                Object messageView = invoke(MESSAGE_VIEW, view, WAYPOINT);
                invoke(ATTACHMENT, view, context, messageView, LEFT + 8.0F, edge - 13.0F,
                        WIDTH - 16.0F, Integer.MIN_VALUE, Integer.MIN_VALUE);
            }
        };

        abstract void draw(MessengerViewComponent view, PhazeGraphics context, float edge);
    }

    /** Never start this service: no session, polling, sends or reads of the live singleton's data. */
    private static MessengerService offlineService() {
        try {
            var constructor = MessengerService.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            MessengerService service = constructor.newInstance();
            set(service, "currentUser", new MessengerService.ChatUser("offline-fixture", "OfflineFixture"));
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

    private static Method method(String name, Class<?>... types) {
        try {
            Method method = MessengerViewComponent.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Messenger fixture method is missing: " + name, failure);
        }
    }

    private static Object invoke(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw new AssertionError("Messenger fixture draw failed", failure.getCause());
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Messenger fixture invocation failed", failure);
        }
    }

    private void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
