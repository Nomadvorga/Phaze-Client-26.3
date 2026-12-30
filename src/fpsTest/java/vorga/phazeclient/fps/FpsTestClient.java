package vorga.phazeclient.fps;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.Options;
import net.minecraft.client.CameraType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.LevelSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vorga.phazeclient.api.system.hud.BatchedHudBuffer;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.config.ConfigManager;
import vorga.phazeclient.implement.hud.BenchmarkPanels;
import vorga.phazeclient.fps.mixin.WindowMixin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** One run per launch. Only this distribution registers the entry point and frame hook. */
public final class FpsTestClient implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("PhazeFPS");
    private static final boolean SMOKE = FabricLoader.getInstance().isDevelopmentEnvironment() && Boolean.getBoolean("phaze.fps.smoke");
    private static final int WARMUP = SMOKE ? 300 : 3000;
    private static final int MEASURE = SMOKE ? 500 : 7000;
    private static final FrameSample SAMPLE = new FrameSample();
    private enum Stage { TITLE, LOADING, SETTLING, MEASURING, DONE }
    private Stage stage = Stage.TITLE;
    private final List<Scene> scenes = Scene.matrix();
    private final String world = "Phaze FPS " + UUID.randomUUID();
    private static IntegratedServer server;
    private static boolean unlimited;
    private static boolean transientFullscreen, restoringFullscreen;

    public static boolean runtimeFullscreen() { return transientFullscreen; }
    public static boolean runtimeOverrides() { return unlimited; }

    static boolean fullscreen(Minecraft client) {
        // Windows native borderless fullscreen deliberately leaves SDL_WINDOW_FULLSCREEN unset.
        return ((WindowMixin) (Object) client.getWindow()).phazeFps$isFullscreen();
    }

    private boolean suspended;
    private boolean enteredFullscreen;
    private Boolean savedPauseOnLostFocus;
    private long stableSince;
    private CompletableFuture<Void> prepared;
    private long deadline, settle, fullscreenDeadline;
    private int index, panels, enabled, width, height, gui;
    private String profile;
    private boolean hidden;
    private CameraType perspective;
    private BenchmarkReport report;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (stage != Stage.DONE && stage != Stage.TITLE) finish(client, "Игра закрыта", true);
        });
    }

    public static boolean fixedView(Minecraft client) {
        return server != null && client.getSingleplayerServer() == server && client.level != null;
    }

    public static void frame() {
        if (SAMPLE.active()) SAMPLE.frame(System.nanoTime());
    }

    private void tick(Minecraft client) {
        if (restoringFullscreen && !fullscreen(client)) {
            transientFullscreen = restoringFullscreen = false;
        }
        if (stage == Stage.DONE) return;
        try {
            if (stage == Stage.TITLE) {
                // A launch directly into a world/server never starts an automatic test.
                if (client.level != null || client.getSingleplayerServer() != null || client.getCurrentServer() != null) {
                    stage = Stage.DONE;
                } else if (client.gui.screen() instanceof TitleScreen && client.gui.overlay() == null) {
                    create(client);
                }
                return;
            }
            long now = System.nanoTime();
            if (now > deadline) throw new IllegalStateException("Time limit exceeded in " + stage);
            if (stage == Stage.LOADING) {
                if (client.gui.screen() instanceof TitleScreen) throw new IllegalStateException("World creation cancelled");
                if (client.level == null || client.player == null || client.gui.screen() != null || client.gui.overlay() != null) return;
                var local = client.getSingleplayerServer();
                if (!owns(local) || !client.hasSingleplayerServer()) {
                    stage = Stage.DONE;
                    return;
                }
                server = local;
                stage = Stage.SETTLING;
                // The unattended development run can lose focus as the display mode changes.
                // Real samples still require focus and restart after a pause.
                if (SMOKE) {
                    savedPauseOnLostFocus = client.options.pauseOnLostFocus;
                    client.options.pauseOnLostFocus = false;
                }
                // Native applies this request at the next frame's window update; keep persisted options unchanged.
                if (!fullscreen(client)) {
                    enteredFullscreen = true;
                    transientFullscreen = true;
                    fullscreenDeadline = now + 10_000_000_000L;
                    client.getWindow().setFullscreen(true);
                }
                prepared = CompletableFuture.runAsync(() -> {
                    if (!owns(local) || local.getPlayerList().getPlayers().size() != 1)
                        throw new IllegalStateException("Unexpected test world");
                    HudWorkload.prepareWorld(local);
                }, local);
                return;
            }
            if (client.getSingleplayerServer() != server || client.player == null || client.level == null) {
                finish(client, "Мир закрыт", true);
                return;
            }
            var window = client.getWindow();
            if (window.isIconified() || !SMOKE && !client.getWindow().isFocused()) {
                if (!suspended) {
                    suspended = true;
                    SAMPLE.stop();
                    deadline = now + 300_000_000_000L;
                    window.setTitle("Phaze FPS Test · Пауза. Верните фокус окну игры");
                }
                return;
            }
            if (suspended) {
                suspended = false;
                // Vanilla may have paused singleplayer on focus loss.
                if (client.gui.screen() instanceof PauseScreen) client.gui.setScreen(null);
                if (stage == Stage.MEASURING) {
                    next(client);
                    return;
                }
                stableSince = settle = 0;
            }
            if (stage == Stage.SETTLING) {
                if (client.gui.screen() != null) {
                    LOG.info("FPS setup interrupted by {} (focused={})", client.gui.screen().getClass().getName(), client.getWindow().isFocused());
                    finish(client, "Тест отменён", false);
                    return;
                }
                if (!fullscreen(client)) {
                    // Native applies the request at the next renderFrame's window update.
                    if (fullscreenDeadline != 0 && now < fullscreenDeadline) return;
                    finish(client, "Тест остановлен. Полноэкранный режим выключен или недоступен", false);
                    return;
                }
                fullscreenDeadline = 0;
                if (!prepared.isDone()) return;
                prepared.join();
                if (!client.player.getInventory().getItem(9).is(Items.DIAMOND) || !client.player.hasEffect(MobEffects.SPEED)
                        || !positioned(client) || client.gui.overlay() != null) return;
                int w = window.getWidth(), h = window.getHeight(), scale = window.getGuiScale();
                if (stableSince == 0 || width != w || height != h || gui != scale || w <= 0 || h <= 0) {
                    width = w;
                    height = h;
                    gui = scale;
                    stableSince = now;
                    settle = 0;
                    return;
                }
                if (now - stableSince < 1_000_000_000L) return;
                if (settle == 0) settle = now;
                client.player.setYRot(0);
                client.player.setXRot(0);
                if (now - settle < (SMOKE ? 1L : 10L) * 1_000_000_000L) return;
                if (!client.levelRenderer.hasRenderedAllSections() && now - settle < 30_000_000_000L) return;
                start(client);
                return;
            }
            Scene scene = scenes.get(index);
            if (scene.chat() ? !(client.gui.screen() instanceof ChatScreen) : client.gui.screen() != null) {
                finish(client, "Тест отменён при смене экрана", false);
                return;
            }
            if (!fullscreen(client) || client.isPaused() || client.gui.overlay() != null || client.gui.hud.isHidden() || !positioned(client)
                    || Math.abs(client.player.getYRot()) > .1f || Math.abs(client.player.getXRot()) > .1f
                    || client.options.getCameraType() != CameraType.FIRST_PERSON || width != window.getWidth()
                    || height != window.getHeight() || gui != window.getGuiScale()) {
                finish(client, "Тест прерван из-за изменения камеры, экрана или размера окна", false);
                return;
            }
            if (SAMPLE.active()) return;
            var stats = SAMPLE.finish();
            int drawn = BenchmarkPanels.laidOut();
            if (!scene.off() && (drawn == 0 || !BatchedHudBuffer.INSTANCE.hasContent()
                    || scene.breakdown() && scene.chat() && drawn != panels))
                throw new IllegalStateException("Missing HUD presentation");
            report.add(scene, enabled, panels, drawn, stats);
            LOG.info("Scene {}/{} complete, {} frames, {} fps, {}/{} panels", index + 1, scenes.size(),
                    stats.frames(), Math.round(stats.fps()), drawn, panels);
            if (++index == scenes.size()) finish(client, "Тест завершён", false);
            else next(client);
        } catch (RuntimeException failure) {
            LOG.error("FPS test failed in {}", stage, failure);
            finish(client, "Ошибка теста. Подробности в latest.log", false);
        }
    }

    private boolean owns(IntegratedServer local) {
        return local != null && world.equals(local.getWorldData().getLevelName())
                && world.equals(local.getWorldPath(LevelResource.ROOT).normalize().getFileName().toString());
    }

    private static boolean positioned(Minecraft client) {
        return client.player.distanceToSqr(.5, 81, .5) < .01;
    }

    private void create(Minecraft client) {
        stage = Stage.LOADING;
        deadline = System.nanoTime() + 300_000_000_000L;
        if (client.getLevelSource().levelExists(world)) throw new IllegalStateException("World already exists");
        var data = new WorldDataConfiguration(new net.minecraft.world.level.DataPackConfig(List.of("vanilla"), List.of()),
                net.minecraft.world.flag.FeatureFlags.VANILLA_SET);
        var info = new LevelSettings(world, GameType.CREATIVE,
                new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), false, data);
        LOG.info("Creating a fresh local FPS test world");
        client.createWorldOpenFlows().createFreshLevel(world, info, new WorldOptions(HudWorkload.SEED, false, false),
                registries -> registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions(), client.gui.screen());
    }

    private void start(Minecraft client) {
        var configs = ConfigManager.getInstance();
        String original = configs.getCurrentConfigName();
        if (configs.createNewConfig() == null) throw new IllegalStateException("Cannot create scratch profile");
        profile = original;
        hidden = client.gui.hud.isHidden();
        perspective = client.options.getCameraType();
        LOG.info("Fullscreen ready, {}x{}, GUI {}", width, height, gui);
        report = new BenchmarkReport(client);
        if (client.gui.hud.isHidden()) client.gui.hud.toggle();
        client.options.setCameraType(CameraType.FIRST_PERSON);
        // Set runtime limits directly so an options.txt write cannot save benchmark overrides.
        unlimited = true;
        client.invalidateSurfaceConfiguration();
        client.getFramerateLimitTracker().setFramerateLimit(Options.UNLIMITED_FRAMERATE_CUTOFF);
        stage = Stage.MEASURING;
        next(client);
    }

    private void next(Minecraft client) {
        Scene scene = scenes.get(index);
        panels = scene.workload().configure(client).size();
        enabled = (int) Main.getInstance().getModuleProvider().getModules().stream()
                .filter(m -> HudWorkload.isHud(m) && m.isEnabled()).count();
        client.getWindow().setTitle("Phaze FPS Test  " + (index + 1) + "/" + scenes.size() + "  ·  "
                + scene.mode() + "  ·  " + scene.label() + "  " + scene.size() + "  ·  Esc — отмена");
        long now = System.nanoTime();
        deadline = now + 90_000_000_000L;
        SAMPLE.begin(now, WARMUP * 1_000_000L, MEASURE * 1_000_000L);
    }

    private void finish(Minecraft client, String status, boolean closing) {
        if (stage == Stage.DONE) return;
        stage = Stage.DONE;
        SAMPLE.stop();
        var ownedServer = server;
        server = null;
        try {
            restore(client, closing);
        } catch (RuntimeException failure) {
            LOG.error("Could not restore tester settings", failure);
        }
        String message = "";
        if (report == null) report = new BenchmarkReport("Измерения ещё не начались.");
        try {
            Path result = report.save(client.gameDirectory.toPath(), status, WARMUP, MEASURE, SMOKE);
            message = result.toAbsolutePath().toString();
            LOG.info("{} — FPS report saved to {}", status, message);
        } catch (IOException | RuntimeException failure) {
            LOG.error("Failed to write FPS report", failure);
            message = "Не удалось сохранить файл. Подробности в latest.log";
        }
        if (closing || client.level != null && (ownedServer == null || client.getSingleplayerServer() != ownedServer)) return;
        var ownedWorld = client.level;
        String notice = message;
        // schedule always queues; execute would run inline inside END_CLIENT_TICK.
        client.schedule(() -> {
            if (client.level != ownedWorld || client.getSingleplayerServer() != ownedServer) return;
            if (ownedServer != null) {
                // Match vanilla's save-and-quit: signal logout before waiting for the server.
                if (ownedWorld != null) ownedWorld.disconnect(net.minecraft.client.multiplayer.ClientLevel.DEFAULT_QUIT_MESSAGE);
                client.disconnectWithSavingScreen();
            }
            if (SMOKE || Boolean.getBoolean("phaze.fps.autoExit")) client.stop();
            else client.gui.setScreen(new AlertScreen(() -> client.gui.setScreen(new TitleScreen()), Component.literal(status),
                    Component.literal(notice + "  Перед обычной игрой верните основную JAR Phaze и перезапустите Minecraft.")));
        });
    }

    private void restore(Minecraft client, boolean closing) {
        if (savedPauseOnLostFocus != null) client.options.pauseOnLostFocus = savedPauseOnLostFocus;
        if (enteredFullscreen) {
            restoringFullscreen = true;
            client.getWindow().setFullscreen(false);
            LOG.info("Restoring windowed mode");
        }
        client.updateTitle();
        if (profile == null) return;
        unlimited = false;
        client.invalidateSurfaceConfiguration();
        client.getFramerateLimitTracker().setFramerateLimit(client.options.framerateLimit().get());
        if (client.gui.hud.isHidden() != hidden) client.gui.hud.toggle();
        client.options.setCameraType(perspective);
        if (!closing && !ConfigManager.getInstance().loadConfig(profile)) LOG.warn("Could not restore temporary profile");
    }
}
