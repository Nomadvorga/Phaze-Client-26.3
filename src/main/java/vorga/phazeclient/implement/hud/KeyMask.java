package vorga.phazeclient.implement.hud;

import vorga.phazeclient.api.system.hud.HudGui;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormatElement;
import net.minecraft.client.renderer.RenderPipelines;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

/** One quad per active geometric effect, including at fractional key sizes. */
record KeyMask(Matrix3x2f pose, ScreenRectangle scissorArea, ScreenRectangle bounds, float width, float height,
               int shape, int progress, int color) implements GuiElementRenderState {
    private static final RenderPipeline PIPELINE = HudGui.KEY_MASK;

    static void draw(PhazeGraphics context, float w, float h, int shape, float progress, int color) {
        if ((color >>> 24) == 0) return;
        var pose = HudGui.pose(context);
        var box = new ScreenRectangle(0, 0, (int) Math.ceil(w), (int) Math.ceil(h)).transformMaxBounds(pose);
        var clip = HudGui.clip(context);
        if (clip != null && (box = clip.intersection(box)) == null) return;
        HudGui.submit(context, new KeyMask(pose, clip, box, w, h, shape, Math.round(progress * 32000), color));
    }

    @Override public RenderPipeline pipeline() { return PIPELINE; }
    @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }
    @Override public void buildVertices(VertexConsumer out) {
        vertex(out, 0, 0);
        vertex(out, 0, 1);
        vertex(out, 1, 1);
        vertex(out, 1, 0);
    }

    private void vertex(VertexConsumer out, int x, int y) {
        HudGui.vertex(out, pose, x * width, y * height).setColor(color).setUv(x, y)
                .setUv1(Math.round(width * 2), Math.round(height * 2)).setUv2(shape, progress);
    }
}
