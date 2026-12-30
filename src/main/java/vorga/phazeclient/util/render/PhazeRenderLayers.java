package vorga.phazeclient.util.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.*;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.rendertype.*;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** World overlay layers with native reversed depth and the v1.31 blend contracts. */
public final class PhazeRenderLayers {
    private static final RenderType HITBOX_FILL = layer("hitbox_fill", PhazePipelines.WORLD_QUADS, null);
    private static final RenderType BLOCK_FILL = layer("block_fill", PhazePipelines.WORLD_QUADS_BIASED, null);
    private static final RenderType TRIANGLES = layer("world_triangles", PhazePipelines.WORLD_GLOW, null);
    private static final RenderPipeline THICK_LINES_PIPELINE = RenderPipeline.builder(net.minecraft.client.renderer.RenderPipelines.LINES_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("phaze", "pipeline/thick_lines"))
            .withDepthStencilState(PhazePipelines.DEPTH_LEQUAL).build();
    private static final Map<Float, RenderType> LINES = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderType> TEXTURED = new ConcurrentHashMap<>();
    private PhazeRenderLayers() {}
    private static RenderType layer(String name, RenderPipeline pipeline, Identifier texture) {
        var setup = RenderSetup.builder(pipeline).setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING).sortOnUpload();
        if (texture != null) setup.withTexture("Sampler0", texture);
        return RenderType.create("phaze_" + name, setup.createRenderSetup());
    }
    public static RenderType getHitboxFill() { return HITBOX_FILL; }
    public static RenderType getBlockFill() { return BLOCK_FILL; }
    public static RenderType getTriangles() { return TRIANGLES; }
    public static RenderType getThickLines(float width) {
        return LINES.computeIfAbsent(width, value -> layer("thick_lines_" + value, THICK_LINES_PIPELINE, null));
    }
    public static RenderType getTextured(Identifier texture) {
        return TEXTURED.computeIfAbsent(texture, value -> layer("world_textured_" + value, PhazePipelines.WORLD_TEXTURED_GLOW, value));
    }
}
