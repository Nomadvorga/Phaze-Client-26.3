package vorga.phazeclient.implement.menu;

/** Pointer coordinates plus the persistent Phaze button code. */
public record MenuPointer(double x, double y, int button) {
    public int buttonInfo() { return button; }
}
