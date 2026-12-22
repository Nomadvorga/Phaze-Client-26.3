package vorga.phazeclient.api.system.cursor;

import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

public final class CursorManager {

    public static final int SHAPE_ARROW = 0x36001;
    public static final int SHAPE_HAND = 0x36004;
    public static final int SHAPE_BEAM = 0x36002;
    public static final int SHAPE_NOT_ALLOWED = 0x3600A;
    public static final int SHAPE_MOVE = 0x36009;
    public static final int SHAPE_VRESIZE = 0x36006;
    public static final int SHAPE_HRESIZE = 0x36005;

    private static final long SCROLL_OVERRIDE_NANOS = 150L * 1_000_000L;

    private static int requestedShape = SHAPE_ARROW;
    private static int requestedPriority = 0;
    private static int desiredShape = SHAPE_ARROW;
    private static boolean screenActive = false;

    private static int scrollOverrideShape = 0;
    private static long scrollOverrideUntilNanos = 0L;

    private static int dragOverrideShape = 0;

    private CursorManager() {}

    public static void beginFrame() {
        requestedShape = SHAPE_ARROW;
        requestedPriority = 0;
        screenActive = true;
    }

    public static void requestHand() {
        requestShape(SHAPE_HAND, 1);
    }

    public static void requestBeam() {
        requestShape(SHAPE_BEAM, 5);
    }

    public static void requestNotAllowed() {
        requestShape(SHAPE_NOT_ALLOWED, 4);
    }

    public static void requestMove() {
        requestShape(SHAPE_MOVE, 3);
    }

    public static void requestHorizontalResize() {
        requestShape(SHAPE_HRESIZE, 2);
    }

    public static void requestVerticalResize() {
        requestShape(SHAPE_VRESIZE, 2);
    }

    public static void beginDrag(int shape) {
        if (!vorga.phazeclient.implement.features.modules.other.Animations.getInstance().isDynamicCursorEnabled()) {
            return;
        }
        if (dragOverrideShape == shape) {
            return;
        }
        dragOverrideShape = shape;
        applyShape(shape);
    }

    public static void endDrag() {
        dragOverrideShape = 0;
    }

    public static void notifyScroll(double horizontal, double vertical) {
        if (!vorga.phazeclient.implement.features.modules.other.Animations.getInstance().isDynamicCursorEnabled()) {
            return;
        }
        double absH = Math.abs(horizontal);
        double absV = Math.abs(vertical);
        if (absH == 0.0 && absV == 0.0) {
            return;
        }
        int shape = absV >= absH ? SHAPE_VRESIZE : SHAPE_HRESIZE;
        scrollOverrideShape = shape;
        scrollOverrideUntilNanos = System.nanoTime() + SCROLL_OVERRIDE_NANOS;
        applyShape(shape);
    }

    public static void endFrame(boolean dynamicEnabled) {
        if (!screenActive) {
            return;
        }
        screenActive = false;
        int target;
        if (!dynamicEnabled) {
            target = SHAPE_ARROW;
            scrollOverrideShape = 0;
            scrollOverrideUntilNanos = 0L;
            dragOverrideShape = 0;
        } else if (dragOverrideShape != 0) {
            target = dragOverrideShape;
        } else if (scrollOverrideShape != 0 && System.nanoTime() < scrollOverrideUntilNanos) {
            target = scrollOverrideShape;
        } else {
            if (scrollOverrideShape != 0) {
                scrollOverrideShape = 0;
                scrollOverrideUntilNanos = 0L;
            }
            target = requestedShape;
        }
        applyShape(target);
    }

    public static void forceArrow() {
        applyShape(SHAPE_ARROW);
        screenActive = false;
        scrollOverrideShape = 0;
        scrollOverrideUntilNanos = 0L;
        dragOverrideShape = 0;
    }

    private static void applyShape(int shape) {
        desiredShape = shape;
        select(shape);
    }

    public static void reapply() {
        if (desiredShape != SHAPE_ARROW) select(desiredShape);
    }

    private static void select(int shape) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return;
        }
        mc.getWindow().selectCursor(cursorFor(shape));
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

    public static int requestedShape() { return requestedShape; }
    public static int requestedPriority() { return requestedPriority; }
    public static void replayRequest(int shape, int priority) { requestShape(shape, priority); }

    private static void requestShape(int shape, int priority) {
        if (priority < requestedPriority) {
            return;
        }
        if (priority == requestedPriority && requestedShape == SHAPE_BEAM && shape != SHAPE_BEAM) {
            return;
        }
        requestedShape = shape;
        requestedPriority = priority;
    }
}
