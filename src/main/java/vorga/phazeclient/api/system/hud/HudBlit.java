package vorga.phazeclient.api.system.hud;

import com.mojang.renderpearl.api.textures.GpuSampler;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;

public final class HudBlit {
    private HudBlit() {}

    public static boolean draw(PhazeOffscreen source, GpuSampler sampler) {
        Minecraft mc = Minecraft.getInstance();
        if (source == null || !source.exists() || mc == null || mc.getWindow() == null) return false;
        int width = mc.getWindow().getWidth(), height = mc.getWindow().getHeight();
        if (width <= 0 || height <= 0) return false;
        source.blit(sampler);
        return true;
    }

    public static boolean drawRegions(PhazeOffscreen source, GpuSampler sampler, java.util.List<HudBlurPlanner.Rect> regions) {
        if (regions == null) return draw(source, sampler);
        if (source == null || !source.exists()) return false;
        for (var r : regions) {
            float right = r.x() + r.width(), bottom = r.y() + r.height();
            source.blit(sampler, r.x(), r.y(), right, bottom,
                    r.x() / (float) source.width(), 1 - r.y() / (float) source.height(),
                    right / source.width(), 1 - bottom / source.height());
        }
        return true;
    }

    static boolean drawTransformed(PhazeOffscreen source, GpuSampler sampler, HudCachedTransform captured, float x, float y, float scale) {
        Minecraft mc = Minecraft.getInstance();
        if (source == null || !source.exists() || captured == null || mc == null || mc.getWindow() == null
                || !Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(scale) || scale <= 0) return false;
        int width = mc.getWindow().getWidth(), height = mc.getWindow().getHeight();
        if (width <= 0 || height <= 0) return false;
        float left = captured.mapX(captured.left(), x, scale), right = captured.mapX(captured.right(), x, scale);
        float top = captured.mapY(captured.top(), y, scale), bottom = captured.mapY(captured.bottom(), y, scale);
        float u0 = captured.left() / (float) source.width(), u1 = captured.right() / (float) source.width();
        float v0 = 1 - captured.top() / (float) source.height(), v1 = 1 - captured.bottom() / (float) source.height();
        source.blit(sampler, left, top, right, bottom, u0, v0, u1, v1);
        return true;
    }
}
