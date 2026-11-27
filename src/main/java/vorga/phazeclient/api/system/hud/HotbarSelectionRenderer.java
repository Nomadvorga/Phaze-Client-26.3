package vorga.phazeclient.api.system.hud;

import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.metadata.gui.GuiSpriteScaling;
import net.minecraft.resources.Identifier;

/** Crops the default selector's UVs instead of splitting the GUI batch with a GPU scissor. */
public final class HotbarSelectionRenderer {
    private HotbarSelectionRenderer() {}

    public static void drawClipped(GuiGraphics context, Function<Identifier, RenderType> layerFactory,
                                   Identifier texture, int x, int y, int width, int height,
                                   int left, int top, int right, int bottom) {
        int x1 = Math.max(x, left), y1 = Math.max(y, top);
        int x2 = Math.min(x + width, right), y2 = Math.min(y + height, bottom);
        if (x2 <= x1 || y2 <= y1) return;
        if (x1 == x && y1 == y && x2 == x + width && y2 == y + height) {
            context.blitSprite(layerFactory, texture, x, y, width, height);
            return;
        }
        var atlas = Minecraft.getInstance().getGuiSprites();
        if (atlas.getSpriteScaling(atlas.getSprite(texture)) instanceof GuiSpriteScaling.Stretch) {
            context.blitSprite(layerFactory, texture, width, height,
                    x1 - x, y1 - y, x1, y1, x2 - x1, y2 - y1);
        } else {
            // Resource packs may tile/nine-slice this sprite. Keep their exact scaling semantics.
            context.enableScissor(left, top, right, bottom);
            try {
                context.blitSprite(layerFactory, texture, x, y, width, height);
            } finally {
                context.disableScissor();
            }
        }
    }
}
