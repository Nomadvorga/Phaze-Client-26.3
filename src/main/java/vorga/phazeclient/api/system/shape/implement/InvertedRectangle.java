package vorga.phazeclient.api.system.shape.implement;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.renderer.CompiledShaderProgram;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.client.renderer.ShaderProgram;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import vorga.phazeclient.base.QuickImports;
import vorga.phazeclient.api.system.shape.Shape;
import vorga.phazeclient.api.system.shape.ShapeProperties;

public class InvertedRectangle implements Shape, QuickImports {
    private final ShaderProgram SHADER_KEY = new ShaderProgram(Identifier.fromNamespaceAndPath("phaze", "core/round_inverted"), DefaultVertexFormat.POSITION, ShaderDefines.EMPTY);
    private final Vector3f scratchPosition = new Vector3f();
    private final Vector3f scratchSize = new Vector3f();
    private final Vector4f scratchRound = new Vector4f();

    @Override
    public void render(ShapeProperties shape) {
        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushIfBatching();

        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.ONE_MINUS_DST_COLOR,
                GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ZERO
        );
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();

        if (window() == null) return;
        float scale = (float) window().getGuiScale();

        Matrix4f matrix4f = shape.getMatrix().last().pose();
        Vector3f pos = matrix4f.transformPosition(shape.getX(), shape.getY(), 0, scratchPosition).mul(scale);
        Vector3f size = matrix4f.getScale(scratchSize).mul(scale);
        Vector4f round = scratchRound.set(shape.getRound()).mul(size.y);

        float softness = shape.getSoftness();
        float width = shape.getWidth() * size.x;
        float height = shape.getHeight() * size.y;

        BufferBuilder buffer = tessellator().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        drawEngine.quad(matrix4f, buffer, shape.getX() - softness / 2, shape.getY() - softness / 2, shape.getWidth() + softness, shape.getHeight() + softness);

        CompiledShaderProgram shader = RenderSystem.setShader(SHADER_KEY);

        if (shader == null) return;
        shader.safeGetUniform("size").set(width, height);
        shader.safeGetUniform("location").set(pos.x, window().getScreenHeight() - height - pos.y);
        shader.safeGetUniform("radius").set(round);
        shader.safeGetUniform("softness").set(softness);

        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }
}
