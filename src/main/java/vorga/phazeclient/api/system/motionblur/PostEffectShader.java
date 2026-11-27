package vorga.phazeclient.api.system.motionblur;

import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Matrix4f;
import vorga.phazeclient.mixins.GameRendererAccessor;
import vorga.phazeclient.mixins.PostEffectProcessorAccessor;
import vorga.phazeclient.mixins.ShaderLoaderAccessor;

import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;

import static org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA;
import static org.lwjgl.opengl.GL11.GL_SRC_ALPHA;

public class PostEffectShader {
    private final Identifier location;
    private final Consumer<PostEffectShader> initCallback;
    private PostChain processor;
    private boolean initialized = false;
    private boolean errored = false;

    public PostEffectShader(Identifier location, Consumer<PostEffectShader> initCallback) {
        this.location = location;
        this.initCallback = initCallback;
    }

    public PostEffectShader(Identifier location) {
        this(location, s -> {});
    }

    private void ensureInitialized() {
        if (initialized || errored) return;
        try {
            Minecraft client = Minecraft.getInstance();
            ShaderManager shaderLoader = client.getShaderManager();
            ShaderManager.CompilationCache cache = ((ShaderLoaderAccessor) shaderLoader).getCompilationCache();
            this.processor = cache.getOrLoadPostChain(location, LevelTargetBundle.MAIN_TARGETS);
            this.initialized = true;
            this.initCallback.accept(this);
        } catch (Exception e) {
            this.errored = true;
        }
    }

    public void render(float tickDelta) {
        ensureInitialized();
        if (processor == null) return;

        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.resetTextureMatrix();

        Minecraft client = Minecraft.getInstance();
        processor.process(client.getMainRenderTarget(), ((GameRendererAccessor) client.gameRenderer).getResourcePool());
        client.getMainRenderTarget().bindWrite(true);

        RenderSystem.disableBlend();
        RenderSystem.blendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        RenderSystem.enableDepthTest();
    }

    public void setUniformValue(String name, float value) {
        forEachUniform(name, u -> u.set(value));
    }

    public void setUniformValue(String name, float v0, float v1) {
        forEachUniform(name, u -> u.set(v0, v1));
    }

    public void setUniformValue(String name, float v0, float v1, float v2) {
        forEachUniform(name, u -> u.set(v0, v1, v2));
    }

    public void setUniformValue(String name, float v0, float v1, float v2, float v3) {
        forEachUniform(name, u -> u.setMat2x2(v0, v1, v2, v3));
    }

    public void setUniformValue(String name, int value) {
        forEachUniform(name, u -> u.set(value));
    }

    public void setUniformValue(String name, int v0, int v1) {
        forEachUniform(name, u -> u.set(v0, v1));
    }

    public void setUniformValue(String name, Matrix4f value) {
        forEachUniform(name, u -> u.set(value));
    }

    public void reload() {
        this.processor = null;
        this.initialized = false;
        this.errored = false;
    }

    public boolean isInitialized() {
        return initialized;
    }

    private void forEachUniform(String name, Consumer<Uniform> action) {
        ensureInitialized();
        if (processor == null) return;

        List<PostPass> passes = ((PostEffectProcessorAccessor) processor).getPasses();
        for (PostPass pass : passes) {
            Uniform uniform = pass.getShader().getUniform(name);
            if (uniform != null) {
                action.accept(uniform);
            }
        }
    }
}
