package vorga.phazeclient.implement.cosmetics;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;


import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

public final class CosmeticItemIcon extends TrackingItemStackRenderState {
    private static final RenderPipeline PIPELINE = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("phaze", "pipeline/cosmetic_item_icon"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("phaze", "core/cosmetic_item_icon"))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA)).build());

    private final int color;

    private CosmeticItemIcon(float saturation, float alpha) {
        color = Math.round(Math.clamp(alpha, 0, 1) * 255) << 24
                | Math.round(Math.clamp(saturation, 0, 1) * 255) << 16;
    }

    public static void draw(PhazeGraphics context, ItemStack stack, int x, int y, float saturation, float alpha) {
        if (stack.isEmpty() || alpha <= 0) return;
        Minecraft client = Minecraft.getInstance();
        CosmeticItemIcon model = new CosmeticItemIcon(saturation, alpha);
        client.getItemModelResolver().updateForTopItem(model, stack, ItemDisplayContext.GUI,
                client.level, client.player, 0);
        context.pose();
        var clip = PhazeGraphics.clipArea();
        var nativeClip = context.vanilla().scissorStack.peek();
        if(clip==null)clip=nativeClip;
        else if(nativeClip!=null){clip=clip.intersection(nativeClip);if(clip==null)return;}
        context.vanilla().guiRenderState.addItem(new GuiItemRenderState(
                new Matrix3x2f(context.vanilla().pose()), model, x, y, clip));
    }

    public BlitRenderState quad(BlitRenderState source) {
        return new BlitRenderState(PIPELINE, source.textureSetup(), source.pose(),
                source.x0(), source.y0(), source.x1(), source.y1(), source.u0(), source.u1(), source.v0(), source.v1(),
                color, source.scissorArea(), source.bounds());
    }
}
