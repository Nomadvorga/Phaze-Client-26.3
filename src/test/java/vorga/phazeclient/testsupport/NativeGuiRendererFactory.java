package vorga.phazeclient.testsupport;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.pip.*;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import vorga.phazeclient.implement.cosmetics.CosmeticGuiElementRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticPlayerPreviewRenderer;

/** Independent native GUI state and item atlas; never resets the game's pending GUI state. */
public final class NativeGuiRendererFactory {
    private NativeGuiRendererFactory() {}
    public static GuiRenderer create(Minecraft client, GuiRenderState state) {
        return new GuiRenderer(state, client.gameRenderer.featureRenderDispatcher(), List.of(
                new CosmeticPlayerPreviewRenderer(), new GuiSkinRenderer(), new GuiBookModelRenderer(),
                new GuiBannerResultRenderer(client.getAtlasManager()), new GuiProfilerChartRenderer(),
                new CosmeticGuiElementRenderer()));
    }
}
