package vorga.phazeclient.api.system.shape.implement;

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
import vorga.phazeclient.api.system.shape.Shape;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.base.QuickImports;
import vorga.phazeclient.base.util.color.ColorUtil;

public class Arc implements Shape, QuickImports {
    private final ShaderProgram SHADER_KEY = new ShaderProgram(Identifier.fromNamespaceAndPath("phaze", "core/arc"), DefaultVertexFormat.POSITION, ShaderDefines.EMPTY);
    private final Vector3f scratchPosition = new Vector3f();
    private final Vector3f scratchSize = new Vector3f();
    private final Vector4f scratchRound = new Vector4f();

    @Override
    public void render(ShapeProperties shape) {
        // Arc opens its own Tessellator BufferBuilder; the shared
        // Tessellator only allows ONE active buffer, so any pending
        // BatchedRectangle batch must flush first or its tessellator
        // .begin() would collide with ours.
        vorga.phazeclient.api.system.shape.batched.BatchedRectangle.flushIfBatching();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();

        if (window() == null) return;
        float scale = (float) window().getGuiScale();
        float alpha = RenderSystem.getShaderColor()[3];

        Matrix4f matrix4f = shape.getMatrix().last().pose();
        Vector3f pos = matrix4f.transformPosition(shape.getX(), shape.getY(), 0, scratchPosition).mul(scale);
        Vector3f size = matrix4f.getScale(scratchSize).mul(scale);
        Vector4f round = scratchRound.set(shape.getRound()).mul(size.y);

        float width = shape.getWidth() * size.x;
        float height = shape.getHeight() * size.y;

        BufferBuilder buffer = tessellator().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        drawEngine.quad(matrix4f, buffer, shape.getX(), shape.getY(), shape.getWidth(), shape.getHeight());

        CompiledShaderProgram shader = RenderSystem.setShader(SHADER_KEY);
        if (shader == null) return;
        shader.safeGetUniform("size").set(width, height);
        shader.safeGetUniform("location").set(pos.x, window().getScreenHeight() - height - pos.y);
        shader.safeGetUniform("radius").set(round.x);
        shader.safeGetUniform("thickness").set(shape.getThickness());
        shader.safeGetUniform("start").set(shape.getStart());
        shader.safeGetUniform("end").set(shape.getEnd());
        shader.safeGetUniform("color1").set(ColorUtil.redf(shape.getColor().x),ColorUtil.greenf(shape.getColor().x),ColorUtil.bluef(shape.getColor().x),ColorUtil.alphaf(ColorUtil.multAlpha(shape.getColor().x,alpha)));
        shader.safeGetUniform("color2").set(ColorUtil.redf(shape.getColor().y),ColorUtil.greenf(shape.getColor().y),ColorUtil.bluef(shape.getColor().y),ColorUtil.alphaf(ColorUtil.multAlpha(shape.getColor().y,alpha)));

        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.disableBlend();
    }
}
