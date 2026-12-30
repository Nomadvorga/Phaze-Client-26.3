package vorga.phazeclient.implement.cosmetics;

import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

import java.util.concurrent.atomic.AtomicLong;

public final class CosmeticPreviewResources {
    private static final AtomicLong REVISION = new AtomicLong();
    private static ResourceManager registeredManager;

    private CosmeticPreviewResources() { }

    public static synchronized void track(ResourceManager manager) {
        if (manager == registeredManager || !(manager instanceof ReloadableResourceManager reloadable)) return;
        registeredManager = manager;
        reloadable.registerReloadListener((ResourceManagerReloadListener) ignored -> invalidate());
    }

    public static long revision() { return REVISION.get(); }
    public static void invalidate() { REVISION.incrementAndGet(); }
}
