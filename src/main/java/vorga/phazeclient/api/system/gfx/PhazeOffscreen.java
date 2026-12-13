package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/**
 * A texture the mod draws into and draws back later: HUD caches, card snapshots.
 *
 * <p>Drawing into it is recorded like any other mod draw: between {@link #beginCapture} and
 * {@link #endCapture} every submitted command is collected, and a committed capture becomes one
 * command that clears the texture and replays them into it. Frames that reuse the content only
 * submit a blit.</p>
 *
 * <p>A capture that vanilla GUI elements are added to cannot be one command, because vanilla draws
 * those itself later. It is then placed in the GUI state between two {@link PhazeCaptureMarker}s,
 * and everything between them is drawn into the texture.</p>
 */
public final class PhazeOffscreen {
    private static final Vector4f TRANSPARENT = new Vector4f(0.0F, 0.0F, 0.0F, 0.0F);
    private static @Nullable PhazeOffscreen capturing;

    private final String label;
    private final boolean depth;
    private @Nullable TextureTarget target;
    private @Nullable List<PhazeCommand> captured;
    private @Nullable List<PhazeCommand> outerRecording;
    private @Nullable PhazeOffscreen outerCapturing;
    private float @Nullable [] projection;
    private @Nullable Matrix4f modelView;
    private @Nullable Embedded embedded;
    private PhazeGraphics.@Nullable SuspendedScissors outerScissors;

    public PhazeOffscreen(String label) {
        this(label, true);
    }

    /** {@code depth} false: color only, for textures that shader passes write and nothing is depth tested against. */
    public PhazeOffscreen(String label, boolean depth) {
        this.label = label;
        this.depth = depth;
    }

    /** The offscreen the mod is currently drawing into, or null. */
    public static @Nullable PhazeOffscreen capturing() {
        return capturing;
    }

    /** Makes the texture {@code width} x {@code height} pixels. Returns true when it was (re)created, which drops its content. */
    public boolean resize(int width, int height) {
        TextureTarget current = target;
        if (current != null && current.width == width && current.height == height) return false;
        retire();
        target = new TextureTarget(label, width, height, GpuFormat.RGBA8_UNORM, depth ? GpuFormat.D32_FLOAT : null);
        return true;
    }

    public boolean exists() {
        return target != null;
    }

    public int width() {
        return target != null ? target.width : 0;
    }

    public int height() {
        return target != null ? target.height : 0;
    }

    public @Nullable GpuTextureView colorView() {
        return target != null ? target.getColorTextureView() : null;
    }

    public boolean isCapturing() {
        return captured != null;
    }

    /** Starts recording draws for this texture. They use the matrices of the target that replays them. */
    public void beginCapture() {
        beginCapture(null, null);
    }

    /**
     * Starts recording draws for this texture with its own matrices, for textures that are not window sized.
     *
     * @param projection the {@code Projection} matrix, see {@link #ortho}
     */
    public void beginCapture(@Nullable Matrix4f projection, @Nullable Matrix4f modelView) {
        beginCapture(projection, modelView, false);
    }

    /** A full-window layer shares the enclosing GUI's coordinate system and vanilla clip stack. */
    public void beginWindowCapture() {
        beginCapture(null, null, true);
    }

    private void beginCapture(@Nullable Matrix4f projection, @Nullable Matrix4f modelView, boolean windowLayer) {
        if (captured != null) throw new IllegalStateException("Capture of " + label + " already open");
        if (target == null) throw new IllegalStateException("Capture of " + label + " without a texture");
        this.projection = projection != null ? projection.get(new float[16]) : null;
        this.modelView = modelView != null ? new Matrix4f(modelView) : null;
        captured = new ArrayList<>();
        outerRecording = PhazeGfx.record(captured);
        outerCapturing = capturing;
        capturing = this;
        // Like the mod's clip, the vanilla one does not reach into a capture.
        outerScissors = windowLayer ? null : PhazeGraphics.suspendScissors();
    }

    /**
     * Called before vanilla adds an element while this capture is open: the capture and the ones around
     * it move into {@code state}, with the draws recorded so far placed before the new element.
     * Returns false when the capture was not opened under the GUI's own recording.
     */
    boolean embed(GuiRenderState state) {
        PhazeOffscreen outer = outerCapturing;
        if (outer != null ? !outer.embed(state) : !PhazeGui.flushPending(state, outerRecording)) return false;
        List<PhazeCommand> commands = captured;
        TextureTarget current = target;
        if (commands == null || current == null) return false;
        if (embedded == null) {
            embedded = new Embedded(current, projection, modelView);
            PhazeGui.addMarker(state, embedded, true);
        }
        PhazeGui.flush(state, commands);
        return true;
    }

    /** Ends the recording. A committed capture replaces the texture's content; an aborted one leaves it alone. */
    public void endCapture(boolean commit) {
        List<PhazeCommand> commands = captured;
        if (commands == null) return;
        captured = null;
        capturing = outerCapturing;
        outerCapturing = null;
        PhazeGfx.record(outerRecording);
        outerRecording = null;
        PhazeGraphics.resumeScissors(outerScissors);
        outerScissors = null;
        TextureTarget current = target;
        Embedded placed = embedded;
        embedded = null;
        if (placed != null) {
            placed.committed = commit && current != null;
            PhazeGui.endCapture(placed, commands);
        } else if (commit && current != null) {
            PhazeGfx.submit(new Render(current, commands, projection, modelView));
        }
        projection = null;
        modelView = null;
    }

    /** Draws the whole texture over a target of the same size, premultiplied. */
    public void blit(GpuSampler sampler) {
        GpuTextureView view = colorView();
        if (view != null) PhazeGfx.submit(new ScreenBlit(view, sampler));
    }

    /**
     * Draws the texture region {@code u0..u1, v0..v1} premultiplied onto the pixel rectangle
     * {@code left..right, top..bottom} of the target, y down.
     */
    public void blit(GpuSampler sampler, float left, float top, float right, float bottom, float u0, float v0, float u1, float v1) {
        GpuTextureView view = colorView();
        if (view != null) PhazeGfx.submit(new PixelBlit(view, sampler, left, top, right, bottom, u0, v0, u1, v1));
    }

    /** Releases the texture once the commands of this frame that still sample it have run. */
    public void close() {
        if (captured != null) endCapture(false);
        retire();
    }

    private void retire() {
        TextureTarget old = target;
        target = null;
        if (old != null) PhazeGfx.retire(old::destroyBuffers);
    }

    /**
     * The GUI projection for a {@code width} x {@code height} target: y down and, as everywhere in 26.3,
     * depth reversed.
     */
    public static Matrix4f ortho(float width, float height, float near, float far) {
        boolean zeroToOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
        return new Matrix4f().setOrtho(0.0F, width, height, 0.0F, far, near, zeroToOne);
    }

    /** Clears {@code target} and returns it with the capture's matrices, or the outer ones where it has none. */
    private static PhazeTarget cleared(TextureTarget target, float @Nullable [] projection, @Nullable Matrix4f modelView,
                                       GpuBufferSlice outerTransforms, @Nullable GpuBufferSlice outerProjection) {
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        if (target.getDepthTexture() != null) {
            encoder.clearColorAndDepthTextures(target.getColorTexture(), TRANSPARENT, target.getDepthTexture(), 0.0);
        } else {
            encoder.clearColorTexture(target.getColorTexture(), TRANSPARENT);
        }
        GpuBufferSlice projectionBlock = projection != null ? PhazeUniforms.write(projection) : outerProjection;
        GpuBufferSlice transforms = modelView != null
                ? RenderSystem.getDynamicUniforms().writeTransform(modelView) : outerTransforms;
        return new PhazeTarget(target.getColorTextureView(), target.getDepthTextureView(), transforms, projectionBlock);
    }

    private record Render(TextureTarget target, List<PhazeCommand> commands, float @Nullable [] projection,
                          @Nullable Matrix4f modelView) implements PhazeCommand {
        @Override
        public void execute(PhazeTarget outer) {
            if (target.getColorTexture() == null) return;
            PhazeGfx.run(commands, cleared(target, projection, modelView, outer.dynamicTransforms(), outer.projection()));
        }
    }

    /** A capture placed in the GUI state: what the GUI renderer needs to draw the elements between its markers. */
    public static final class Embedded {
        private final TextureTarget target;
        private final float @Nullable [] projection;
        private final @Nullable Matrix4f modelView;
        private boolean committed;

        private Embedded(TextureTarget target, float @Nullable [] projection, @Nullable Matrix4f modelView) {
            this.target = target;
            this.projection = projection;
            this.modelView = modelView;
        }

        /** False for an aborted capture, whose elements are not drawn anywhere. */
        public boolean committed() {
            return committed && target.getColorTexture() != null;
        }

        public RenderTarget renderTarget() {
            return target;
        }

        /** Clears the texture; call with no render pass open. */
        public PhazeTarget open(GpuBufferSlice outerTransforms, @Nullable GpuBufferSlice outerProjection) {
            return cleared(target, projection, modelView, outerTransforms, outerProjection);
        }
    }

    private static final class ScreenBlit implements PhazeDraw {
        private final GpuTextureView view;
        private final GpuSampler sampler;
        private CompiledRenderPipeline pipeline;

        ScreenBlit(GpuTextureView view, GpuSampler sampler) {
            this.view = view;
            this.sampler = sampler;
        }

        @Override
        public boolean prepare(PhazeTarget target) {
            pipeline = PhazePipelines.compiled(PhazePipelines.BLIT_PREMULTIPLIED);
            return pipeline != null && !view.isClosed();
        }

        @Override
        public void draw(RenderPass pass, PhazeTarget target) {
            pass.setPipeline(pipeline);
            pass.setUniform("InSampler", view, sampler);
            pass.draw(3, 1, 0, 0);
        }
    }

    private static final class PixelBlit implements PhazeDraw {
        private static final float[] WHITE = {1.0F, 1.0F, 1.0F, 1.0F, 1.0F, 1.0F, 1.0F, 1.0F};
        private static final Matrix4f IDENTITY = new Matrix4f();
        private final GpuTextureView view;
        private final GpuSampler sampler;
        private final float[] corners = new float[32];
        private CompiledRenderPipeline pipeline;
        private GpuBufferSlice quadBlock, paramsBlock, projectionBlock, transforms;

        PixelBlit(GpuTextureView view, GpuSampler sampler, float left, float top, float right, float bottom,
                  float u0, float v0, float u1, float v1) {
            this.view = view;
            this.sampler = sampler;
            corner(0, left, top, u0, v0);
            corner(1, left, bottom, u0, v1);
            corner(2, right, bottom, u1, v1);
            corner(3, right, top, u1, v0);
        }

        private void corner(int index, float x, float y, float u, float v) {
            corners[index * 4] = x;
            corners[index * 4 + 1] = y;
            corners[index * 4 + 3] = 1.0F;
            corners[16 + index * 4] = u;
            corners[16 + index * 4 + 1] = v;
        }

        @Override
        public boolean prepare(PhazeTarget target) {
            pipeline = PhazePipelines.compiled(PhazePipelines.TEXTURED_PREMULTIPLIED.forTarget(target));
            if (pipeline == null || view.isClosed()) return false;
            GpuBufferSlice[] blocks = PhazeUniforms.write(corners, WHITE);
            quadBlock = blocks[0];
            paramsBlock = blocks[1];
            // Pixel units, y down: the cached pixels land on whole target pixels.
            boolean zeroToOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
            projectionBlock = PhazeUniforms.write(new Matrix4f()
                    .setOrtho(0.0F, target.width(), target.height(), 0.0F, -1.0F, 1.0F, zeroToOne).get(new float[16]));
            transforms = RenderSystem.getDynamicUniforms().writeTransform(IDENTITY);
            return true;
        }

        @Override
        public void draw(RenderPass pass, PhazeTarget target) {
            pass.setPipeline(pipeline);
            pass.setUniform("Projection", projectionBlock);
            pass.setUniform("DynamicTransforms", transforms);
            pass.setUniform("PhazeQuad", quadBlock);
            pass.setUniform("PhazeParams", paramsBlock);
            pass.setUniform("Sampler0", view, sampler);
            pass.draw(4, 1, 0, 0);
            PhazeGfx.bindTarget(pass, target);
        }
    }
}
