package vorga.phazeclient.api.system.hud;

import vorga.phazeclient.api.system.gfx.PhazeGraphics;

public interface BossBarHudAccess {
    void phaze$updateLayout();

    void phaze$renderPreview(PhazeGraphics context);
}
