package vorga.phazeclient.implement.hitcolor;

import net.minecraft.client.renderer.texture.OverlayTexture;

/**
 * The hurt overlay for the equipment of the entity being submitted. It is set by the entity's armor layer and
 * cleared when the next entity starts, so equipment drawn after the armor (elytra, a horse's saddle) follows it
 * and another entity's equipment does not.
 */
public final class ArmorOverlay {
    public static int current = OverlayTexture.NO_OVERLAY;

    private ArmorOverlay() {
    }
}
