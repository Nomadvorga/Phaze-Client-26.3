package vorga.phazeclient.implement.features.modules.other;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.DisplaySlot;
import com.mojang.blaze3d.platform.InputConstants;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.setting.Setting;
import vorga.phazeclient.implement.config.ConfigManager;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.function.Consumer;

/** Exercises the real GameRenderer hook with a server-backed player, never calls warning.render directly. */
public final class LowHealthOverlayClientTest implements FabricClientGameTest {
    private static final int RED = 0xFFFF0000;
    private static final String OBJECTIVE = "phaze_low_hp";

    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        SavedState saved = context.computeOnClient(client -> {
            requireIsolatedRun(client);
            check(client.level == null && client.player == null, "fixture starts without an existing world");
            return SavedState.capture(client);
        });
        TestSingleplayerContext world = null;
        Path save = null;
        try {
            context.runOnClient(client -> {
                // Setting setters normally trigger debounced config saves. Restore these listeners last.
                Setting.setGlobalChangeListener(null);
                Module.setGlobalStateChangeListener(null);
                var warning = LowHealthWarning.getInstance();
                warning.setStateSilent(false);
                warning.stopHeartbeat();
                warning.heartbeatSound.setValue(false);
                warning.threshold.setValue(6);
                warning.pulseSpeed.setValue(1);
                warning.color.setColor(RED);
                client.options.pauseOnLostFocus = false;
                if (client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.options.guiScale().set(2);
                if (client.getDebugOverlay().showDebugScreen()) client.debugEntries.toggleDebugOverlay();
                LowHealthOverlayProbe.reset();
            });
            context.getInput().resizeWindow(854, 480);
            world = context.worldBuilder().adjustSettings(creator -> {
                creator.setName("Phaze Low HP overlay integration");
                creator.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
                creator.setDifficulty(Difficulty.NORMAL);
                creator.setAllowCommands(true);
                creator.getGameRules().set(GameRules.NATURAL_HEALTH_REGENERATION, false, null);
            }).create();
            save = world.getWorldSave().getSaveDirectory();
            Path run = context.computeOnClient(client -> client.gameDirectory.toPath().toRealPath());
            check(save.toRealPath().startsWith(run.resolve("saves")), "test world belongs to the isolated runner");
            world.getConnection().waitForChunksRender();
            context.waitFor(client -> client.player != null && client.level != null && client.gui.overlay() == null);
            context.runOnClient(client -> client.gui.setScreen(null));
            setPlayer(context, world, GameType.SURVIVAL, 4);
            context.runOnClient(client -> {
                LowHealthWarning.getInstance().setStateSilent(true);
                check(LowHealthWarning.getInstance().isEnabled(), "warning really enabled in singleplayer");
            });

            sample(context, "survival-hud", true, false, false, null, false);
            world.getServer().runCommand("scoreboard objectives add " + OBJECTIVE + " dummy \"Low HP overlay fixture\"");
            world.getServer().runCommand("scoreboard players set VisibleRow " + OBJECTIVE + " 7");
            world.getServer().runCommand("scoreboard objectives setdisplay sidebar " + OBJECTIVE);
            context.waitFor(client -> {
                var objective = client.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
                return objective != null && objective.getName().equals(OBJECTIVE)
                        && !client.level.getScoreboard().listPlayerScores(objective).isEmpty();
            });
            sample(context, "scoreboard", true, false, true, null, false);
            context.getInput().pressKey(InputConstants.KEY_F3);
            context.waitFor(client -> client.getDebugOverlay().showDebugScreen());
            sample(context, "f3-and-scoreboard", true, true, true, null, false);
            context.getInput().pressKey(InputConstants.KEY_F3);
            context.waitFor(client -> !client.getDebugOverlay().showDebugScreen());

            // Use the actual inventory key and real handler/player, not a surrogate screen.
            context.getInput().pressKey(options -> options.keyInventory);
            context.waitForScreen(InventoryScreen.class);
            context.runOnClient(client -> check(((InventoryScreen) client.gui.screen()).getMenu()
                    == client.player.inventoryMenu, "inventory uses the live player's screen handler"));
            sample(context, "inventory", true, false, true, InventoryScreen.class, false);
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            context.waitForScreen(null);
            context.getInput().pressKey(options -> options.keyChat);
            context.waitForScreen(ChatScreen.class);
            sample(context, "chat", true, false, true, ChatScreen.class, false);

            context.runOnClient(client -> {
                client.gui.toastManager().clear();
                client.gui.setScreen(new WhiteReferenceScreen());
            });
            sample(context, "white-ui-active", true, false, true, WhiteReferenceScreen.class, true);
            context.runOnClient(client -> LowHealthWarning.getInstance().color.setColor(0x40FF0000));
            sample(context, "white-ui-quarter-alpha", true, false, true, WhiteReferenceScreen.class, true);
            context.runOnClient(client -> LowHealthWarning.getInstance().color.setColor(0x00FF0000));
            sample(context, "alpha-zero", false, false, true, WhiteReferenceScreen.class, true);
            context.runOnClient(client -> {
                LowHealthWarning.getInstance().color.setColor(RED);
                LowHealthWarning.getInstance().setStateSilent(false);
            });
            sample(context, "disabled", false, false, true, WhiteReferenceScreen.class, true);
            context.runOnClient(client -> LowHealthWarning.getInstance().setStateSilent(true));
            setPlayer(context, world, GameType.SURVIVAL, 7); // Just above the threshold.
            sample(context, "healthy", false, false, true, WhiteReferenceScreen.class, true);
            setPlayer(context, world, GameType.SURVIVAL, 6); // Inclusive boundary.
            sample(context, "at-threshold", true, false, true, WhiteReferenceScreen.class, true);
            setPlayer(context, world, GameType.CREATIVE, 4);
            sample(context, "creative", false, false, true, WhiteReferenceScreen.class, true);
            setPlayer(context, world, GameType.SPECTATOR, 4);
            sample(context, "spectator", false, false, true, WhiteReferenceScreen.class, true);
            setPlayer(context, world, GameType.SURVIVAL, 4);
            sample(context, "survival-reactivated", true, false, true, WhiteReferenceScreen.class, true);
        } catch (IOException e) {
            throw new RuntimeException("Could not inspect isolated overlay world/screenshot", e);
        } finally {
            try {
                context.runOnClient(client -> {
                    LowHealthOverlayProbe.stop();
                    LowHealthWarning.getInstance().setStateSilent(false);
                    LowHealthWarning.getInstance().stopHeartbeat();
                    client.gui.setScreen(null);
                });
                if (world != null) world.close(); // Disconnect and await integrated-server shutdown before deleting.
                if (save != null) deleteFixtureWorld(context, save);
            } finally {
                try {
                    context.getInput().resizeWindow(saved.width(), saved.height());
                } finally {
                    context.runOnClient(client -> saved.restore(client));
                }
            }
        }
        context.runOnClient(client -> check(client.level == null && client.player == null, "test world disconnected"));
        System.out.println("Low health real-world overlay integration PASSED");
    }

    private static void setPlayer(ClientGameTestContext context, TestSingleplayerContext world, GameType mode, float hp) {
        world.getServer().runOnServer(server -> {
            check(server.getPlayerList().getPlayers().size() == 1, "one isolated server player");
            var player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(mode);
            player.setHealth(hp);
        });
        context.waitFor(client -> client.gameMode.getPlayerMode() == mode
                && client.player.getHealth() == hp && client.player.isCreative() == (mode == GameType.CREATIVE)
                && client.player.isSpectator() == (mode == GameType.SPECTATOR));
    }

    private static void sample(ClientGameTestContext context, String name, boolean active, boolean debug,
                               boolean scoreboard, Class<? extends Screen> screen, boolean pixels) throws IOException {
        context.runOnClient(client -> {
            check(client.gui.overlay() == null, name + ": no loading overlay");
            LowHealthOverlayProbe.start();
            // The screenshot API also invokes the real GameRenderer. Explicit rendering avoids
            // relying on waitTicks producing frames (the gametest runner can run ticks headlessly).
            for (int i = 0; i < 5; i++) {
                // Submit each frame before RenderPearl reuses its ring buffers.
                client.renderFrame(true);
            }
        });
        Path screenshot = context.takeScreenshot("low-health-overlay-" + name);
        context.runOnClient(client -> LowHealthOverlayProbe.verify(name, active, debug, scoreboard, screen));
        System.out.println("Low health overlay screenshot: " + screenshot);
        if (pixels) {
            int alpha = context.computeOnClient(client -> LowHealthWarning.getInstance().color.getColor() >>> 24);
            try (var input = Files.newInputStream(screenshot); NativeImage image = NativeImage.read(input)) {
                check(image.getWidth() >= 854 && image.getHeight() >= 480, name + ": full-size framebuffer");
                for (double x : new double[]{0.02, 0.98}) {
                    for (double y : new double[]{0.02, 0.98}) {
                        int pixel = image.getPixel((int) (x * (image.getWidth() - 1)), (int) (y * (image.getHeight() - 1)));
                        int red = channel(pixel, 16), green = channel(pixel, 8), blue = channel(pixel, 0);
                        check(red >= 250 && Math.abs(green - blue) <= 3, name + ": pure red composites normally over neutral white UI");
                        if (active) {
                            // Accept the ENTIRE pulse range; never compare pulse phases/screenshots.
                            check(green >= 255 - alpha - 6 && green <= 255 - Math.round(alpha * 0.4f) + 6,
                                    name + ": visible edge attenuation respects color alpha at every pulse phase: " + green);
                        } else {
                            check(green >= 250 && blue >= 250, name + ": inactive state leaves corners white");
                        }
                    }
                }
                int center = image.getPixel(image.getWidth() / 2, image.getHeight() / 2);
                check(channel(center, 16) >= 250 && channel(center, 8) >= 250 && channel(center, 0) >= 250,
                        name + ": transparent center preserves white UI");
            }
        }
    }

    private static int channel(int pixel, int shift) { return (pixel >>> shift) & 255; }

    private static void requireIsolatedRun(Minecraft client) {
        try {
            Path run = client.gameDirectory.toPath().toRealPath();
            check(System.getProperty("fabric.client.gametest") != null
                            && run.endsWith(Path.of("build", "pack-preview-client-test")),
                    "overlay tests require the build/pack-preview-client-test gametest runner");
            check(ConfigManager.getInstance().getConfigsDir().toPath().toRealPath().startsWith(run),
                    "all Phaze config writes are confined to the test runner");
        } catch (IOException e) {
            throw new AssertionError("Could not verify isolated test directories", e);
        }
    }

    private static void deleteFixtureWorld(ClientGameTestContext context, Path save) {
        try {
            Path run = context.computeOnClient(client -> client.gameDirectory.toPath().toRealPath());
            Path real = save.toRealPath();
            check(real.startsWith(run.resolve("saves")) && !real.equals(run.resolve("saves")), "delete only this fixture save");
            try (var paths = Files.walk(real)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
            check(!Files.exists(real), "fixture save deleted after shutdown");
        } catch (IOException e) {
            throw new RuntimeException("Could not remove isolated overlay test world", e);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /** The static listener fields have setters, but Lombok does not generate static getters. */
    @SuppressWarnings("unchecked")
    private static <T> Consumer<T> savedListener(Class<?> owner, String name) {
        try {
            var field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return (Consumer<T>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Could not preserve " + owner.getSimpleName() + "." + name, e);
        }
    }

    private record SavedState(boolean enabled, boolean heartbeat, int color, float threshold, float pulseSpeed,
                              int width, int height, int guiScale, boolean hudHidden, boolean pauseOnLostFocus,
                              boolean debug, Screen screen, Consumer<Setting> settingListener, Consumer<Module> moduleListener) {
        static SavedState capture(Minecraft client) {
            var warning = LowHealthWarning.getInstance();
            return new SavedState(warning.state, warning.heartbeatSound.isValue(), warning.color.getColor(),
                    warning.threshold.getValue(), warning.pulseSpeed.getValue(), client.getWindow().getScreenWidth(),
                    client.getWindow().getScreenHeight(), client.options.guiScale().get(), client.gui.hud.isHidden(),
                    client.options.pauseOnLostFocus, client.getDebugOverlay().showDebugScreen(), client.gui.screen(),
                    savedListener(Setting.class, "globalChangeListener"), savedListener(Module.class, "globalStateChangeListener"));
        }

        void restore(Minecraft client) {
            try {
                var warning = LowHealthWarning.getInstance();
                warning.stopHeartbeat();
                warning.heartbeatSound.setValue(heartbeat);
                warning.color.setColor(color);
                warning.threshold.setValue(threshold);
                warning.pulseSpeed.setValue(pulseSpeed);
                warning.setStateSilent(enabled);
                client.options.guiScale().set(guiScale);
                if (client.gui.hud.isHidden() != hudHidden) client.gui.hud.toggle();
                client.options.pauseOnLostFocus = pauseOnLostFocus;
                if (client.getDebugOverlay().showDebugScreen() != debug) client.debugEntries.toggleDebugOverlay();
                client.gui.setScreen(screen);
            } finally {
                Setting.setGlobalChangeListener(settingListener);
                Module.setGlobalStateChangeListener(moduleListener);
            }
        }
    }

    private static final class WhiteReferenceScreen extends Screen {
        WhiteReferenceScreen() { super(Component.literal("Low HP overlay white UI compositing reference")); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            // Put the reference surface above earlier GUI content before the warning draws.
            context.nextStratum();
            context.fill(0, 0, width, height, 0xFFFFFFFF);
        }

        @Override
        public boolean isPauseScreen() { return false; }

        @Override
        public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {}
    }
}
