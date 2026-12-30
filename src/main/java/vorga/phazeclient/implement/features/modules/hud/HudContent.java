package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;

/** A panel in local GUI units. The HUD host owns the transform, background and input. */
public interface HudContent {
    record Bounds(int width, int height) {}

    /** Null suppresses an empty panel, including its hit area. */
    Bounds measure(Minecraft client, boolean editing);
    void paint(PhazeGraphics context, Minecraft client, boolean editing);
    default void tickHud(Minecraft client) {}
}
