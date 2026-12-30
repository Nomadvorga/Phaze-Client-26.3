package vorga.phazeclient.implement.hud;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import com.mojang.blaze3d.vertex.PoseStack;
import vorga.phazeclient.api.system.shape.ShapeProperties;
import vorga.phazeclient.implement.features.modules.hud.PaperDoll;
import vorga.phazeclient.implement.features.modules.hud.RectHudModule;

/** One widget's render-thread state. Bounds are pixels, dimensions before scaling are panel units. */
final class HudState {
    @FunctionalInterface
    interface Draw {
        void draw(PhazeGraphics context, Minecraft client, HudFrame frame);
    }

    final RectHudModule owner;
    final int blurSlot;
    Draw renderer;
    boolean registered, editorOnly;
    float baseWidth, baseHeight;
    float x, y, width, height;
    boolean valid;
    boolean inputRegistered;
    boolean previousVisible, previousBlur;
    final HudColorTransition background = new HudColorTransition();
    boolean animating;
    private ShapeProperties panelShape;
    private final PoseStack shapePose = new PoseStack();
    int backgroundColor;
    float hover;

    HudState(RectHudModule owner, int blurSlot) {
        this.owner = owner;
        this.blurSlot = blurSlot;
    }

    void releaseAnchorSpace() {
        // Manual positions need the saved extent when rescaling to a different window.
        if (owner.followsHudAnchor() && (owner.getHudLayoutWidth() > 0 || owner.getHudLayoutHeight() > 0)) {
            owner.setHudLayoutSize(0, 0);
        }
    }

    // Blur snapshots vertex data on submission, so adjacent tiles can share this builder result.
    ShapeProperties shape(PoseStack pose, float left, float top, float w, float h, float radius, float quality) {
        shapePose.last().pose().set(pose.last().pose());
        if (panelShape == null) {
            panelShape = ShapeProperties.create(shapePose, left, top, w, h)
                    .round(radius).softness(0).quality(quality).color(0xFFFFFFFF).build();
        } else {

            panelShape.setX(left);
            panelShape.setY(top);
            panelShape.setWidth(w);
            panelShape.setHeight(h);
            panelShape.getRound().set(radius);
            panelShape.setQuality(quality);
        }
        return panelShape;
    }

    float coordinateScale(float guiScale) {
        return owner instanceof PaperDoll ? guiScale : 1;
    }

    float pixelScale(float guiScale) {
        return owner.getRenderHudScale() * coordinateScale(guiScale);
    }

    float anchorX() {
        return owner instanceof PaperDoll ? x + width * 0.5f : x;
    }

    void measure(float guiScale) {
        float scale = owner.getRenderHudScale();
        float w = owner instanceof PaperDoll ? PaperDoll.panelWidth(scale) : baseWidth * scale;
        float h = baseHeight * scale;
        owner.setHudLayoutSize(w, h);
        float factor = coordinateScale(guiScale);
        width = w * factor;
        height = h * factor;
    }

    void syncPosition(float guiScale) {
        float factor = coordinateScale(guiScale);
        var origin = owner.hudPosition();
        x = origin.x() * factor;
        y = origin.y() * factor;
    }
}
