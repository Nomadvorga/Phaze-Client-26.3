package vorga.phazeclient.api.system.cursor;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.screens.Screen;
import vorga.phazeclient.implement.menu.ItemPickerScreen;
import vorga.phazeclient.implement.menu.MainMenuScreen;
import vorga.phazeclient.implement.menu.MenuScreen;

public final class CursorManager {
    public static final int SHAPE_ARROW = 0x36001;
    public static final int SHAPE_HAND = 0x36004;
    public static final int SHAPE_BEAM = 0x36002;
    public static final int SHAPE_NOT_ALLOWED = 0x3600a;
    public static final int SHAPE_MOVE = 0x36009;
    public static final int SHAPE_VRESIZE = 0x36006;
    public static final int SHAPE_HRESIZE = 0x36005;

    private static final long SCROLL_OVERRIDE_NANOS = 150L * 1_000_000L;
    private static Screen owner;
    private static boolean frameActive;
    private static int requestedShape = SHAPE_ARROW;
    private static int requestedPriority;
    private static int scrollOverrideShape;
    private static long scrollOverrideUntilNanos;
    private static int dragOverrideShape;

    private CursorManager() {}

    public static boolean ownsCursor(Screen screen) {
        return screen != null && (screen.getClass() == MenuScreen.class
                || screen.getClass() == MainMenuScreen.class || screen.getClass() == ItemPickerScreen.class);
    }

    public static void beginFrame(Screen screen) {
        if (!ownsCursor(screen) || screen != currentScreen()) {
            reset();
            return;
        }
        if (owner != screen) reset();
        owner = screen;
        requestedShape = SHAPE_ARROW;
        requestedPriority = 0;
        frameActive = true;
    }

    public static void requestHand() { requestShape(SHAPE_HAND, 1); }
    public static void requestBeam() { requestShape(SHAPE_BEAM, 5); }
    public static void requestNotAllowed() { requestShape(SHAPE_NOT_ALLOWED, 4); }
    public static void requestMove() { requestShape(SHAPE_MOVE, 3); }
    public static void requestHorizontalResize() { requestShape(SHAPE_HRESIZE, 2); }
    public static void requestVerticalResize() { requestShape(SHAPE_VRESIZE, 2); }

    public static int requestedShape() { return requestedShape; }
    public static int requestedPriority() { return requestedPriority; }

    public static void replayRequest(int shape, int priority) {
        requestShape(shape, priority);
    }

    public static void beginDrag(int shape) {
        if (!hasOwner()) return;
        dragOverrideShape = shape;
    }

    public static void endDrag() {
        dragOverrideShape = 0;
    }

    public static void notifyScroll(double horizontal, double vertical) {
        if (!hasOwner()) return;
        double absH = Math.abs(horizontal);
        double absV = Math.abs(vertical);
        if (absH == 0.0 && absV == 0.0) return;
        scrollOverrideShape = absV >= absH ? SHAPE_VRESIZE : SHAPE_HRESIZE;
        scrollOverrideUntilNanos = System.nanoTime() + SCROLL_OVERRIDE_NANOS;
    }

    public static void endFrame(Screen screen, PhazeGraphics context) {
        if (!frameActive || owner != screen || !hasOwner()) return;
        frameActive = false;
        int shape;
        if (dragOverrideShape != 0) {
            shape = dragOverrideShape;
        } else if (scrollOverrideShape != 0 && System.nanoTime() < scrollOverrideUntilNanos) {
            shape = scrollOverrideShape;
        } else {
            scrollOverrideShape = 0;
            scrollOverrideUntilNanos = 0L;
            if (requestedPriority == 0) return;
            shape = requestedShape;
        }
        context.vanilla().requestCursor(cursorFor(shape));
    }

    public static void reset() {
        owner = null;
        frameActive = false;
        requestedShape = SHAPE_ARROW;
        requestedPriority = 0;
        scrollOverrideShape = 0;
        scrollOverrideUntilNanos = 0L;
        dragOverrideShape = 0;
    }

    private static boolean hasOwner() {
        if (owner != null && ownsCursor(owner) && owner == currentScreen()) return true;
        reset();
        return false;
    }

    private static void requestShape(int shape, int priority) {
        if (!frameActive || !hasOwner() || priority < requestedPriority) return;
        if (priority == requestedPriority && requestedShape == SHAPE_BEAM && shape != SHAPE_BEAM) return;
        requestedShape = shape;
        requestedPriority = priority;
    }

    static CursorType cursorFor(int shape) {
        return switch (shape) {
            case SHAPE_HAND -> CursorTypes.POINTING_HAND;
            case SHAPE_BEAM -> CursorTypes.IBEAM;
            case SHAPE_NOT_ALLOWED -> CursorTypes.NOT_ALLOWED;
            case SHAPE_MOVE -> CursorTypes.RESIZE_ALL;
            case SHAPE_VRESIZE -> CursorTypes.RESIZE_NS;
            case SHAPE_HRESIZE -> CursorTypes.RESIZE_EW;
            default -> CursorType.DEFAULT;
        };
    }

    public static void endFrame(Screen screen, net.minecraft.client.gui.GuiGraphicsExtractor context) {
        endFrame(screen, PhazeGraphics.of(context));
    }
    private static void applyShape(int shape) {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.getWindow() != null) client.getWindow().selectCursor(cursorFor(shape));
    }
    public static void reapply() {
        if (hasOwner() && (dragOverrideShape != 0 || requestedPriority > 0 || scrollOverrideUntilNanos > System.nanoTime()))
            applyShape(dragOverrideShape != 0 ? dragOverrideShape : scrollOverrideUntilNanos > System.nanoTime() ? scrollOverrideShape : requestedShape);
    }
    public static void cleanup() { reset(); }
    /** Compatibility for the target frame mixin; ownership remains screen scoped. */
    public static void beginFrame() { beginFrame(currentScreen()); }
    public static void endFrame(boolean dynamicEnabled) {
        if (!dynamicEnabled) { forceArrow(); return; }
        if (!frameActive || !hasOwner()) return;
        frameActive = false;
        if (dragOverrideShape != 0) applyShape(dragOverrideShape);
        else if (scrollOverrideShape != 0 && System.nanoTime() < scrollOverrideUntilNanos) applyShape(scrollOverrideShape);
        else applyShape(requestedShape);
    }
    public static void forceArrow() { if (owner != null) applyShape(SHAPE_ARROW); reset(); }
    private static Screen currentScreen() {
        Minecraft client = Minecraft.getInstance();
        return client == null ? null : client.gui.screen();
    }
}
