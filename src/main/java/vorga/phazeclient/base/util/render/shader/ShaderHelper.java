package vorga.phazeclient.base.util.render.shader;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;

public class ShaderHelper {
    private static Shader chromaShader;
    private static Shader solidShader;
    private static Shader balatroShader;
    private static Shader smokeShader;
    private static Shader stripesShader;
    private static Shader glowShader;
    private static Shader glassShader;
    private static Shader snowShader;
    private static Shader blendShader;

    private static TextureTarget copyFbo;
    private static TextureTarget fbo1;
    private static TextureTarget fbo2;
    private static TextureTarget effectFbo;
    private static TextureTarget solidFbo;
    private static TextureTarget shader1Fbo;
    private static TextureTarget shader2Fbo;

    private static boolean initialized = false;

    public static void initShadersIfNeeded() {
        if (initialized) return;
        try {
            chromaShader = new Shader("hand", "chroma");
            solidShader = new Shader("hand", "solid");
            balatroShader = new Shader("hand", "balatro");
            smokeShader = new Shader("hand", "smoke");
            stripesShader = new Shader("hand", "stripes");
            glowShader = new Shader("hand", "glow");
            glassShader = new Shader("hand", "glass");
            snowShader = new Shader("hand", "snow");
            blendShader = new Shader("hand", "blend");
            initialized = true;
        } catch (Exception e) {
            System.err.println("Failed to initialize hand shaders!");
            e.printStackTrace();
        }
    }

    public static void checkFramebuffers() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) return;

        int width = mc.getWindow().getWidth();
        int height = mc.getWindow().getHeight();

        if (copyFbo == null || copyFbo.width != width || copyFbo.height != height) {
            if (copyFbo != null) {
                copyFbo.destroyBuffers();
                fbo1.destroyBuffers();
                fbo2.destroyBuffers();
                effectFbo.destroyBuffers();
                solidFbo.destroyBuffers();
                if (shader1Fbo != null) shader1Fbo.destroyBuffers();
                if (shader2Fbo != null) shader2Fbo.destroyBuffers();
            }
            copyFbo = new TextureTarget(width, height, true);
            fbo1 = new TextureTarget(width, height, true);
            fbo2 = new TextureTarget(width, height, true);
            effectFbo = new TextureTarget(width, height, true);
            solidFbo = new TextureTarget(width, height, true);
            shader1Fbo = new TextureTarget(width, height, true);
            shader2Fbo = new TextureTarget(width, height, true);
        }
    }

    public static void drawFullScreenQuad() {
        RenderSystem.assertOnRenderThread();
        BufferBuilder bufferBuilder = RenderSystem.renderThreadTesselator().begin(
            VertexFormat.Mode.QUADS,
            DefaultVertexFormat.POSITION
        );
        bufferBuilder.addVertex(-1.0f, -1.0f, 0.0f);
        bufferBuilder.addVertex(1.0f, -1.0f, 0.0f);
        bufferBuilder.addVertex(1.0f, 1.0f, 0.0f);
        bufferBuilder.addVertex(-1.0f, 1.0f, 0.0f);
        BufferUploader.drawWithShader(bufferBuilder.buildOrThrow());
    }

    public static boolean isInitialized() {
        return initialized;
    }

    public static Shader getChromaShader() {
        return chromaShader;
    }

    public static Shader getSolidShader() {
        return solidShader;
    }

    public static Shader getBalatroShader() {
        return balatroShader;
    }

    public static Shader getSmokeShader() {
        return smokeShader;
    }

    public static TextureTarget getCopyFbo() {
        return copyFbo;
    }

    public static TextureTarget getFbo1() {
        return fbo1;
    }

    public static TextureTarget getFbo2() {
        return fbo2;
    }

    public static TextureTarget getEffectFbo() {
        return effectFbo;
    }

    public static TextureTarget getSolidFbo() {
        return solidFbo;
    }

    public static Shader getStripesShader() {
        return stripesShader;
    }

    public static Shader getGlowShader() {
        return glowShader;
    }

    public static Shader getGlassShader() {
        return glassShader;
    }

    public static Shader getSnowShader() {
        return snowShader;
    }

    public static Shader getBlendShader() {
        return blendShader;
    }

    public static TextureTarget getShader1Fbo() {
        return shader1Fbo;
    }

    public static TextureTarget getShader2Fbo() {
        return shader2Fbo;
    }
}
