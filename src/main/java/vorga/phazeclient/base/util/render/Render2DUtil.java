package vorga.phazeclient.base.util.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import lombok.NonNull;
import lombok.experimental.UtilityClass;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.implement.Blur;
import vorga.phazeclient.base.QuickImports;
import vorga.phazeclient.base.util.color.ColorUtil;
import net.minecraft.client.gui.GuiGraphics;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.CoreShaders;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL40C;

import java.util.ArrayList;
import java.util.List;

@UtilityClass
public class Render2DUtil implements QuickImports {
    private final List<Quad> QUAD = new ArrayList<>();

    public void onRender(GuiGraphics context) {
        PoseStack matrix = context.pose();
        Matrix4f matrix4f = matrix.last().pose();
        if (!QUAD.isEmpty()) {
            BatchedRectangle.flushIfBatching();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(CoreShaders.POSITION_COLOR);
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            QUAD.forEach(quad -> drawEngine.quad(matrix4f, buffer, quad.x, quad.y, quad.width, quad.height, quad.color));
            BufferUploader.drawWithShader(buffer.buildOrThrow());
            RenderSystem.disableBlend();
            QUAD.clear();
        }
    }

    public void defaultDrawStack(@NonNull GuiGraphics context, @NonNull ItemStack stack, float x, float y, boolean rect, boolean drawItemInSlot, float scale) {
        PoseStack matrix = context.pose();
        if (rect) Blur.INSTANCE.render(ShapeProperties.create(matrix, x, y, 16 * scale + 2, 16 * scale + 2)
                .round(2).color(ColorUtil.HALF_BLACK).build());
        matrix.pushPose();
        matrix.translate(x + 1, y + 1, 0);
        matrix.scale(scale, scale, 1);
        context.renderItem(stack, 0, 0);
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        if (drawItemInSlot && client != null) context.renderItemDecorations(client.font, stack, 0, 0);
        matrix.popPose();
    }

    public void drawTexture(@NonNull GuiGraphics context, Identifier id, float x, float y, float size, float round, int uvSize, int regionSize, int textureSize, int backgroundColor) {
        drawTexture(context, id, x, y, size, round, uvSize, regionSize, textureSize, backgroundColor, -1);
    }

    public void drawTexture(@NonNull GuiGraphics context, Identifier id, float x, float y, float size, float round, int uvSize, int regionSize, int textureSize, int backgroundColor, int color) {
        PoseStack matrix = context.pose();
        rectangle.render(ShapeProperties.create(matrix, x, y, size, size).round(round).color(backgroundColor).build());

        if (id != null) {
            // The blend function below must not be replaced by a deferred-batch flush inside the draw.
            BatchedRectangle.flushIfBatching();
            matrix.pushPose();
            matrix.translate(x, y, 0);
            matrix.scale(size, size, 1);

            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GL40C.GL_DST_ALPHA, GL40C.GL_ONE_MINUS_DST_ALPHA);
            drawTexture(matrix, id, 0, 0, 1, 1, uvSize, uvSize, regionSize, regionSize, textureSize, textureSize, color);
            RenderSystem.disableBlend();

            matrix.translate(-x, -y, 0);
            matrix.popPose();
        }
    }

    public void drawHead(@NonNull GuiGraphics context, Identifier id, float x, float y, float size, float round, int backgroundColor, int color) {
        drawHead(context, id, x, y, size, round, backgroundColor, color, true);
    }

    public void drawHead(@NonNull GuiGraphics context, Identifier id, float x, float y, float size,
                         float round, int backgroundColor, int color, boolean overlay) {
        PoseStack matrix = context.pose();
        rectangle.render(ShapeProperties.create(matrix, x, y, size, size).round(round).color(backgroundColor).build());

        if (id != null) {
            int drawX = Math.round(x);
            int drawY = Math.round(y);
            int drawSize = Math.max(1, Math.round(size));
            context.blit(RenderType::guiTextured, id, drawX, drawY,
                    8.0F, 8.0F, drawSize, drawSize, 8, 8, 64, 64, color);
            if (overlay) {
                context.blit(RenderType::guiTextured, id, drawX, drawY,
                        40.0F, 8.0F, drawSize, drawSize, 8, 8, 64, 64, color);
            }
        }
    }

    public void drawSprite(@NonNull PoseStack matrix, @NonNull TextureAtlasSprite sprite, float x, float y, float width, int height) {
        drawSprite(matrix, sprite, x, y, width, height, -1);
    }

    public void drawSprite(@NonNull PoseStack matrix, @NonNull TextureAtlasSprite sprite, float x, float y, float width, int height, int color) {
        if (width != 0 && height != 0) {
            drawTexturedQuad(matrix, sprite.atlasLocation(), x, x + width, y, y + height, sprite.getU0(), sprite.getU1(), sprite.getV0(), sprite.getV1(), color);
        }
    }

    public void drawTexture(@NonNull PoseStack matrix, @NonNull Identifier texture, int x, int y, float width, float height, float u, float v, int regionWidth, int regionHeight, int textureWidth, int textureHeight, int color) {
        drawTexture(matrix, texture, x, x + width, y, y + height, 0, regionWidth, regionHeight, u, v, textureWidth, textureHeight, color);
    }

    public void drawTexture(@NonNull PoseStack matrix, @NonNull Identifier texture, float x1, float x2, float y1, float y2, float z, int regionWidth, int regionHeight, float u, float v, int textureWidth, int textureHeight, int color) {
        drawTexturedQuad(matrix, texture, x1, x2, y1, y2, (u + 0.0F) / (float) textureWidth, (u + (float) regionWidth) / (float) textureWidth, (v + 0.0F) / (float) textureHeight, (v + (float) regionHeight) / (float) textureHeight, color);
    }

    public void drawTexturedQuad(@NonNull PoseStack matrix, @NonNull Identifier texture, float x1, float x2, float y1, float y2, float u1, float u2, float v1, float v2, int color) {
        BatchedRectangle.flushIfBatching();
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.setShader(CoreShaders.POSITION_TEX_COLOR);
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        Matrix4f matrix4f = matrix.last().pose();
        buffer.addVertex(matrix4f, x1, y1, 0).setUv(u1, v1).setColor(color);
        buffer.addVertex(matrix4f, x1, y2, 0).setUv(u1, v2).setColor(color);
        buffer.addVertex(matrix4f, x2, y2, 0).setUv(u2, v2).setColor(color);
        buffer.addVertex(matrix4f, x2, y1, 0).setUv(u2, v1).setColor(color);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    public void drawQuad(float x, float y, float width, float height, int color) {
        QUAD.add(new Quad(x, y, width, height, ColorUtil.multAlpha(color, RenderSystem.getShaderColor()[3])));
    }

    public record Quad(float x, float y, float width, float height, int color) {
    }
}
