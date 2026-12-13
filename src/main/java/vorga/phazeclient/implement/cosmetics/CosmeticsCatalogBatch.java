package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.gfx.PhazeMeshData;
import vorga.phazeclient.api.system.gfx.PhazePipelines;

/** Draw catalog geometry immediately into the menu's active capture target. */
final class CosmeticsCatalogBatch extends SubmitNodeStorage {
    private ByteBufferBuilder vertices;
    private BufferBuilder builder;
    private Identifier active;
    private float opacity;

    void begin(float alpha) {
        flush();
        opacity = Math.clamp(alpha, 0, 1);
    }

    void draw(PoseStack stack, Identifier texture, CustomGeometryRenderer geometry) {
        if (!texture.equals(active)) {
            flush();
            if (vertices == null) vertices = new ByteBufferBuilder(65536);
            active = texture;
            builder = new BufferBuilder(vertices, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR) {
                @Override
                public void addVertex(float x, float y, float z, int color, float u, float v, int overlay,
                                      int light, float nx, float ny, float nz) {
                    float shade = Math.clamp(.78F + ny * -.12F + nx * .09F + Math.abs(nz) * .1F, .5F, 1F);
                    addVertex(x, y, z).setUv(u, v).setColor(Math.round((color >> 16 & 255) * shade),
                            Math.round((color >> 8 & 255) * shade), Math.round((color & 255) * shade),
                            Math.round((color >>> 24) * opacity));
                }
            };
        }
        geometry.render(stack.last(), builder);
    }

    void flush() {
        if (builder == null) return;
        var texture = Minecraft.getInstance().getTextureManager().getTexture(active);
        var mesh = builder.build();
        builder = null;
        active = null;
        if (mesh != null) PhazeMeshData.submit(mesh, PhazePipelines.COSMETIC_MODEL,
                texture.getTextureView(), texture.getSampler());
    }

    void close() {
        if (vertices != null) vertices.close();
        vertices = null;
        builder = null;
        active = null;
    }
}
