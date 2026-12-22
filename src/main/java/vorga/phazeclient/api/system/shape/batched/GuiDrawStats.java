package vorga.phazeclient.api.system.shape.batched;

public final class GuiDrawStats {
    public static int rectDraws;
    public static int msdfDraws;
    public static int stateSnapshots;
    public static int bufferDraws;
    public static int scissorChanges;
    public static int batchInstances;
    public static int menuCaptures;
    public static int menuReplays;
    public static int catalogCaptures;

    private GuiDrawStats() {
    }

    public static void reset() {
        rectDraws = 0;
        msdfDraws = 0;
        stateSnapshots = 0;
        bufferDraws = 0;
        scissorChanges = 0;
        batchInstances = 0;
        menuCaptures = menuReplays = 0;
        catalogCaptures = 0;
    }
}
