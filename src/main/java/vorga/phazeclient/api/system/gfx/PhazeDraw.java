package vorga.phazeclient.api.system.gfx;

import com.mojang.renderpearl.api.commands.RenderPass;

import java.util.List;

/**
 * A command that only draws into the target, so neighbouring draws share one render pass.
 * {@code Projection} and {@code DynamicTransforms} are already bound on that pass.
 */
public interface PhazeDraw extends PhazeCommand {
    /** Uploads what the draw needs; no pass is open yet. Returns false when there is nothing to draw. */
    boolean prepare(PhazeTarget target);

    void draw(RenderPass pass, PhazeTarget target);

    /**
     * True when the draw applies the mod's clip to each of its primitives. Any other draw is scissored
     * to the clip box that is active when it is submitted.
     */
    default boolean clipsItself() {
        return false;
    }

    @Override
    default void execute(PhazeTarget target) {
        PhazeGfx.run(List.of(this), target);
    }
}
