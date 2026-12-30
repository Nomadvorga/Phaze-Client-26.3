package vorga.phazeclient.api.system.hud;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeDraw;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeTarget;
import vorga.phazeclient.api.system.gfx.PhazeUniforms;

import java.util.List;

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

    public static boolean drawRegions(PhazeOffscreen source, GpuSampler sampler, List<HudBlurPlanner.Rect> regions) {
        if (regions == null) return draw(source, sampler);
        GpuTextureView view = source == null ? null : source.colorView();
        if (view == null || view.isClosed()) return false;
        for (int first = 0; first < regions.size(); first += RegionBatch.CAPACITY) {
            PhazeGfx.submit(new RegionBatch(view, sampler, regions, first));
        }
        return true;
    }

    private static final class RegionBatch implements PhazeDraw {
        private static final int CAPACITY = PhazeUniforms.LARGE_BLOCK_BYTES / (4 * Float.BYTES) - 1;
        private final GpuTextureView view;
        private final GpuSampler sampler;
        private final int count;
        private final float[] params;
        private CompiledRenderPipeline pipeline;
        private GpuBufferSlice block;

        RegionBatch(GpuTextureView view, GpuSampler sampler, List<HudBlurPlanner.Rect> regions, int first) {
            this.view = view;
            this.sampler = sampler;
            count = Math.min(CAPACITY, regions.size() - first);
            params = new float[4 * (1 + count)];
            params[2] = view.getWidth(0);
            params[3] = view.getHeight(0);
            for (int index = 0; index < count; index++) {
                var rect = regions.get(first + index);
                int offset = 4 * (1 + index);
                params[offset] = rect.x();
                params[offset + 1] = rect.y();
                params[offset + 2] = rect.x() + rect.width();
                params[offset + 3] = rect.y() + rect.height();
            }
        }

        @Override public boolean prepare(PhazeTarget target) {
            pipeline = PhazePipelines.compiled(PhazePipelines.BLIT_REGIONS);
            if (pipeline == null || view.isClosed()) return false;
            params[0] = target.width();
            params[1] = target.height();
            block = PhazeUniforms.writeLarge(params);
            return true;
        }

        @Override public void draw(RenderPass pass, PhazeTarget target) {
            pass.setPipeline(pipeline);
            pass.setUniform("InSampler", view, sampler);
            pass.setUniform("PhazeParams", block);
            pass.draw(4, count, 0, 0);
        }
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
