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

    @Override
    default void execute(PhazeTarget target) {
        PhazeGfx.run(List.of(this), target);
    }
}
