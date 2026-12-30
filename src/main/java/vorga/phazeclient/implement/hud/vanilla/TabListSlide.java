package vorga.phazeclient.implement.hud.vanilla;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import vorga.phazeclient.api.system.hud.ExordiumAnimationBridge;
import vorga.phazeclient.implement.features.modules.graphics.Animations;
import vorga.phazeclient.implement.features.modules.hud.TabEditor;

public final class TabListSlide {
    private static boolean tabWasOpenedThisCycle;
    private TabListSlide() { }
    public static void tick(Minecraft client) {
        Animations module = Animations.getInstance();
        if (module == null || !module.isTabSlideEnabled()) { tabWasOpenedThisCycle = false; return; }
        if (client == null || client.options == null || client.player == null || client.level == null
                || client.gui.hud.isHidden()) {
            module.snapTabClosed(); tabWasOpenedThisCycle = false; return;
        }
        boolean pressed = TabEditor.isListKeyDown(client);
        module.tickTabSlide(pressed);
        if (pressed && vanillaTabListWouldRender(client)) tabWasOpenedThisCycle = true;
    }
    public static void renderClosing(Minecraft client, PlayerTabOverlay playerListHud, PhazeGraphics context) {
        Animations module = Animations.getInstance();
        if (module == null || !module.isTabSlideEnabled() || client == null || client.options == null
                || client.player == null || client.level == null || client.gui.hud.isHidden()) {
            tabWasOpenedThisCycle = false; return;
        }
        if (TabEditor.isListKeyDown(client)) return;
        if (!module.isTabSlideRendering(false)) { tabWasOpenedThisCycle = false; return; }
        if (!tabWasOpenedThisCycle || ExordiumAnimationBridge.renderClosingPlayerListFromCache()) return;
        Scoreboard scoreboard = client.level.getScoreboard();
        Objective objective = scoreboard.getDisplayObjective(DisplaySlot.LIST);
        playerListHud.setVisible(true);
        try {
            playerListHud.extractRenderState(context.vanilla(), context.guiWidth(), scoreboard, objective);
        } finally {
            playerListHud.setVisible(false);
        }
    }
    private static boolean vanillaTabListWouldRender(Minecraft client) {
        if (client.player == null) return false;
        if (!client.isLocalServer()) return true;
        if (client.player.connection != null && client.player.connection.getListedOnlinePlayers().size() > 1) return true;
        return client.level != null && client.level.getScoreboard().getDisplayObjective(DisplaySlot.LIST) != null;
    }
}
