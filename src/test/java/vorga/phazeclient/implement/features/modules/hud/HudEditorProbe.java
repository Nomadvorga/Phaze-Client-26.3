package vorga.phazeclient.implement.features.modules.hud;

import vorga.phazeclient.api.system.gfx.PhazeOffscreen;

/** Test-only observations. No counters or instrumentation are shipped in the client jar. */
public final class HudEditorProbe {
    public static boolean recording;
    public static int batchCaptures, childCaptures, cachedItems, cachedModels, uncachedModels, blurMasks, chatRenders, capturedChat;
    public static PhazeOffscreen batchFramebuffer, childFramebuffer;

    private HudEditorProbe() {}

    public static void start() {
        batchCaptures = childCaptures = cachedItems = cachedModels = uncachedModels = blurMasks = chatRenders = capturedChat = 0;
        batchFramebuffer = childFramebuffer = null;
        recording = true;
    }

    public static void capture(boolean child) {
        if (!recording) return;
        if (child) {
            childCaptures++;
            childFramebuffer = PhazeOffscreen.capturing();
        } else {
            batchCaptures++;
            batchFramebuffer = PhazeOffscreen.capturing();
        }
    }

    public static void model() {
        if (!recording) return;
        if (PhazeOffscreen.capturing() != null) cachedModels++;
        else uncachedModels++;
    }

    public static Counts counts() {
        return new Counts(batchCaptures, childCaptures, cachedItems, cachedModels, blurMasks);
    }

    public record Counts(int batch, int child, int items, int models, int blur) {}
}
