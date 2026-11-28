package vorga.phazeclient.base.util.render;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.PoseStack;
import lombok.NonNull;
import lombok.experimental.UtilityClass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.gfx.PhazeQuad;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.implement.Blur;
import vorga.phazeclient.base.QuickImports;
import vorga.phazeclient.base.util.color.ColorUtil;

@UtilityClass
public class Render2DUtil implements QuickImports {
    public void defaultDrawStack(@NonNull PhazeGraphics context, @NonNull ItemStack stack, float x, float y, boolean rect, boolean drawItemInSlot, float scale) {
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

    public void drawTexture(@NonNull PhazeGraphics context, Identifier id, float x, float y, float size, float round, int uvSize, int regionSize, int textureSize, int backgroundColor) {
        drawTexture(context, id, x, y, size, round, uvSize, regionSize, textureSize, backgroundColor, -1);
    }

    public void drawTexture(@NonNull PhazeGraphics context, Identifier id, float x, float y, float size, float round, int uvSize, int regionSize, int textureSize, int backgroundColor, int color) {
        PoseStack matrix = context.pose();
        rectangle.render(ShapeProperties.create(matrix, x, y, size, size).round(round).color(backgroundColor).build());

        if (id != null) {
            // The rectangle has to be in the target before the texture is blended against it.
            BatchedRectangle.flushIfBatching();
            matrix.pushPose();
            matrix.translate(x, y, 0);
            matrix.scale(size, size, 1);

            // The rectangle above left its coverage in the target's alpha; blending by it clips the texture to that shape.
            drawTexturedQuad(PhazePipelines.TEXTURED_MASKED, matrix, id, 0, 1, 0, 1,
                    (float) uvSize / textureSize, (float) (uvSize + regionSize) / textureSize,
                    (float) uvSize / textureSize, (float) (uvSize + regionSize) / textureSize, color);

            matrix.translate(-x, -y, 0);
            matrix.popPose();
        }
    }

    public void drawHead(@NonNull PhazeGraphics context, Identifier id, float x, float y, float size, float round, int backgroundColor, int color) {
        drawHead(context, id, x, y, size, round, backgroundColor, color, true);
    }

    public void drawHead(@NonNull PhazeGraphics context, Identifier id, float x, float y, float size,
                         float round, int backgroundColor, int color, boolean overlay) {
        PoseStack matrix = context.pose();
        rectangle.render(ShapeProperties.create(matrix, x, y, size, size).round(round).color(backgroundColor).build());

        if (id != null) {
            int drawX = Math.round(x);
            int drawY = Math.round(y);
            int drawSize = Math.max(1, Math.round(size));
            context.blit(PhazeGraphics.Layer.TEXTURED, id, drawX, drawY,
                    8.0F, 8.0F, drawSize, drawSize, 8, 8, 64, 64, color);
            if (overlay) {
                context.blit(PhazeGraphics.Layer.TEXTURED, id, drawX, drawY,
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

    /** One textured quad drawn without blending, the state the mod's rectangle and batch draws left behind for it. */
    public void drawTexturedQuad(@NonNull PoseStack matrix, @NonNull Identifier texture, float x1, float x2, float y1, float y2, float u1, float u2, float v1, float v2, int color) {
        drawTexturedQuad(PhazePipelines.TEXTURED_OPAQUE, matrix, texture, x1, x2, y1, y2, u1, u2, v1, v2, color);
    }

    /**
     * One alpha-blended textured quad with a texture coordinate per corner: {@code cornerUv} holds u, v for the
     * top left, bottom left, bottom right and top right corner. The color is multiplied by the mod's shader color.
     */
    public void drawBlendedQuad(@NonNull PoseStack matrix, @NonNull Identifier textureId, float x, float y, float width, float height, float[] cornerUv, int color) {
        BatchedRectangle.flushIfBatching();
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(textureId);
        PhazeQuad.submitTextured(PhazePipelines.TEXTURED, matrix.last().pose(), x, y, width, height, cornerUv,
                texture.getTextureView(), texture.getSampler(), textureParams(color));
    }

    /** {@link #drawBlendedQuad} for a texture that is not registered, or that needs its own sampler. */
    public void drawBlendedQuad(@NonNull Matrix4f matrix, @NonNull GpuTextureView texture, @NonNull GpuSampler sampler, float x, float y, float width, float height, float u0, float v0, float u1, float v1, int color) {
        BatchedRectangle.flushIfBatching();
        PhazeQuad.submitTextured(PhazePipelines.TEXTURED, matrix, x, y, width, height, u0, v0, u1, v1, texture, sampler, textureParams(color));
    }

    /** The {@code PhazeParams} block of {@code phaze:core/textured}: the quad color and the mod's shader color. */
    private float[] textureParams(int color) {
        float[] modulator = PhazeGfx.getShaderColor();
        return new float[]{
                ColorUtil.redf(color), ColorUtil.greenf(color), ColorUtil.bluef(color), ColorUtil.alphaf(color),
                modulator[0], modulator[1], modulator[2], modulator[3]
        };
    }

    private void drawTexturedQuad(PhazePipelines.Pair pipelines, PoseStack matrix, Identifier textureId, float x1, float x2, float y1, float y2, float u1, float u2, float v1, float v2, int color) {
        BatchedRectangle.flushIfBatching();
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(textureId);
        PhazeQuad.submitTextured(pipelines, matrix.last().pose(), x1, y1, x2 - x1, y2 - y1, u1, v1, u2, v2,
                texture.getTextureView(), texture.getSampler(), textureParams(color));
    }
}
