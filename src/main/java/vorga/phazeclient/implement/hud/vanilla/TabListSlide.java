package vorga.phazeclient.implement.hud.vanilla;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import vorga.phazeclient.api.system.hud.ExordiumAnimationBridge;
import vorga.phazeclient.implement.features.modules.hud.TabEditor;
import vorga.phazeclient.implement.features.modules.other.Animations;

/** Drives the tab-list slide animation and renders the closing slide after the key is released. */
public final class TabListSlide {
    private static boolean tabWasOpenedThisCycle = false;

    private TabListSlide() {}

    public static void tick(Minecraft client) {
        Animations module = Animations.getInstance();
        if (module == null || !module.isTabSlideEnabled()) {
            tabWasOpenedThisCycle = false;
            return;
        }
        if (client == null || client.options == null) {
            tabWasOpenedThisCycle = false;
            return;
        }
        if (client.gui.hud.isHidden()) {
            module.snapTabClosed();
            tabWasOpenedThisCycle = false;
            return;
        }

        boolean keyPressed = TabEditor.isListKeyDown(client);
        module.tickTabSlide(keyPressed);

        if (keyPressed && vanillaTabListWouldRender(client)) {
            tabWasOpenedThisCycle = true;
        }
    }

    public static void renderClosing(Minecraft client, PlayerTabOverlay playerListHud, PhazeGraphics context) {
        Animations module = Animations.getInstance();
        if (module == null || !module.isTabSlideEnabled()) {
            tabWasOpenedThisCycle = false;
            return;
        }
        if (client == null || client.options == null || client.gui.hud.isHidden()) {
            tabWasOpenedThisCycle = false;
            return;
        }

        if (TabEditor.isListKeyDown(client)) {
            return;
        }
        if (!module.isTabSlideRendering(false)) {
            tabWasOpenedThisCycle = false;
            return;
        }
        if (!tabWasOpenedThisCycle) return;

        if (ExordiumAnimationBridge.renderClosingPlayerListFromCache()) {
            return;
        }

        // Exordium is optional. When it is absent or has not completed its
        // first player-list capture yet, preserve the original full-render
        // close path as a correctness fallback.
        playerListHud.setVisible(true);
        Scoreboard scoreboard = client.level == null ? null : client.level.getScoreboard();
        Objective objective = scoreboard == null ? null
                : scoreboard.getDisplayObjective(DisplaySlot.LIST);
        playerListHud.extractRenderState(context.vanilla(), context.guiWidth(), scoreboard, objective);
        playerListHud.setVisible(false);
    }

    private static boolean vanillaTabListWouldRender(Minecraft client) {
        if (client.player == null) return false;
        if (!client.isLocalServer()) return true;
        if (client.player.connection != null
                && client.player.connection.getListedOnlinePlayers().size() > 1) return true;
        if (client.level != null) {
            Scoreboard scoreboard = client.level.getScoreboard();
            return scoreboard != null && scoreboard.getDisplayObjective(DisplaySlot.LIST) != null;
        }
        return false;
    }
}
