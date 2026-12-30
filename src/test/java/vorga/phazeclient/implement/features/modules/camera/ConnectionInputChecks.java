package vorga.phazeclient.implement.features.modules.camera;

import static vorga.phazeclient.base.util.input.KeyCodes.*;

public final class ConnectionInputChecks {
    public static void main(String[] args) {
        Zoom zoom = Zoom.getInstance();
        check(!zoom.route(KEY_UNKNOWN, PRESS, true));
        for (int code : new int[]{ KEY_C, MOUSE_BUTTON_4 }) {
            zoom.keybind.setKey(code);
            zoom.hold.setValue(true);
            check(!zoom.route(code, PRESS, false));
            check(!zoom.route(code, RELEASE, true));
            check(zoom.route(code, PRESS, true) && Zoom.isZoomActive());
            check(zoom.route(code, REPEAT, true) && Zoom.isZoomActive());
            check(!zoom.route(code, RELEASE, false) && !Zoom.isZoomActive());
            zoom.hold.setValue(false);
            check(zoom.route(code, PRESS, true));
            check(zoom.route(code, RELEASE, true) && Zoom.isZoomActive());
            check(zoom.route(code, PRESS, true) && !Zoom.isZoomActive());
            zoom.deactivate();
            check(!zoom.route(code, RELEASE, true));
        }
    }

    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
}
