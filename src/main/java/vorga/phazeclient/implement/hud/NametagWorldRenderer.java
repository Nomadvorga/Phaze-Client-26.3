package vorga.phazeclient.implement.hud;

/** Scoped true entity distance for native prepared label submissions. No reconstructed background geometry. */
public final class NametagWorldRenderer {
    private static double entityDistanceSquared = Double.NaN;
    private NametagWorldRenderer() {}
    public static void beginEntity(float distance) { entityDistanceSquared = (double) distance * distance; }
    public static void endEntity() { entityDistanceSquared = Double.NaN; }
    public static double distanceSquared(double fallback) {
        return Double.isNaN(entityDistanceSquared) ? fallback : entityDistanceSquared;
    }
}
