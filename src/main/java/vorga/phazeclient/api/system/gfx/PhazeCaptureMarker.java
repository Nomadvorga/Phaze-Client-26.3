package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.Nullable;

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
