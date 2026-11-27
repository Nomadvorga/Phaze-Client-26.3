package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.CompiledShaderProgram;
import net.minecraft.client.renderer.CoreShaders;
import org.joml.Matrix4f;

/** Shared premultiplied-alpha cache composition. Restores the caller, not an assumed main target. */
final class HudBlit {
    private HudBlit() {}

    static boolean draw(RenderTarget source) {
        Minecraft mc = Minecraft.getInstance();
        if (source == null || mc == null || mc.getWindow() == null) return false;
        int width = mc.getWindow().getWidth(), height = mc.getWindow().getHeight();
        if (width <= 0 || height <= 0) return false;
        try (Render2DState state = Render2DState.capture()) {
            // Keep the framebuffer that the caller bound (including Exordium targets).
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.viewport(0, 0, width, height);
            CompiledShaderProgram shader = RenderSystem.setShader(CoreShaders.BLIT_SCREEN);
            if (shader == null) return false;
            shader.bindSampler("InSampler", source.getColorTextureId());
            BufferBuilder builder = Render2DBuffers.begin(DefaultVertexFormat.BLIT_SCREEN);
            try {
                builder.addVertex(0, 0, 0);
                builder.addVertex(1, 0, 0);
                builder.addVertex(1, 1, 0);
                builder.addVertex(0, 1, 0);
                try (MeshData built = builder.buildOrThrow()) {
                    BufferUploader.drawWithShader(built);
                }
            } catch (RuntimeException | Error failure) {
                Render2DBuffers.discardImmediate();
                throw failure;
            }
            return true;
        }
    }

    /** A single cropped quad: mouse motion changes only vertices, never the cached pixels or blur source. */
    static boolean drawTransformed(RenderTarget source, HudCachedTransform captured, float x, float y, float scale) {
        Minecraft mc = Minecraft.getInstance();
        if (source == null || captured == null || mc == null || mc.getWindow() == null
                || !Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(scale) || scale <= 0) return false;
        int width = mc.getWindow().getWidth(), height = mc.getWindow().getHeight();
        if (width <= 0 || height <= 0) return false;
        try (Render2DState state = Render2DState.capture()) {
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.viewport(0, 0, width, height);
            RenderSystem.setProjectionMatrix(new Matrix4f().ortho2D(0, width, height, 0), ProjectionType.ORTHOGRAPHIC);
            RenderSystem.getModelViewStack().identity();
            if (RenderSystem.setShader(CoreShaders.POSITION_TEX_COLOR) == null) return false;
            RenderSystem.setShaderTexture(0, source.getColorTextureId());
            float left = captured.mapX(captured.left(), x, scale), right = captured.mapX(captured.right(), x, scale);
            float top = captured.mapY(captured.top(), y, scale), bottom = captured.mapY(captured.bottom(), y, scale);
            float u0 = captured.left() / (float) source.width, u1 = captured.right() / (float) source.width;
            float v0 = 1 - captured.top() / (float) source.height, v1 = 1 - captured.bottom() / (float) source.height;
            BufferBuilder builder = Render2DBuffers.begin(DefaultVertexFormat.POSITION_TEX_COLOR);
            try {
                builder.addVertex(left, top, 0).setUv(u0, v0).setColor(-1);
                builder.addVertex(left, bottom, 0).setUv(u0, v1).setColor(-1);
                builder.addVertex(right, bottom, 0).setUv(u1, v1).setColor(-1);
                builder.addVertex(right, top, 0).setUv(u1, v0).setColor(-1);
                try (MeshData built = builder.buildOrThrow()) { BufferUploader.drawWithShader(built); }
            } catch (RuntimeException | Error failure) {
                Render2DBuffers.discardImmediate();
                throw failure;
            }
            return true;
        }
    }
}
