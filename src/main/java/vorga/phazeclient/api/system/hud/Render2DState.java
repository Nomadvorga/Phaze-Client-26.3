package vorga.phazeclient.api.system.hud;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import org.joml.Matrix4f;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;
import vorga.phazeclient.api.system.shape.batched.GuiDrawStats;

public final class Render2DState implements AutoCloseable {
    private static int depth;
    private static final Render2DState JOINED = new Render2DState(false);
    private boolean open;
    private boolean scissor;
    private int scissorX, scissorY, scissorWidth, scissorHeight;
    private float[] color;
    private GpuBufferSlice projection;
    private ProjectionType projectionType;
    private Matrix4f modelView;

    private Render2DState(boolean snapshot) {
        if (!snapshot) return;
        RenderSystem.assertOnRenderThread();
        GuiDrawStats.stateSnapshots++;
        scissor = GuiClipState.isEnabled();
        scissorX = GuiClipState.boxX();
        scissorY = GuiClipState.boxY();
        scissorWidth = GuiClipState.boxWidth();
        scissorHeight = GuiClipState.boxHeight();
        color = PhazeGfx.getShaderColor().clone();
        projection = RenderSystem.getProjectionMatrixBuffer();
        projectionType = RenderSystem.getProjectionType();
        modelView = new Matrix4f(RenderSystem.getModelViewStack());
        open = true;
        depth++;
    }

    public static Render2DState capture() { return new Render2DState(true); }

    public static Render2DState join() { return depth > 0 ? JOINED : capture(); }

    public static boolean isJoined() { return depth > 0; }

    @Override
    public void close() {
        if (!open) return;
        open = false;
        depth--;
        GuiClipState.onBox(scissorX, scissorY, scissorWidth, scissorHeight);
        if (scissor) GuiClipState.onEnable(); else GuiClipState.onDisable();
        if (projection != null) RenderSystem.setProjectionMatrix(projection, projectionType);
        RenderSystem.getModelViewStack().set(modelView);
        PhazeGfx.setShaderColor(color[0], color[1], color[2], color[3]);
    }
}
