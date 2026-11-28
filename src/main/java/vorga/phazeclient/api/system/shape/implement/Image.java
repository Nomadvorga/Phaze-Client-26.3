package vorga.phazeclient.api.system.shape.implement;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import lombok.Setter;
import lombok.experimental.Accessors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;
import vorga.phazeclient.api.system.shape.Shape;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.base.QuickImports;
import vorga.phazeclient.base.util.color.ColorUtil;
import vorga.phazeclient.implement.menu.UiMsdfIconAtlas;

@Setter
@Accessors(chain = true)
public class Image implements Shape, QuickImports {
    private static final java.util.Map<String, Identifier> IDENTIFIERS = new java.util.HashMap<>();
    private String texture;

    @Override
    public void render(ShapeProperties shape) {
        PoseStack matrix = shape.getMatrix();

        // Parsing validates every path character; menus re-render the same few textures each frame.
        Identifier textureId = IDENTIFIERS.computeIfAbsent(texture, Identifier::parse);
        // Filtering is defined by the image's .mcmeta at load time, through the texture's sampler.

        float width = shape.getWidth();
        float x = shape.getX() + width;
        float y = shape.getY();

        matrix.pushPose();
        matrix.translate(x, y, 0.0F);
        matrix.rotate(Axis.ZP.rotationDegrees(shape.getRotation()));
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
    }

    private static void renderRawTexture(PoseStack matrix, Identifier textureId, float x, float y, float width, float height, int color) {
        Matrix4f positionMatrix = matrix.last().pose();
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(textureId);
        if (BatchedRectangle.isBatching()) {
            GuiBatch.texture(texture.getTextureView(), texture.getSampler()).quad(positionMatrix, x, y, width, height, 0.0F,
                    0.0F, 0.0F, 1.0F, 1.0F, ColorUtil.multShaderColor(color), 0);
            return;
        }
        float[] modulator = PhazeGfx.getShaderColor();
        float[] params = {
                ColorUtil.redf(color), ColorUtil.greenf(color), ColorUtil.bluef(color), ColorUtil.alphaf(color),
                modulator[0], modulator[1], modulator[2], modulator[3]
        };
        PhazeQuad.submitTextured(PhazePipelines.TEXTURED, positionMatrix, x, y, width, height,
                0.0F, 0.0F, 1.0F, 1.0F, texture.getTextureView(), texture.getSampler(), params);
    }
}
