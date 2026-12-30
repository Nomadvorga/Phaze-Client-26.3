package vorga.phazeclient.api.system.hud;

import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.api.system.shape.implement.SolidPanel;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;

/** Native rounded panel path: fill and subpixel border share one shape and one blend operation. */
public final class HudBlurBackground {
    private static final SolidPanel PANEL = new SolidPanel();
    private HudBlurBackground() { }
    public static void drawSolid(PhazeGraphics context, float x, float y, float width, float height,
                                 int fill, int border, float thickness, float radius) {
        if (width <= 0 || height <= 0 || (fill >>> 24 == 0 && (thickness <= 0 || border >>> 24 == 0))) return;
        GuiBatch.use(context);
        PANEL.render(ShapeProperties.create(context.pose(), x, y, width, height)
                .round(radius).softness(1).color(fill).outlineColor(border).thickness(thickness).build());
    }
}
