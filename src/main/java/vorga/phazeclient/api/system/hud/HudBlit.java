package vorga.phazeclient.api.system.hud;

import com.mojang.renderpearl.api.textures.GpuSampler;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;

/** Shared premultiplied-alpha cache composition onto whatever target the caller is drawing into. */
final class HudBlit {
    private HudBlit() {}

    static boolean draw(PhazeOffscreen source, GpuSampler sampler) {
        Minecraft mc = Minecraft.getInstance();
        if (source == null || !source.exists() || mc == null || mc.getWindow() == null) return false;
        int width = mc.getWindow().getWidth(), height = mc.getWindow().getHeight();
        if (width <= 0 || height <= 0) return false;
        source.blit(sampler);
        return true;
    }

    /** A single cropped quad: mouse motion changes only vertices, never the cached pixels or blur source. */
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
