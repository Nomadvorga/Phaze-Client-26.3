package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.Nullable;

/**
 * Start or end of a capture that holds vanilla GUI elements. Like {@link PhazeSegmentState} it has no
 * vertices; {@code GuiRendererPhazeMixin} draws what lies between the two markers into the capture's texture.
 */
public record PhazeCaptureMarker(PhazeOffscreen.Embedded capture, boolean begin, ScreenRectangle bounds)
        implements GuiElementRenderState {
    @Override
    public void buildVertices(VertexConsumer vertexConsumer) {
    }

    @Override
    public RenderPipeline pipeline() {
        return PhazeSegmentState.MARKER;
    }

    @Override
    public TextureSetup textureSetup() {
        return TextureSetup.noTexture();
    }

    @Override
    public @Nullable ScreenRectangle scissorArea() {
        return null;
    }
}
