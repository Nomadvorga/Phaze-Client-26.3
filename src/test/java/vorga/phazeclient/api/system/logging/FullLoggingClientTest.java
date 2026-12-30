package vorga.phazeclient.api.system.logging;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.InteractionHand;
import net.minecraft.core.Direction;
import net.minecraft.world.Difficulty;
import com.mojang.blaze3d.platform.InputConstants;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.implement.features.modules.client.Theme;
import vorga.phazeclient.implement.features.modules.hud.FpsHud;
import vorga.phazeclient.implement.menu.MainMenuScreen;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.menu.components.implement.settings.CheckboxComponent;

import java.nio.file.Files;
import java.nio.file.Path;

public final class FullLoggingClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        Path logs = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("Phaze/logs"));
        SavedState saved = context.computeOnClient(client -> new SavedState(
                fullLogs().isValue(), Theme.getInstance().hideAllOtherCosmetics.isValue(),
                FpsHud.getInstance().getHudX(), FpsHud.getInstance().getHudY()));
        try { runChecks(context, logs); }
        finally {
            context.runOnClient(client -> {
                Theme.getInstance().hideAllOtherCosmetics.setValue(saved.cosmetics());
                FpsHud.getInstance().setHudX(saved.hudX());
                FpsHud.getInstance().setHudY(saved.hudY());
                fullLogs().setValue(saved.logging());
                MenuScreen.INSTANCE.closeModuleDetail();
                client.gui.setScreen(new TitleScreen());
            });
        }
        context.waitForScreen(TitleScreen.class);
        System.out.println("Full logging client checks PASSED");
    }

    private static BooleanSetting fullLogs() {
        return Theme.getInstance().settings().stream().filter(setting -> setting.getRawName().equals("Full Logs"))
                .map(BooleanSetting.class::cast).findFirst().orElseThrow(() -> new AssertionError("Full Logs setting must be registered"));
    }

    private static void runChecks(ClientGameTestContext context, Path logs) {
        String marker = "SMOKE_SESSION_" + java.util.UUID.randomUUID();
        var previousLogs = new java.util.HashSet<Path>();
        if (Files.isDirectory(logs)) {
            try (var files = Files.list(logs)) { files.forEach(previousLogs::add); }
            catch (java.io.IOException error) { throw new AssertionError("Could not list prior full logs", error); }
        }
        context.runOnClient(client -> {
            Theme settings = Theme.getInstance();
            if (fullLogs().isValue()) check(FullLog.isEnabled(), "Saved preference starts logging before test enables it");
            fullLogs().setValue(false);
            fullLogs().setValue(true);
            check(FullLog.isEnabled(), "Full Logs setting starts writer");
            FullLog.event(marker, "BEGIN");
            client.gui.setScreen(new MainMenuScreen());
            client.gui.screen().children().stream()
                    .filter(child -> child instanceof Button button && button.getMessage().getString().equals(Lang.t("setting.singleplayer")))
                    .map(child -> (Button) child).findFirst().orElseThrow().onPress(new KeyEvent(InputConstants.KEY_RETURN, InputConstants.KEYCODE_RETURN, 0));
            MenuScreen.INSTANCE.openGui();
            MenuScreen.INSTANCE.openModuleDetail(settings);
        });
        BooleanSetting cosmetics = Theme.getInstance().hideAllOtherCosmetics;
        revealToggle(context, cosmetics);
        context.runOnClient(client -> {
            CheckboxComponent component = checkbox(cosmetics);
            boolean before = cosmetics.isValue();
            double x = component.x + component.width - 20;
            double y = component.y + component.height / 2;
            check(component.mouseClicked(x, y, 0), "Rendered Phaze toggle handles click");
            component.mouseReleased(x, y, 0);
            check(cosmetics.isValue() != before, "Click toggled the intended cosmetics setting");
            FpsHud.getInstance().setHudX(88.0F);
            FpsHud.getInstance().setHudY(99.0F);
            FullLog.error("SMOKE_EXPECTED_ERROR", new IllegalStateException("full-log-test-stack"));
            FullLog.event("VANILLA_SECTION_BEGIN", "marker");
            client.gui.setScreen(new OptionsScreen(client.gui.screen(), client.options));
        });
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(2);
        context.runOnClient(client -> {
            FullLog.event("VANILLA_SECTION_END", "marker");
            client.gui.setScreen(new TitleScreen());
        });
        gameplay(context);
        context.runOnClient(client -> {
            long started = System.nanoTime();
            fullLogs().setValue(false);
            check(System.nanoTime() - started < 250_000_000L, "Disable never waits for disk drain on render thread");
            check(!FullLog.isEnabled(), "Full Logs setting stops writer");
        });
        FullLog.stop();
        try {
            StringBuilder text = new StringBuilder();
            try (var files = Files.list(logs)) {
                for (Path path : files.filter(path -> !previousLogs.contains(path) && path.getFileName().toString().startsWith("full-summary-"))
                        .sorted().toList()) {
                    String part = Files.readString(path);
                    check(part.endsWith("[MIXIN_IDS] END\n"), "Every real game part ends with dictionary");
                    text.append(part);
                }
            }
            String all = text.toString();
            check(all.contains("[" + marker + "]"), "Smoke session was written");
            String log = all.substring(all.indexOf("[" + marker + "]"));
            check(log.contains("CheckboxComponent") && log.contains("Hide All Other Cosmetics"), "GUI identifies exact component/setting");
            check(log.contains("CLICK_HANDLED") && log.contains(" x=") && log.contains(" y="), "GUI handled click has coordinates");
            check(log.contains("BUTTON_PRESS") && log.contains("label=" + Lang.t("setting.singleplayer")), "Custom main menu button has label");
            check(log.contains("PHAZE_HUD_TRANSFORM") && log.contains("hudX=88.0") && log.contains("hudY=99.0"), "HUD movement captured");
            check(log.contains("SMOKE_EXPECTED_ERROR") && log.contains("full-log-test-stack") && log.contains("FullLoggingClientTest"), "Full error stack captured");
            check(all.contains("APPLIED_OK") && all.contains("tracedMethods="), "Real mixin lifecycle recorded");
            check(log.contains("[MIXIN_STATUS] status=OK") && log.contains("RETURN_OK="), "Runtime mixin summaries active");
            check(java.util.regex.Pattern.compile("\\[MIXIN_STATUS] status=OK mixin=\\d+ calls=").matcher(log).find(), "Real probes use numeric IDs");
            check(all.contains(" - vorga.phazeclient.mixins."), "Dictionary resolves real mixin names");
            for (String category : new String[]{"PLAYER_TICK", "CROSSHAIR", "BLOCK_ACTION", "INTERACT_ITEM",
                    "INVENTORY_ACTION", "GAMEPLAY_MOUSE", "PACKET_SEND", "PACKET_RECEIVE"})
                check(log.contains("[" + category + "]"), "Real gameplay category: " + category);
            String vanilla = log.substring(log.indexOf("[VANILLA_SECTION_BEGIN]"), log.indexOf("[VANILLA_SECTION_END]"));
            check(!vanilla.contains("SCREEN_CLICK") && !vanilla.contains("CLICK_DISPATCH") && !vanilla.contains("CLICK_HANDLED")
                    && !vanilla.contains("GAMEPLAY_MOUSE"), "Vanilla buttons do not produce Phaze GUI/gameplay clicks");
        } catch (Exception error) { throw new AssertionError("Could not inspect full logs", error); }
        idleToggles(context);
    }

    private static CheckboxComponent checkbox(BooleanSetting setting) {
        return (CheckboxComponent) MenuScreen.INSTANCE.getModuleDetailComponent().getSettingComponents().stream()
                .filter(row -> row.getSetting() == setting).findFirst().orElseThrow();
    }

    // Layout assigns bounds to off-screen rows too. Scroll the freshly opened panel until the
    // actual switch is in its interactive viewport, regardless of the current GUI scale.
    private static void revealToggle(ClientGameTestContext context, BooleanSetting setting) {
        context.waitFor(client -> client.gui.screen() == MenuScreen.INSTANCE && checkbox(setting).width > 0);
        context.runOnClient(client -> {
            var panel = MenuScreen.INSTANCE.getModuleDetailComponent();
            var row = checkbox(setting);
            double centerX = panel.contentX() + panel.contentWidth() / 2;
            double centerY = panel.contentY() + panel.contentHeight() / 2;
            double distance = row.y + row.height / 2 - centerY;
            if (distance > 0) panel.mouseScrolled(centerX, centerY, -distance / 20.0);
        });
        context.waitFor(client -> {
            var row = checkbox(setting);
            return MenuScreen.INSTANCE.getModuleDetailComponent()
                    .isInteractiveHover(row.x + row.width - 20, row.y + row.height / 2);
        });
    }

    private static void idleToggles(ClientGameTestContext context) {
        long[] worst = {0};
        for (int cycle = 0; cycle < 3; cycle++) {
            context.runOnClient(client -> {
                fullLogs().setValue(true);
                MenuScreen.INSTANCE.openGui();
                MenuScreen.INSTANCE.openModuleDetail(Theme.getInstance());
            });
            revealToggle(context, fullLogs());
            context.waitTicks(50);
            context.runOnClient(client -> {
                CheckboxComponent component = checkbox(fullLogs());
                double x = component.x + component.width - 20;
                double y = component.y + component.height / 2;
                long started = System.nanoTime();
                check(component.mouseClicked(x, y, 0), "Full Logs checkbox handles real disable click");
                component.mouseReleased(x, y, 0);
                long elapsed = System.nanoTime() - started;
                worst[0] = Math.max(worst[0], elapsed);
                check(elapsed < 250_000_000L, "Idle disable does not join writer: " + elapsed / 1_000_000L + " ms");
                check(!fullLogs().isValue() && !FullLog.isEnabled(), "Checkbox disables immediately");
                client.gui.setScreen(new TitleScreen());
            });
        }
        FullLog.stop();
        System.out.println("Full Logs idle checkbox toggles: max disable=" + worst[0] / 1_000_000.0 + " ms");
    }

    private record SavedState(boolean logging, boolean cosmetics, float hudX, float hudY) {}

    private static void gameplay(ClientGameTestContext context) {
        try (var world = context.worldBuilder().adjustSettings(creator -> {
            creator.setName("Phaze Full Logs");
            creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            creator.setDifficulty(Difficulty.PEACEFUL);
        }).create()) {
            context.waitFor(client -> client.player != null && client.level != null);
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                client.gameMode.startDestroyBlock(client.player.blockPosition().below(), Direction.UP);
                client.gameMode.stopDestroyBlock();
                client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
                client.gameMode.handleContainerInput(client.player.containerMenu.containerId, 36, 0, ContainerInput.PICKUP, client.player);
            });
            context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
            context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
            context.getInput().holdKey(options -> options.keyUp);
            context.waitTicks(30);
            context.getInput().releaseKey(options -> options.keyUp);
        }
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
