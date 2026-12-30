package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.oit.OitRenderPassProvider;
import net.minecraft.client.renderer.oit.OitStage;
import org.joml.Vector4f;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/** Owns native prepared buffers and OIT colors independently of the active world frame. */
final class CosmeticWorldPass implements AutoCloseable {
    private final RenderBuffers buffers = new RenderBuffers(0);
    private final FeatureRenderDispatcher features;
    // Bounds, culled bounds, accumulation, then the native transmittance coefficients.
    private RenderTarget[] oitTargets;
    private boolean drawing, closed;

    CosmeticWorldPass(Minecraft client) {
        try {
            features = new FeatureRenderDispatcher(buffers, client.getModelManager(), client.getAtlasManager(),
                    client.font, client.gameRenderer.gameRenderState());
        } catch (RuntimeException | Error failure) {
            closeBuffers();
            throw failure;
        }
    }

    void draw(SubmitNodeStorage storage, RenderTarget target) { draw(storage, target, false); }

    static boolean hasWork(SubmitNodeStorage storage) {
        if (!storage.seeThrough().isEmpty()) return true;
        for (var collection : storage.getSubmitsPerOrder().values()) {
            for (var phase : collection.allPhases()) {
                if (!phase.isEmpty()) return true;
            }
        }
        return false;
    }

    void draw(SubmitNodeStorage storage, RenderTarget target, boolean includeOutline) {
        if (closed || drawing) throw new IllegalStateException("Cosmetic pass is closed or already drawing");
        // An empty pass must not split the native GPU submission (or wait on Vulkan).
        if (!hasWork(storage)) return;
        boolean improved = Minecraft.getInstance().gameRenderer.useImprovedTransparency();
        // Check before prepareFrame drains the submits. Empty and opaque-only frames need no OIT colors.
        boolean oitWork = false;
        if (improved) {
            for (var collection : storage.getSubmitsPerOrder().values()) {
                if (!collection.oitTranslucent.isEmpty()) { oitWork = true; break; }
            }
        }
        drawing = true;
        try (var prepared = features.prepareFrame(storage)) {
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            try (var pass = targetPass(target)) {
                RenderSystem.bindDefaultUniforms(pass);
                if (improved) prepared.executeSolid(pass);
                else FeatureRenderDispatcher.renderAllFeatures(pass, prepared);
            }
            if (oitWork) drawOit(prepared, target);
            if (improved || includeOutline) {
                try (var pass = targetPass(target)) {
                    RenderSystem.bindDefaultUniforms(pass);
                    if (includeOutline) prepared.executeOutline(pass);
                    if (improved) {
                        prepared.executeSeeThrough(pass);
                        prepared.executeAlwaysOnTop(pass);
                    }
                }
            }
            encoder.submit();
        } finally {
            try { buffers.endFrame(); }
            finally { drawing = false; }
        }
    }

    private static RenderPass targetPass(RenderTarget target) {
        return RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Phaze late world cosmetics",
                target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty());
    }

    private void drawOit(FeatureRenderDispatcher.PreparedFrame prepared, RenderTarget target) {
        var depth = Objects.requireNonNull(target.getDepthTextureView(), "OIT cosmetics require caller depth");
        ensureTargets(target.width, target.height);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.clearColorTexture(oitTargets[0].getColorTexture(), new Vector4f(-Float.MAX_VALUE, 0, 0, 0));
        for (int i = 2; i < oitTargets.length; i++) encoder.clearColorTexture(oitTargets[i].getColorTexture(), new Vector4f(0, 0, 0, 0));
        var coefficients = new GpuTextureView[LevelRenderer.OIT_TRANSMITTANCE_TARGET_COUNT];
        for (int i = 0; i < coefficients.length; i++) coefficients[i] = oitTargets[i + 3].getColorTextureView();
        var parameters = new OitRenderPassProvider.Parameters(oitTargets[0].getColorTextureView(), coefficients,
                oitTargets[2].getColorTextureView(), depth);
        for (var stage : OitStage.values()) {
            try (var pass = OitRenderPassProvider.createRenderPass(stage, () -> "Phaze cosmetic OIT", parameters)) {
                prepared.executeOit(stage, pass);
            }
            if (stage == OitStage.DEPTH_BOUNDS) {
                var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
                try (var pass = encoder.createRenderPass(() -> "Phaze cosmetic bounds cull", oitTargets[1].getColorTextureView(),
                        Optional.empty(), depth, OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(pass);
                    pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.BLIT_DEPTH_BOUNDS));
                    pass.setUniform("InSampler", oitTargets[0].getColorTextureView(), nearest);
                    pass.draw(3, 1, 0, 0);
                    pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.OIT_DEPTH_BOUNDS_CULL));
                    pass.setUniform("DepthBoundsSampler", oitTargets[0].getColorTextureView(), nearest);
                    pass.draw(3, 1, 0, 0);
                }
                parameters.setDepthBoundsTargetView(oitTargets[1].getColorTextureView());
            }
        }
        try (var pass = targetPass(target)) {
            var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("Sampler0", oitTargets[2].getColorTextureView(), nearest);
            for (int i = 0; i < coefficients.length; i++) pass.setUniform("Coeff" + i, coefficients[i], nearest);
            pass.setUniform("DepthBoundsSampler", oitTargets[0].getColorTextureView(), nearest);
            pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.OIT_COMPOSITE));
            pass.draw(3, 1, 0, 0);
        }
    }

    private void ensureTargets(int width, int height) {
        if (oitTargets != null && oitTargets[0].width == width && oitTargets[0].height == height) return;
        RenderTarget[] next = new RenderTarget[3 + LevelRenderer.OIT_TRANSMITTANCE_TARGET_COUNT];
        try {
            for (int i = 0; i < next.length; i++) {
                // Publish the Java owner before allocation so partial native creation can be closed too.
                next[i] = new ColorTarget("Phaze cosmetic OIT " + i,
                        i < 2 ? GpuFormat.RGBA32_FLOAT : GpuFormat.RGBA16_FLOAT);
                next[i].resize(width, height);
            }
        } catch (RuntimeException | Error failure) {
            destroy(next, failure);
            throw failure;
        }
        RenderTarget[] old = oitTargets;
        oitTargets = next;
        destroy(old, null);
    }

    private static void destroy(RenderTarget[] targets, Throwable failure) {
        if (targets != null) {
            for (var target : targets) {
                if (target == null) continue;
                try { target.destroyBuffers(); }
                catch (RuntimeException | Error cleanup) {
                    if (failure == null) failure = cleanup;
                    else failure.addSuppressed(cleanup);
                }
            }
        }
        if (failure instanceof RuntimeException error) throw error;
        if (failure instanceof Error error) throw error;
    }

    private static final class ColorTarget extends RenderTarget {
        ColorTarget(String label, GpuFormat color) { super(label, color, null); }
    }

    private void closeBuffers() {
        try { buffers.close(); }
        finally { buffers.fixedBufferPack().close(); }
    }

    @Override public void close() {
        if (closed) return;
        if (drawing) throw new IllegalStateException("Cannot close an active cosmetic pass");
        closed = true;
        var owned = oitTargets;
        oitTargets = null;
        try { features.close(); }
        finally {
            try { destroy(owned, null); }
            finally { closeBuffers(); }
        }
    }
}
