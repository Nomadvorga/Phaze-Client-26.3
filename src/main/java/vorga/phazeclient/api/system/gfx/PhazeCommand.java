package vorga.phazeclient.api.system.gfx;

/**
 * One recorded mod draw or other GPU step. Commands are replayed in submission order by
 * {@link PhazeGfx#run}, with no render pass open.
 */
public interface PhazeCommand {
    void execute(PhazeTarget target);
}
