package vorga.phazeclient.api.system.motionblur;

import com.mojang.blaze3d.platform.Monitor;
import net.minecraft.client.Minecraft;

public class MonitorInfoProvider {
    private static int lastMonitorId = Integer.MIN_VALUE;
    private static int lastRefreshRate = 60;
    private static long lastCheckTime = 0;
    private static final long CHECK_INTERVAL_NS = 1_000_000_000L;

    public static void updateDisplayInfo() {
        long now = System.nanoTime();
        if (now - lastCheckTime < CHECK_INTERVAL_NS) return;
        lastCheckTime = now;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) return;

        // The monitor holding most of the window, which is also the one a fullscreen window is on.
        Monitor monitor = mc.getWindow().findBestMonitor();
        int id = monitor != null ? monitor.id() : -1;
        if (id != lastMonitorId) {
            lastRefreshRate = monitor != null ? Math.round(monitor.currentMode().getRefreshRate()) : 60;
            lastMonitorId = id;
        }
    }

    public static int getRefreshRate() {
        return lastRefreshRate;
    }
}
