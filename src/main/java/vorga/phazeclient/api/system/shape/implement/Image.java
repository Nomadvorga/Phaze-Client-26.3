package vorga.phazeclient.api.system.shape.implement;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.math.Axis;
import lombok.Setter;
import lombok.experimental.Accessors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.CoreShaders;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.shape.Shape;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.base.QuickImports;
import vorga.phazeclient.base.util.color.ColorUtil;
import vorga.phazeclient.implement.menu.UiMsdfIconAtlas;
import org.joml.Matrix4f;

@Setter
@Accessors(chain = true)
public class Image implements Shape, QuickImports {
    private static final java.util.Map<String, Identifier> IDENTIFIERS = new java.util.HashMap<>();
    private String texture;

    @Override
    public void render(ShapeProperties shape) {
        PoseStack matrix = shape.getMatrix();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        // Parsing validates every path character; menus re-render the same few textures each frame.
        Identifier textureId = IDENTIFIERS.computeIfAbsent(texture, Identifier::parse);
        // Filtering is defined by the image's .mcmeta at load time. Shader texture
        // selection is deferred and cannot make ambient glTexParameteri calls safe.

        float width = shape.getWidth();
        float x = shape.getX() + width;
        float y = shape.getY();

        matrix.pushPose();
        matrix.translate(x, y, 0.0F);
        matrix.mulPose(Axis.ZP.rotationDegrees(shape.getRotation()));
        matrix.translate(-x, -y, 0.0F);

        float rawWidth = shape.getHeight();
        float rawHeight = width;
        float aspectRatio = UiMsdfIconAtlas.resolveAspectRatio(textureId);
        float drawWidth = rawWidth;
        float drawHeight = drawWidth / Math.max(0.0001F, aspectRatio);
        if (drawHeight > rawHeight) {
            drawHeight = rawHeight;
            drawWidth = drawHeight * Math.max(0.0001F, aspectRatio);
        }
        float drawX = x + (rawWidth - drawWidth) * 0.5F;
        float drawY = y + (rawHeight - drawHeight) * 0.5F;

        if (!UiMsdfIconAtlas.renderIcon(matrix, textureId, drawX, drawY, drawWidth, drawHeight, shape.getColor().x)) {
            renderRawTexture(matrix, textureId, drawX, drawY, drawWidth, drawHeight, shape.getColor().x);
        }

        matrix.popPose();

        RenderSystem.disableBlend();
    }

    private static void renderRawTexture(PoseStack matrix, Identifier textureId, float x, float y, float width, float height, int color) {
        Matrix4f positionMatrix = matrix.last().pose();
        if (BatchedRectangle.isBatching()) {
            GuiBatch.texture(textureGlId(textureId)).quad(positionMatrix, x, y, width, height, 0.0F,
                    0.0F, 0.0F, 1.0F, 1.0F, ColorUtil.multShaderColor(color), 0);
            return;
        }
        RenderSystem.setShaderTexture(0, textureId);
        RenderSystem.setShader(CoreShaders.POSITION_TEX_COLOR);

        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        emitTexturedQuad(buffer, positionMatrix, x, y, width, height, color);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    /** Unit-UV quad, in the vertex order the eager {@code POSITION_TEX_COLOR} path always used. */
    public static void emitTexturedQuad(VertexConsumer consumer, Matrix4f matrix, float x, float y, float width, float height, int color) {
        consumer.addVertex(matrix, x, y, 0.0F).setUv(0.0F, 0.0F).setColor(color);
        consumer.addVertex(matrix, x, y + height, 0.0F).setUv(0.0F, 1.0F).setColor(color);
        consumer.addVertex(matrix, x + width, y + height, 0.0F).setUv(1.0F, 1.0F).setColor(color);
        consumer.addVertex(matrix, x + width, y, 0.0F).setUv(1.0F, 0.0F).setColor(color);
    }

    /** GL name of a (lazily loaded) texture, as {@link RenderSystem#setShaderTexture(int, Identifier)} resolves it. */
    public static int textureGlId(Identifier textureId) {
        return Minecraft.getInstance().getTextureManager().getTexture(textureId).getId();
    }
}
