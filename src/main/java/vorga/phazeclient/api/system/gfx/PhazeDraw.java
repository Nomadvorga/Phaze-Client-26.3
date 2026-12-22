package vorga.phazeclient.api.system.gfx;

import com.mojang.renderpearl.api.commands.RenderPass;

import java.util.List;

public interface PhazeDraw extends PhazeCommand {
    boolean prepare(PhazeTarget target);

    void draw(RenderPass pass, PhazeTarget target);

    default boolean clipsItself() {
        return false;
    }

    @Override
    default void execute(PhazeTarget target) {
        PhazeGfx.run(List.of(this), target);
    }
}
