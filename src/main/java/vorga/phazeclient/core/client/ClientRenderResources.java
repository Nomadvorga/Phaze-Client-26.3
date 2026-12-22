package vorga.phazeclient.core.client;

import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.api.system.hud.HudRenderLifecycle;
import vorga.phazeclient.api.system.snapshot.CardSnapshotCache;
import vorga.phazeclient.implement.features.modules.other.PackPreviewRenderer;

public final class ClientRenderResources {
    private static final Logger LOG = LoggerFactory.getLogger("PhazeRenderResources");

    private ClientRenderResources() {}

    public static void close(Minecraft client) {
        if (client == null) return;
        clear(client);
    }

    public static void clear(Minecraft client) {
        if (client == null) return;
        client.execute(() -> {
            release("snapshots", CardSnapshotCache::clearAll);
            release("HUD and 2D caches", HudRenderLifecycle::cleanup);
            release("world overlays", WorldOverlayRenderer::clear);
            release("pack previews", () -> PackPreviewRenderer.clear(client));
        });
    }

    private static void release(String name, Runnable cleanup) {
        try {
            cleanup.run();
        } catch (RuntimeException failure) {
            LOG.warn("Failed to release {}", name, failure);
        }
    }
}
