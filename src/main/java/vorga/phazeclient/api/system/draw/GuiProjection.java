package vorga.phazeclient.api.system.draw;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;

import com.mojang.blaze3d.platform.Window;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Matrix4fc;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class GuiProjection {

    private static final Deque<ProjectionState> scopes = new ArrayDeque<>();
    private static float targetWidth, targetHeight;
    private static TargetSize activeTargetSize;

    public static float width(float fallback) { return targetWidth > 0 ? targetWidth : fallback; }
    public static float height(float fallback) { return targetHeight > 0 ? targetHeight : fallback; }
    public static boolean hasTargetSize() { return targetWidth > 0 && targetHeight > 0; }

    public static TargetSize targetSize(float width, float height) { return new TargetSize(width, height); }

    public static final class TargetSize implements AutoCloseable {
        private final float previousWidth = targetWidth, previousHeight = targetHeight;
        private final TargetSize previous = activeTargetSize;
        private boolean closed;
        private TargetSize(float width, float height) {
            if (!Float.isFinite(width) || !Float.isFinite(height) || width <= 0 || height <= 0)
                throw new IllegalArgumentException("Invalid GUI render-target dimensions");
            vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
            targetWidth = width;
            targetHeight = height;
            activeTargetSize = this;
        }
        @Override public void close() {
            if (closed) return;
            if (activeTargetSize != this) throw new IllegalStateException("GUI target sizes must close in reverse order");
            vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
            closed = true;
            targetWidth = previousWidth;
            targetHeight = previousHeight;
            activeTargetSize = previous;
        }
    }

    private GuiProjection() {
    }

    public static void begin() {
        RenderSystem.assertOnRenderThread();
        Minecraft client = Minecraft.getInstance();
        Window window = client == null ? null : client.getWindow();
        if (window == null) {
            throw new IllegalStateException("GUI projection requires a client window");
        }
        vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
        ProjectionState previous = new ProjectionState(RenderSystem.getProjectionMatrixBuffer(), RenderSystem.getProjectionType());
        double scale = Math.max(1, window.getGuiScale());
        Matrix4f matrix = vorga.phazeclient.api.system.gfx.PhazeOffscreen.ortho(width((float)(window.getWidth()/scale)), height((float)(window.getHeight()/scale)), 1000, 11000);
        GpuBufferSlice slice = vorga.phazeclient.api.system.gfx.PhazeUniforms.write(matrix.get(new float[16]));
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            RenderSystem.setProjectionMatrix(slice, ProjectionType.ORTHOGRAPHIC);
            modelView.identity().translate(0.0F, 0.0F, -11000.0F);
            scopes.push(previous);
        } catch (RuntimeException | Error failure) {
            try { modelView.popMatrix(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            try { previous.restore(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    public static Matrix4f guiModelView(Matrix4f dest) {
        return dest.translation(0.0F, 0.0F, -11000.0F);
    }

    public static Matrix4f guiModelView(Matrix4fc pose, Matrix4f dest) {
        return dest.translation(0.0F, 0.0F, -11000.0F).mul(pose);
    }

    public static void end() {
        RenderSystem.assertOnRenderThread();
        if (scopes.isEmpty()) return;
        vorga.phazeclient.api.system.shape.batched.GuiBatch.flush();
        ProjectionState previous = scopes.pop();
        try { RenderSystem.getModelViewStack().popMatrix(); }
        finally { previous.restore(); }
    }

    public static void close() {
        RenderSystem.assertOnRenderThread();
        Throwable failure = null;
        while (!scopes.isEmpty()) {
            try { end(); }
            catch (RuntimeException | Error problem) {
                if (failure == null) failure = problem; else failure.addSuppressed(problem);
            }
        }
        while (activeTargetSize != null) activeTargetSize.close();
        targetWidth = targetHeight = 0;
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException exception) throw exception;
    }

    private record ProjectionState(GpuBufferSlice buffer, ProjectionType type) {
        void restore() { if (buffer != null) RenderSystem.setProjectionMatrix(buffer, type); }
    }
}
