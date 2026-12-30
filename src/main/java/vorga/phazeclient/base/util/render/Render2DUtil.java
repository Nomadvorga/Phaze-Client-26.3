package vorga.phazeclient.base.util.render;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.PoseStack;
import lombok.NonNull;
import java.util.List;
import java.util.ArrayList;
import lombok.experimental.UtilityClass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Matrix3x2fc;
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
            float uvMin = (float) uvSize / textureSize;
            float uvMax = (uvSize + (float) regionSize) / textureSize;
            drawRoundedTexturedQuad(matrix, id, x, y, size, size, y, y + size, round,
                    uvMin, uvMax, uvMin, uvMax, color);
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

    public void drawTexturedQuad(@NonNull PoseStack matrix, @NonNull Identifier texture, float x1, float x2, float y1, float y2, float u1, float u2, float v1, float v2, int color) {
        drawTexturedQuad(PhazePipelines.TEXTURED_OPAQUE, matrix, texture, x1, x2, y1, y2, u1, u2, v1, v2, color);
    }

    public void drawBlendedQuad(@NonNull PoseStack matrix, @NonNull Identifier textureId, float x, float y, float width, float height, float[] cornerUv, int color) {
        BatchedRectangle.flushIfBatching();
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(textureId);
        PhazeQuad.submitTextured(PhazePipelines.TEXTURED, matrix.last().pose(), x, y, width, height, cornerUv,
                texture.getTextureView(), texture.getSampler(), textureParams(color));
    }

    public void drawBlendedQuad(@NonNull Matrix4f matrix, @NonNull GpuTextureView texture, @NonNull GpuSampler sampler, float x, float y, float width, float height, float u0, float v0, float u1, float v1, int color) {
        BatchedRectangle.flushIfBatching();
        PhazeQuad.submitTextured(PhazePipelines.TEXTURED, matrix, x, y, width, height, u0, v0, u1, v1, texture, sampler, textureParams(color));
    }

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

    public void drawRoundedTexturedQuad(
            @NonNull Matrix3x2fc matrix,
            @NonNull Identifier texture,
            float x,
            float y,
            float width,
            float height,
            float clipTop,
            float clipBottom,
            float radius,
            float u1,
            float u2,
            float v1,
            float v2,
            int color
    ) {
        float visibleTop = Math.max(y, clipTop);
        float visibleBottom = Math.min(y + height, clipBottom);
        if (width <= 0.0F || height <= 0.0F || visibleBottom <= visibleTop) {
            return;
        }

        BatchedRectangle.flushIfBatching();
        float safeRadius = Math.min(Math.max(0.0F, radius), Math.min(width, height) * 0.5F);
        int cornerSteps = 10;
        List<Float> bands = new ArrayList<>();
        bands.add(visibleTop);
        bands.add(visibleBottom);
        if (safeRadius > 0.0F) {
            for (int i = 0; i <= cornerSteps; i++) {
                float offset = safeRadius * i / cornerSteps;
                float topBand = y + offset;
                float bottomBand = y + height - safeRadius + offset;
                if (topBand > visibleTop && topBand < visibleBottom) bands.add(topBand);
                if (bottomBand > visibleTop && bottomBand < visibleBottom) bands.add(bottomBand);
            }
        }
        bands.sort(Float::compare);

        try (var allocator = new com.mojang.blaze3d.vertex.ByteBufferBuilder(Math.max(256, bands.size() * 4 * 24))) {
        var buffer = new com.mojang.blaze3d.vertex.BufferBuilder(allocator,
                com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS,
                com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR);
        int tint = ColorUtil.multShaderColor(color);
        Matrix4f matrix4f = GuiMatrix.mat4(matrix);
        for (int i = 0; i + 1 < bands.size(); i++) {
            float bandTop = bands.get(i);
            float bandBottom = bands.get(i + 1);
            if (bandBottom - bandTop <= 0.0001F) continue;

            float topInset = roundedInset(bandTop - y, height, safeRadius);
            float bottomInset = roundedInset(bandBottom - y, height, safeRadius);
            float topV = v1 + (v2 - v1) * ((bandTop - y) / height);
            float bottomV = v1 + (v2 - v1) * ((bandBottom - y) / height);
            float topLeftU = u1 + (u2 - u1) * (topInset / width);
            float topRightU = u2 - (u2 - u1) * (topInset / width);
            float bottomLeftU = u1 + (u2 - u1) * (bottomInset / width);
            float bottomRightU = u2 - (u2 - u1) * (bottomInset / width);

            buffer.addVertex(matrix4f,x+topInset,bandTop,0).setUv(topLeftU,topV).setColor(tint);
            buffer.addVertex(matrix4f,x+bottomInset,bandBottom,0).setUv(bottomLeftU,bottomV).setColor(tint);
            buffer.addVertex(matrix4f,x+width-bottomInset,bandBottom,0).setUv(bottomRightU,bottomV).setColor(tint);
            buffer.addVertex(matrix4f,x+width-topInset,bandTop,0).setUv(topRightU,topV).setColor(tint);

        }
        var mesh = buffer.build();
        if (mesh != null) {
            AbstractTexture image = Minecraft.getInstance().getTextureManager().getTexture(texture);
            vorga.phazeclient.api.system.gfx.PhazeMeshData.submit(mesh, PhazePipelines.TEXTURED_MESH,
                    image.getTextureView(), image.getSampler());
        }
        }
    }
    private float roundedInset(float localY, float height, float radius) {
        if (radius <= 0.0F) return 0.0F;
        float centerDelta;
        if (localY < radius) {
            centerDelta = localY - radius;
        } else if (localY > height - radius) {
            centerDelta = localY - (height - radius);
        } else {
            return 0.0F;
        }
        return radius - (float) Math.sqrt(Math.max(0.0F, radius * radius - centerDelta * centerDelta));
    }
    public void drawRoundedTexturedQuad(com.mojang.blaze3d.vertex.PoseStack pose,Identifier id,float x,float y,float w,float h,float top,float bottom,float radius,float u1,float u2,float v1,float v2,int color) {
        Matrix4f m=pose.last().pose();
        org.joml.Matrix3x2f affine=new org.joml.Matrix3x2f(m.m00(),m.m01(),m.m10(),m.m11(),m.m30(),m.m31());
        drawRoundedTexturedQuad(affine,id,x,y,w,h,top,bottom,radius,u1,u2,v1,v2,color);
    }
    public void drawTexturedQuad(org.joml.Matrix3x2fc pose,Identifier id,float x1,float x2,float y1,float y2,float u1,float u2,float v1,float v2,int color) {
        drawTexturedQuad(GuiMatrix.mat4(pose),id,x1,x2,y1,y2,u1,u2,v1,v2,color);
    }
    public void drawTexturedQuad(Matrix4f matrix,Identifier id,float x1,float x2,float y1,float y2,float u1,float u2,float v1,float v2,int color) {
        BatchedRectangle.flushIfBatching();AbstractTexture texture=Minecraft.getInstance().getTextureManager().getTexture(id);
        PhazeQuad.submitTextured(PhazePipelines.TEXTURED,matrix,x1,y1,x2-x1,y2-y1,u1,v1,u2,v2,texture.getTextureView(),texture.getSampler(),textureParams(color));
    }
    public void drawQuad(float x,float y,float w,float h,int color) { queued.add(new float[]{x,y,w,h,Float.intBitsToFloat(vorga.phazeclient.api.system.draw.PhazeAlpha.tint(color))}); }
    private final java.util.List<float[]> queued=new java.util.ArrayList<>();
    public void onRender(PhazeGraphics context) {
        Matrix4f matrix=context.pose().last().pose();
        for(float[] q:queued) new vorga.phazeclient.api.system.draw.DrawEngineImpl().quad(matrix,q[0],q[1],q[2],q[3],Float.floatToIntBits(q[4]));
        queued.clear();
    }
}
