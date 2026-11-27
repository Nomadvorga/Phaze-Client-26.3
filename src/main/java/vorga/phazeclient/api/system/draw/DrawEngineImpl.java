package vorga.phazeclient.api.system.draw;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import net.minecraft.client.renderer.CoreShaders;
import vorga.phazeclient.base.QuickImports;
import org.joml.Matrix4f;

import static com.mojang.renderpearl.api.vertex.VertexFormat.Mode.QUADS;
import static com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR;

@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class DrawEngineImpl implements DrawEngine, QuickImports {
    @Override
    public void quad(Matrix4f matrix4f, BufferBuilder buffer, float x, float y, float width, float height) {
        buffer.addVertex(matrix4f, x, y, 0);
        buffer.addVertex(matrix4f, x, y + height, 0);
        buffer.addVertex(matrix4f, x + width, y + height, 0);
        buffer.addVertex(matrix4f, x + width, y, 0);
    }

    @Override
    public void quad(Matrix4f matrix4f, BufferBuilder buffer, float x, float y, float width, float height, int color) {
        buffer.addVertex(matrix4f, x, y, 0).setColor(color);
        buffer.addVertex(matrix4f, x, y + height, 0).setColor(color);
        buffer.addVertex(matrix4f, x + width, y + height, 0).setColor(color);
        buffer.addVertex(matrix4f, x + width, y, 0).setColor(color);
    }

    @Override
    public void quad(Matrix4f matrix4f, float x, float y, float width, float height, int color) {
        RenderSystem.setShader(CoreShaders.POSITION_TEX_COLOR);
        BufferBuilder buffer = tessellator().begin(QUADS, POSITION_TEX_COLOR);
        buffer.addVertex(matrix4f, x, y + height, 0).setUv(0, 0).setColor(color);
        buffer.addVertex(matrix4f, x + width, y + height, 0).setUv(0, 1).setColor(color);
        buffer.addVertex(matrix4f, x + width, y, 0).setUv(1, 1).setColor(color);
        buffer.addVertex(matrix4f, x, y, 0).setUv(1, 0).setColor(color);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }
}
