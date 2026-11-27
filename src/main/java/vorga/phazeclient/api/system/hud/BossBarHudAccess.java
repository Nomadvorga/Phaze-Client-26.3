package vorga.phazeclient.api.system.hud;

import net.minecraft.client.gui.GuiGraphics;

public interface BossBarHudAccess {
    void phaze$updateLayout();

    void phaze$renderPreview(GuiGraphics context);
}
