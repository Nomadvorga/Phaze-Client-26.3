package vorga.phazeclient.api.system.gfx;

import com.mojang.renderpearl.api.commands.RenderPass;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;

/**
 * A draw scissored to the mod's clip box that was active when it was submitted. The box is in
 * framebuffer pixels with y up, the form {@link RenderPass#enableScissor} takes.
 */
final class PhazeClippedDraw implements PhazeDraw {
    private final PhazeDraw draw;
    private final int x, y, width, height;
    private int left, bottom, right, top;

    private PhazeClippedDraw(PhazeDraw draw, int x, int y, int width, int height) {
        this.draw = draw;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    /** {@code draw} itself when no clip is active or the draw clips its own primitives. */
    static PhazeDraw of(PhazeDraw draw) {
        if (!GuiClipState.isEnabled() || draw.clipsItself()) return draw;
        return new PhazeClippedDraw(draw, GuiClipState.boxX(), GuiClipState.boxY(),
                Math.max(0, GuiClipState.boxWidth()), Math.max(0, GuiClipState.boxHeight()));
    }

    @Override
    public boolean prepare(PhazeTarget target) {
        left = Math.max(0, x);
        bottom = Math.max(0, y);
        right = (int) Math.min(target.width(), (long) x + width);
        top = (int) Math.min(target.height(), (long) y + height);
        return right > left && top > bottom && draw.prepare(target);
    }

    @Override
    public void draw(RenderPass pass, PhazeTarget target) {
        pass.enableScissor(left, bottom, right - left, top - bottom);
        try {
            draw.draw(pass, target);
        } finally {
            pass.disableScissor();
        }
    }
}
