package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;

/** Native RenderPearl geometry and queue boundaries for HUD-only shaders. */
public final class HudGui {
    public static final VertexFormat MASK_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA8_UNORM)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("UV1", GpuFormat.RG16_SINT)
            .addAttribute("UV2", GpuFormat.RG16_SINT).build();
    public static final RenderPipeline KEY_MASK = pipeline("key_mask", false, false);
    public static final RenderPipeline MINIMAP = pipeline("minimap", true, true);
    public static final RenderPipeline MINIMAP_SYMBOL = pipeline("minimap", false, false);

    private HudGui() { }

    private static RenderPipeline pipeline(String name, boolean texture, boolean terrain) {
        var shader = Identifier.fromNamespaceAndPath("phaze", "core/" + name);
        var builder = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("phaze", "pipeline/" + name + (terrain ? "_terrain" : "_symbol")))
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexShader(shader).withFragmentShader(shader)
                .withVertexBinding(0, MASK_FORMAT).withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).withCull(false);
        if (texture) builder.withBindGroupLayout(PhazePipelines.samplers(1));
        if (terrain) builder.withShaderDefine("TERRAIN_MAP");
        return builder.build();
    }

    public static VertexConsumer vertex(VertexConsumer out, org.joml.Matrix3x2fc p, float x, float y) {
        return out.addVertex(p.m00()*x+p.m10()*y+p.m20(), p.m01()*x+p.m11()*y+p.m21(), 0);
    }

    public static Matrix3x2f pose(PhazeGraphics context) {
        var matrix = context.pose().last().pose();
        return new Matrix3x2f(matrix.m00(), matrix.m01(), matrix.m10(), matrix.m11(), matrix.m30(), matrix.m31());
    }

    public static ScreenRectangle clip(PhazeGraphics context) {
        ScreenRectangle nativeClip = context.vanilla().scissorStack.peek();
        ScreenRectangle customClip = PhazeGraphics.clipArea();
        return nativeClip == null ? customClip : customClip == null ? nativeClip : nativeClip.intersection(customClip);
    }

    public static void submit(PhazeGraphics context, GuiElementRenderState element) {
        GuiBatch.use(context);
        GuiBatch.flush();
        context.vanilla().guiRenderState.addGuiElement(element);
    }
}
