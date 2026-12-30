package vorga.phazeclient.api.system.hud;

import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;

/** Keeps the native skin extractor aligned with the HUD's pose and clip. */
public final class HudPlayerFaces {
    private HudPlayerFaces() { }
    public static void draw(PhazeGraphics context, PlayerSkin skin, int x, int y, int size) {
        draw(context, skin, x, y, size, -1);
    }
    public static void draw(PhazeGraphics context, PlayerSkin skin, int x, int y, int size, int color) {
        var pose = context.vanilla().pose();
        var snapshot = HudGui.pose(context);
        pose.pushMatrix();
        try {
            pose.set(snapshot);
            PlayerFaceExtractor.extractRenderState(context.vanilla(), skin, x, y, size, color);
        } finally { pose.popMatrix(); }
    }
    public static void draw(PhazeGraphics context, Identifier texture, int x, int y, int size,
                            boolean hat, boolean upsideDown, int color) {
        var pose = context.vanilla().pose();
        var snapshot = HudGui.pose(context);
        pose.pushMatrix();
        try {
            pose.set(snapshot);
            PlayerFaceExtractor.extractRenderState(context.vanilla(), texture, x, y, size, hat, upsideDown, color);
        } finally { pose.popMatrix(); }
    }
}
