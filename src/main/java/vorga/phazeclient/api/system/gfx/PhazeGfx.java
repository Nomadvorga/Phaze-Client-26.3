package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import com.mojang.renderpearl.api.commands.RenderPass;
import org.jetbrains.annotations.Nullable;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Entry point of the mod's draws. A draw is a {@link PhazeCommand}: it runs at once when nothing
 * is recording, and is appended to the open recording otherwise, to be replayed in order later.
 */
public final class PhazeGfx {
    private static @Nullable List<PhazeCommand> recording;
    private static @Nullable GpuTexture whiteTexture;
    private static @Nullable GpuTextureView whiteView;
    private static final List<PhazeDraw> ready = new ArrayList<>();
    private static final List<Runnable> retired = new ArrayList<>();
    private static final float[] shaderColor = {1.0F, 1.0F, 1.0F, 1.0F};

    private PhazeGfx() {
    }

    public static void submit(PhazeCommand command) {
        // Whatever the GUI batch still holds was submitted first, so it has to be drawn first.
        if (GuiBatch.hasPending() && !BatchedRectangle.isFlushing()) BatchedRectangle.flush();
        if (command instanceof PhazeDraw draw) command = PhazeClippedDraw.of(draw);
        List<PhazeCommand> list = recording;
        if (list != null) {
            list.add(command);
        } else {
            command.execute(mainTarget());
        }
    }

    /** Executes the commands in order on {@code target}; consecutive {@link PhazeDraw}s share one render pass. */
    public static void run(List<? extends PhazeCommand> commands, PhazeTarget target) {
        List<PhazeCommand> previous = record(null);
        try {
            for (int i = 0, size = commands.size(); i < size; i++) {
                PhazeCommand command = commands.get(i);
                if (command instanceof PhazeDraw draw) {
                    if (draw.prepare(target)) ready.add(draw);
                } else {
                    drawReady(target);
                    command.execute(target);
                }
            }
            drawReady(target);
        } finally {
            ready.clear();
            record(previous);
        }
    }

    private static void drawReady(PhazeTarget target) {
        if (ready.isEmpty()) return;
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Phaze draws",
                target.color(), Optional.empty(), target.depth(), OptionalDouble.empty())) {
            bindTarget(pass, target);
            for (int i = 0, size = ready.size(); i < size; i++) ready.get(i).draw(pass, target);
        } finally {
            ready.clear();
        }
    }

    /** Binds the target's {@code Projection} and {@code DynamicTransforms}; a draw that replaced them calls this when it is done. */
    public static void bindTarget(RenderPass pass, PhazeTarget target) {
        RenderSystem.bindDefaultUniforms(pass);
        if (target.projection() != null) pass.setUniform("Projection", target.projection());
        pass.setUniform("DynamicTransforms", target.dynamicTransforms());
    }

    /**
     * The mod's global color multiplier, the role {@code RenderSystem.setShaderColor} had. Mod draws
     * read it when they are submitted.
     */
    public static void setShaderColor(float red, float green, float blue, float alpha) {
        shaderColor[0] = red;
        shaderColor[1] = green;
        shaderColor[2] = blue;
        shaderColor[3] = alpha;
    }

    public static float[] getShaderColor() {
        return shaderColor;
    }

    /** Start of a frame: per-frame buffers restart, so commands of the previous frame must not run any more. */
    public static void beginFrame() {
        PhazeUniforms.endFrame();
        for (int i = 0, size = retired.size(); i < size; i++) retired.get(i).run();
        retired.clear();
        PhazeMeshData.beginFrame();
    }

    /** Runs {@code release} at the next frame start, after the commands that may still use the resource. */
    public static void retire(Runnable release) {
        retired.add(release);
    }

    /** Routes later submissions into {@code list} (null: run them at once) and returns the previous recording. */
    public static @Nullable List<PhazeCommand> record(@Nullable List<PhazeCommand> list) {
        List<PhazeCommand> previous = recording;
        recording = list;
        return previous;
    }

    static boolean recordingInto(List<PhazeCommand> commands) {
        return recording == commands;
    }

    public static boolean isRecording() {
        return recording != null;
    }

    /** The main render target with the model-view matrix current in {@code RenderSystem}. */
    public static PhazeTarget mainTarget() {
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        return new PhazeTarget(main.getColorTextureView(), main.getDepthTextureView(),
                RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy()), null);
    }

    /** Opaque white 1x1 texture for sampler slots a draw does not use. Call with no render pass open. */
    public static GpuTextureView whiteTexture() {
        GpuTextureView view = whiteView;
        if (view == null) {
            GpuDevice device = RenderSystem.getDevice();
            GpuTexture texture = device.createTexture("Phaze white", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                    GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                ByteBuffer pixel = stack.malloc(4);
                pixel.putInt(0, -1);
                device.createCommandEncoder().writeToTexture(texture, pixel, 0, 0, 0, 0, 1, 1);
            }
            whiteTexture = texture;
            whiteView = view = device.createTextureView(texture);
        }
        return view;
    }

    /** Releases everything the mod's drawing engine holds on the GPU, including what was waiting for the next frame. */
    public static void close() {
        for (int i = 0, size = retired.size(); i < size; i++) retired.get(i).run();
        retired.clear();
        if (whiteView != null) {
            whiteView.close();
            whiteView = null;
        }
        if (whiteTexture != null) {
            whiteTexture.close();
            whiteTexture = null;
        }
        PhazeUniforms.close();
        PhazeMesh.close();
        PhazeMeshData.close();
        PhazeBootstrapShaders.closeCache();
    }
}
