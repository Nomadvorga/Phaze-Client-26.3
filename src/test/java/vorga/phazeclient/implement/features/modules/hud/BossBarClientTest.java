package vorga.phazeclient.implement.features.modules.hud;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import vorga.phazeclient.implement.hud.CustomHudRenderer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.renderer.RenderPipelines;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import org.joml.Matrix3x2f;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.system.hud.HudPixels;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.setting.Setting;
import vorga.phazeclient.api.system.hud.BossBarHudAccess;
import vorga.phazeclient.api.system.hud.ExordiumAnimationBridge;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.config.ConfigManager;
import vorga.phazeclient.implement.features.modules.client.Theme;
import vorga.phazeclient.implement.features.modules.other.Animations;
import vorga.phazeclient.implement.features.modules.other.NoRender;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.menu.MenuUiSettings;
import vorga.phazeclient.implement.menu.components.implement.settings.AbstractSettingComponent;
import vorga.phazeclient.implement.menu.components.implement.settings.ScaleSnapOverlay;
import vorga.phazeclient.implement.menu.components.implement.settings.ValueComponent;
import vorga.phazeclient.implement.menu.components.implement.window.WindowManager;
import vorga.phazeclient.implement.menu.components.implement.window.implement.settings.color.SettingColorPickerWindow;
import vorga.phazeclient.implement.menu.profile.MenuProfileManager;
import vorga.phazeclient.mixins.test.BossBarTestMixins;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/** Uses the real menu, mouse callbacks, server packets, vanilla renderer and optional Exordium runtime. */
public final class BossBarClientTest implements FabricClientGameTest {
    private static final BossBarHud MODULE = BossBarHud.getInstance();
    private static final int HUD_INDEX = 28;
    private static final int FILL = 0xFF35C975;
    private static final Identifier SENTINEL = Identifier.withDefaultNamespace("boss_bar/white_progress");
    private static final String LONG_NAME = "A long boss name: bold text, descenders gjpqy, and a vanilla shadow";
    private static int checks;

    @Override
    public void runTest(ClientGameTestContext context) {
        checks = 0;
        context.waitFor(client -> client.gui.overlay() == null);
        SavedState saved = context.computeOnClient(client -> {
            requireIsolatedRun(client);
            check(client.level == null, "fixture does not replace an existing world");
            return SavedState.capture(client);
        });
        boolean exordium = FabricLoader.getInstance().isModLoaded("exordium");
        System.out.println("Boss Bar runtime namespace: " + FabricLoader.getInstance().getMappingResolver().getCurrentRuntimeNamespace());
        TestSingleplayerContext world = null;
        try {
            context.runOnClient(client -> {
                Setting.setGlobalChangeListener(null);
                Module.setGlobalStateChangeListener(null);
                disableModules();
                client.options.pauseOnLostFocus = false;
                if (client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.options.guiScale().set(2);
                client.options.renderDistance().set(2);
                client.gui.toastManager().clear();
                if (client.getDebugOverlay().showDebugScreen()) client.debugEntries.toggleDebugOverlay();
            });
            context.getInput().resizeWindow(1280, 720);
            menuSettings(context);
            configurationFiles(context);
            context.runOnClient(client -> {
                disableModules();
                resetBossBar();
                client.gui.setScreen(null);
            });
            world = context.worldBuilder().adjustSettings(creator -> {
                creator.setName("Phaze Boss Bar integration" + (exordium ? " Exordium" : ""));
                creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                creator.setDifficulty(Difficulty.PEACEFUL);
                creator.setAllowCommands(true);
            }).create();
            world.getConnection().waitForChunksRender();
            context.waitFor(client -> client.player != null && client.gui.overlay() == null);
            addServerBars(world);
            context.waitFor(client -> bars(client).size() == 7);
            context.runOnClient(client -> check(bars(client).values().stream().allMatch(bar -> bar.getProgress() == 0.75F),
                    "the client received complete server-backed bars"));
            vanillaRendering(context);
            packetAndReload(context, world);
            foreignHooks(context);
            gameplayAndCache(context, exordium);
            if (exordium) cachedResourceReload(context);
            editor(context);
            performance(context, exordium);
            removeServerBars(world);
            context.waitFor(client -> bars(client).isEmpty());
            preview(context);
        } finally {
            try {
                context.getInput().releaseMouse(org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LEFT);
                context.runOnClient(client -> {
                    BossBarProbe.stop();
                    BossBarProbe.clearForeignHooks();
                    MODULE.setStateSilent(false);
                    MenuScreen.INSTANCE.closeModuleDetail();
                    WindowManager.INSTANCE.clear();
                    client.gui.setScreen(null);
                });
                if (world != null) world.close();
            } finally {
                context.getInput().resizeWindow(saved.width(), saved.height());
                context.runOnClient(client -> saved.restore(client));
            }
        }
        System.out.println("Boss Bar real-client integration PASSED: " + checks + " checks; Exordium=" + exordium);
    }

    private static void menuSettings(ClientGameTestContext context) {
        context.runOnClient(client -> {
            resetBossBar();
            Animations.getInstance().setStateSilent(true);
            ScaleSnapOverlay.hide();
            MenuScreen.INSTANCE.openGui();
            MenuScreen.INSTANCE.openModuleDetail(MODULE);
            MenuScreen.INSTANCE.animation.setDirectionAndFinish(vorga.phazeclient.api.system.animation.Direction.FORWARDS);
        });
        for (String language : List.of(Lang.EN, Lang.RU)) {
            context.runOnClient(client -> {
                Theme.getInstance().language.setSelected(language);
                Lang.setActive(language);
            });
            render(context, 6);
            context.runOnClient(client -> {
                var health = row(MODULE.renderHealth);
                var text = row(MODULE.renderText);
                var general = row(MODULE.mainSection);
                var color = row(MODULE.colorOptions);
                var mode = row(MODULE.colorMode);
                var picker = row(MODULE.fillColor);
                close(health.y, text.y, "health and text occupy the same rendered row");
                check(health.x < text.x && general.y < health.y && color.y > health.y,
                        "General and Color divide the actual two-column controls");
                close(mode.y, picker.y, "Custom selector and popup picker share a row");
                check(general.width > health.width && color.width == general.width, "section dividers are full width");
                check(MODULE.getDisplayDescription().equals(language.equals(Lang.RU)
                        ? "Настраиваемый боссбар" : "Customizable boss bar"), "the visible description is localized");
                check(MODULE.mainSection.getName().equals(language.equals(Lang.RU) ? "Общие" : "General"), "General label");
                check(MODULE.colorOptions.getName().equals(language.equals(Lang.RU) ? "Цвет" : "Color"), "Color label");
            });
            screenshot(context, "settings-" + language.toLowerCase(Locale.ROOT) + "-custom");
            double[] arrow = context.computeOnClient(client -> {
                var mode = row(MODULE.colorMode);
                return new double[]{mode.x + mode.width - 15, mode.y + mode.height / 2};
            });
            menuClick(context, arrow[0], arrow[1]);
            context.runOnClient(client -> check(MODULE.colorMode.isSelected("Rainbow"), "right arrow selects Rainbow"));
            render(context, 6);
            context.runOnClient(client -> {
                var mode = row(MODULE.colorMode);
                var speed = row(MODULE.rainbowSpeed);
                check(MODULE.rainbowSpeed.isVisible() && !MODULE.fillColor.isVisible(), "Rainbow swaps the picker for the speed slider");
                check(speed.y > mode.y && speed.width == mode.width, "Rainbow Speed appears below the full-width selector");
            });
            screenshot(context, "settings-" + language.toLowerCase(Locale.ROOT) + "-rainbow");
            ValueComponent speed = context.computeOnClient(client -> (ValueComponent) row(MODULE.rainbowSpeed));
            float start = (float) BossBarProbe.field(ValueComponent.class, "cachedSliderStartX", speed);
            float width = (float) BossBarProbe.field(ValueComponent.class, "cachedSliderWidth", speed);
            menuHover(context, start + width / 2, speed.y + speed.height / 2);
            context.getInput().holdMouse(org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LEFT);
            menuHover(context, start + width + 4, speed.y + speed.height / 2);
            context.runOnClient(client -> check(MODULE.rainbowSpeed.getValue() == 1, "real slider reaches the fast endpoint"));
            menuHover(context, start - 4, speed.y + speed.height / 2);
            context.runOnClient(client -> check(MODULE.rainbowSpeed.getValue() == 0.1F, "real slider reaches the slow endpoint"));
            context.getInput().releaseMouse(org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LEFT);
            context.runOnClient(client -> check(BossBarProbe.field(ScaleSnapOverlay.class, "valueText", null) == null,
                    "GUI sliders never show the large chat HUD scale readout"));
            double[] left = context.computeOnClient(client -> {
                var mode = row(MODULE.colorMode);
                float boxWidth = Math.min(118, Math.max(92, mode.width * 0.42F));
                return new double[]{mode.x + mode.width - boxWidth - 1, mode.y + mode.height / 2};
            });
            menuClick(context, left[0], left[1]);
            context.runOnClient(client -> check(MODULE.colorMode.isSelected("Custom"), "left arrow returns to Custom"));
            render(context, 5);
            double[] pickerPoint = context.computeOnClient(client -> {
                var picker = row(MODULE.fillColor);
                return new double[]{picker.x + picker.width - 16, picker.y + picker.height / 2};
            });
            menuClick(context, pickerPoint[0], pickerPoint[1]);
            SettingColorPickerWindow picker = context.computeOnClient(client -> WindowManager.INSTANCE.getWindows().stream()
                    .filter(window -> window instanceof SettingColorPickerWindow p && p.getSetting() == MODULE.fillColor)
                    .map(window -> (SettingColorPickerWindow) window).findFirst().orElseThrow());
            context.runOnClient(client -> picker.getScaleAnimation().setDirectionAndFinish(vorga.phazeclient.api.system.animation.Direction.FORWARDS));
            screenshot(context, "settings-" + language.toLowerCase(Locale.ROOT) + "-picker");
            int old = context.computeOnClient(client -> MODULE.fillColor.getColor());
            menuClick(context, picker.x + 88, picker.y + 38);
            context.runOnClient(client -> check(MODULE.fillColor.getColor() != old && MODULE.fillColor.getColor() >>> 24 == 255,
                    "the existing popup edits opaque fill color through its real mouse callback"));
            context.runOnClient(client -> {
                WindowManager.INSTANCE.clear();
                MODULE.fillColor.reset();
                MODULE.rainbowSpeed.reset();
            });
        }
        context.runOnClient(client -> {
            MenuScreen.INSTANCE.closeModuleDetail();
            client.gui.setScreen(null);
            Theme.getInstance().language.setSelected(Lang.EN);
            Lang.setActive(Lang.EN);
        });
        System.out.println("Boss Bar GENERAL/COLOR, Russian labels, arrows, slider and popup PASSED");
    }

    private static void configurationFiles(ClientGameTestContext context) {
        context.runOnClient(client -> {
            var configs = ConfigManager.getInstance();
            var profiles = MenuProfileManager.getInstance();
            Path profileDir = (Path) invoke(profiles, "profilesDirectory");
            check(profileDir.toAbsolutePath().normalize().startsWith(client.gameDirectory.toPath().toAbsolutePath().normalize()),
                    "profile I/O is confined to this runner");
            String suffix = Long.toUnsignedString(System.nanoTime());
            for (boolean profile : new boolean[]{false, true}) {
                String name = "boss_bar_legacy_" + suffix + (profile ? "_profile" : "_config");
                JsonObject data = new JsonObject();
                JsonObject settings = profile ? data : new JsonObject();
                if (!profile) data.add("settings", settings);
                data.addProperty("enabled", true);
                data.addProperty(profile ? "bind" : "key", 48);
                settings.addProperty("Scale", 1.5F);
                settings.addProperty("Y Offset", 25);
                settings.addProperty("Hide Bossbar", true);
                JsonObject modules = new JsonObject();
                modules.add("bossbar_tweaker", data);
                JsonObject root = new JsonObject();
                root.add("modules", modules);
                Path file = profile ? profileDir.resolve(name + ".profile") : configs.getConfigFile(name).toPath();
                writeJson(file, root);
                loadFile(profile, name);
                close(MODULE.getHudScale(), 1.5F, "real legacy size migration");
                close(MODULE.getHudX(), client.getWindow().getScreenWidth() / 2.0F - 91 * 1.5F * (float) client.getWindow().getGuiScale(),
                        "real legacy centered position migration");
                close(MODULE.getHudY(), 43 * (float) client.getWindow().getGuiScale(), "real legacy Y Offset migration");
                check(MODULE.isEnabled() && MODULE.getKey() == 48 && !MODULE.renderHealth.isValue() && !MODULE.renderText.isValue(),
                        "legacy visibility, module state and bind survive actual loading");
                check(readJson(file).equals(root), "loading does not rewrite the legacy file");

                MODULE.setHudPositionRatio(0.12F, 0.23F);
                MODULE.setHudScale(8);
                MODULE.renderHealth.setValue(true);
                MODULE.renderText.setValue(true);
                MODULE.colorMode.setSelected("Rainbow");
                MODULE.rainbowSpeed.setValue(1);
                MODULE.fillColor.setColor(FILL);
                String current = name + "_new";
                if (profile) invoke(profiles, "saveProfile", new Class<?>[]{String.class}, current);
                else configs.saveConfig(current);
                Path currentFile = profile ? profileDir.resolve(current + ".profile") : configs.getConfigFile(current).toPath();
                JsonObject written = readJson(currentFile).getAsJsonObject("modules").getAsJsonObject("bossbar_tweaker");
                check(written.get("hud_scale").getAsFloat() == 3 && !written.get("hud_auto_position").getAsBoolean(),
                        "new files store native-relative scale and manual positioning");
                JsonObject writtenSettings = profile ? written : written.getAsJsonObject("settings");
                check(!writtenSettings.has("Scale") && !writtenSettings.has("Y Offset") && !writtenSettings.has("Hide Bossbar"),
                        "new files contain no obsolete Bossbar Tweaker controls");
                resetBossBar();
                loadFile(profile, current);
                check(MODULE.getHudScale() == 3 && MODULE.renderHealth.isValue() && MODULE.renderText.isValue()
                        && MODULE.colorMode.isSelected("Rainbow") && MODULE.rainbowSpeed.getValue() == 1
                        && MODULE.fillColor.getColor() == FILL, "all new settings survive real file round-trip");
                close(MODULE.getHudXRatio(), 0.12F, "X ratio round-trip");
                close(MODULE.getHudYRatio(), 0.23F, "Y ratio round-trip");

                resetBossBar();
                MODULE.setStateSilent(false);
                String automatic = name + "_auto";
                if (profile) invoke(profiles, "saveProfile", new Class<?>[]{String.class}, automatic);
                else configs.saveConfig(automatic);
                MODULE.setHudPositionRatio(0.4F, 0.4F);
                loadFile(profile, automatic);
                check(!MODULE.isEnabled() && MODULE.isHudPositionAutomatic(), "never-enabled module retains automatic positioning after loading");
                MODULE.setStateSilent(true);
                ((BossBarHudAccess) client.gui.hud.getBossOverlay()).phaze$updateLayout();
                close(MODULE.getHudX(), (client.getWindow().getGuiScaledWidth() / 2 - 91) * (float) client.getWindow().getGuiScale(),
                        "first enable centers a previously saved untouched bar");
                check(MODULE.isHudPositionAutomatic(), "resolving the initial position does not mark it as a manual drag");
            }
            resetBossBar();
            MODULE.setStateSilent(false);
            String exported = configs.exportCurrentToString();
            check(decodeExport(exported).getAsJsonObject("modules").getAsJsonObject("bossbar_tweaker")
                    .get("hud_auto_position").getAsBoolean(), "portable config export preserves automatic positioning too");
        });
        System.out.println("Boss Bar legacy/new .Phaze and .profile disk loading, saving and export PASSED");
    }

    private static void addServerBars(TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            for (int i = 0; i < 7; i++) {
                Component name = i == 5 ? Component.literal(LONG_NAME).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                        : Component.literal("Server Boss " + (i + 1));
                var bar = server.getCustomBossEvents().create(net.minecraft.util.RandomSource.create(), Identifier.fromNamespaceAndPath("phaze", "boss_test_" + i), name);
                bar.setColor(BossEvent.BossBarColor.values()[i]);
                bar.setOverlay(BossEvent.BossBarOverlay.values()[i % BossEvent.BossBarOverlay.values().length]);
                bar.setMax(100);
                bar.setValue(75);
                bar.addPlayer(player);
            }
        });
    }

    private static void vanillaRendering(ClientGameTestContext context) {
        context.runOnClient(client -> {
            MODULE.setStateSilent(false);
            client.gui.setScreen(new RenderFixture());
        });
        Path vanilla = screenshot(context, "vanilla-live-bars");
        int visible = context.computeOnClient(BossBarClientTest::visibleRows);
        context.runOnClient(client -> {
            check(BossBarProbe.renders == 1 && BossBarProbe.foreignRenders == 1 && BossBarProbe.textDraws == visible,
                    "disabled module still executes the original renderer and foreign hooks");
            resetBossBar();
            check(MODULE.renderText.isValue(), "Render Text is enabled by default");
            MODULE.setHudPosition(40, 70, client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight());
            MODULE.setStateSilent(false);
            boolean[] savedAutomatic = {false};
            Module.setGlobalStateChangeListener(module -> {
                if (module == MODULE && module.isEnabled()) savedAutomatic[0] = MODULE.isHudPositionAutomatic();
            });
            try {
                MODULE.setState(true);
            } finally {
                Module.setGlobalStateChangeListener(null);
            }
            check(MODULE.isHudPositionAutomatic(), "enabling returns a previously moved Boss Bar to its vanilla anchor");
            check(savedAutomatic[0], "the enabled state is saved after restoring the vanilla anchor");
            MODULE.fillColor.setColor(FILL);
        });
        Path custom = screenshot(context, "custom-live-bars");
        context.runOnClient(client -> {
            verifyTint(true, visible);
            int longest = bars(client).values().stream().limit(visible).mapToInt(bar -> client.font.width(bar.getName())).max().orElse(0);
            check(MODULE.getBaseWidth() >= longest + 1 && MODULE.getBaseHeight() == (visible - 1) * 19 + 14,
                    "editor bounds include long formatted names, their shadow and all visible rows");
            check(BossBarProbe.foreignRenders == 1 && BossBarProbe.foreignProgress == visible, "enabled module retains both foreign hook chains");
        });
        compareUnchangedPixels(context, vanilla, custom, visible);
        for (boolean health : new boolean[]{true, false}) {
            for (boolean text : new boolean[]{true, false}) {
                context.runOnClient(client -> {
                    MODULE.renderHealth.setValue(health);
                    MODULE.renderText.setValue(text);
                });
                screenshot(context, "visibility-health-" + health + "-text-" + text);
                context.runOnClient(client -> {
                    check(BossBarProbe.textDraws == (text ? visible : 0), "Render Text gates real vanilla name draws");
                    long backgrounds = BossBarProbe.quads.stream().filter(BossBarProbe.Quad::background).count();
                    check((backgrounds > 0) == health, "Render Health gates background and progress together");
                    check(BossBarProbe.foreignRenders == 1, "hiding visual elements does not cancel the top-level foreign renderer");
                    if (!text) check(BossBarProbe.widthReads == 0, "hidden names incur no text-width work");
                });
            }
        }
        for (int guiScale : new int[]{1, 2, 3}) {
            context.runOnClient(client -> client.options.guiScale().set(guiScale));
            context.getInput().resizeWindow(1280, 720);
            context.runOnClient(client -> {
                resetBossBar();
                MODULE.setHudPosition(40, 70, client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight());
                MODULE.setStateSilent(false);
                MODULE.setState(true);
            });
            render(context, 2);
            context.runOnClient(client -> {
                var background = BossBarProbe.quads.stream().filter(BossBarProbe.Quad::background).findFirst().orElseThrow();
                close(background.x1(), client.getWindow().getGuiScaledWidth() / 2 - 91,
                        "enabling centers the bar exactly like vanilla at GUI scale " + guiScale);
                close(background.y1(), 12, "enabling keeps the vanilla top offset at GUI scale " + guiScale);
                check(MODULE.renderText.isValue(), "default names remain visible at GUI scale " + guiScale);
                MODULE.setHudPosition(40, 70, client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight());
                MODULE.setState(true);
                check(!MODULE.isHudPositionAutomatic(), "already enabled state does not override manual dragging");
            });
            for (float scale : new float[]{0.5F, 1, 2, 3}) {
                context.runOnClient(client -> {
                    MODULE.renderHealth.setValue(true);
                    MODULE.renderText.setValue(false);
                    MODULE.setHudScale(scale);
                    MODULE.setHudPosition(40, 40, client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight());
                });
                render(context, 2);
                context.runOnClient(client -> {
                    var background = BossBarProbe.quads.stream().filter(BossBarProbe.Quad::background)
                            .filter(quad -> !quad.texture().getPath().contains("notched")).findFirst().orElseThrow();
                    close(background.x2() - background.x1(), 182 * scale, "render width is exactly native 182px times the requested scale");
                    close(background.y2() - background.y1(), 5 * scale, "render height is native-relative too");
                    close(background.x1() * (float) client.getWindow().getGuiScale(), MODULE.getHudX(), "draw position matches the editor's physical X");
                    close(background.y1() * (float) client.getWindow().getGuiScale(), MODULE.getHudY(), "draw position matches the editor's physical Y");
                    close(MODULE.getRenderHudScale(), scale * (float) client.getWindow().getGuiScale(), "GUI and HUD scale are independent");
                });
                if (guiScale == 2 && (scale == 0.5F || scale == 3)) screenshot(context, "native-scale-" + scale);
            }
        }
        context.runOnClient(client -> {
            client.options.guiScale().set(2);
            resetBossBar();
            MODULE.renderText.setValue(true);
            MODULE.fillColor.setColor(FILL);
        });
        context.getInput().resizeWindow(1280, 720);
        System.out.println("Boss Bar real vanilla passes, colors, long names, visibility and 0.5-3x at GUI scales 1/2/3 PASSED");
    }

    private static void packetAndReload(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            var bar = server.getCustomBossEvents().get(Identifier.fromNamespaceAndPath("phaze", "boss_test_0"));
            bar.setName(Component.literal(LONG_NAME + " - renamed by server").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
            bar.setValue(50);
            bar.setOverlay(BossEvent.BossBarOverlay.NOTCHED_20);
        });
        context.waitFor(client -> bars(client).values().stream().anyMatch(bar -> bar.getName().getString().endsWith("renamed by server")));
        context.waitFor(client -> bars(client).values().stream().anyMatch(bar -> bar.getProgress() == 0.5F));
        render(context, 3);
        context.runOnClient(client -> {
            int longest = bars(client).values().stream().limit(visibleRows(client)).mapToInt(bar -> client.font.width(bar.getName())).max().orElse(0);
            check(MODULE.getBaseWidth() >= longest + 1, "server rename invalidates the cached layout");
            var draw = new GuiGraphicsExtractor(client, new net.minecraft.client.renderer.state.gui.GuiRenderState(), 0, 0);
            MODULE.invalidateNameWidths();
            BossBarProbe.startWidths();
            client.gui.hud.getBossOverlay().extractRenderState(draw);
            int first = BossBarProbe.widthReads;
            BossBarProbe.startWidths();
            client.gui.hud.getBossOverlay().extractRenderState(draw);
            check(first == visibleRows(client) && BossBarProbe.widthReads == 0,
                    "unchanged names are measured once, not every rendered frame: first=" + first + ", second=" + BossBarProbe.widthReads);
            check(BossBarProbe.images == 0 && BossBarProbe.uploads == 0 && BossBarProbe.registrations == 0,
                    "normal draw does not create, upload or register textures");
            BossBarProbe.stop();
        });
        var reload = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> reload.isDone() && client.gui.overlay() == null);
        check(!reload.isCompletedExceptionally(), "real resource reload succeeds with live bars");
        screenshot(context, "after-resource-reload");
        context.runOnClient(client -> verifyTint(true, visibleRows(client)));
        System.out.println("Boss Bar real server update, width cache and resource reload PASSED");
    }

    private static void foreignHooks(ClientGameTestContext context) {
        context.runOnClient(client -> {
            MODULE.setHudScale(1.3F);
            MODULE.setHudPosition(90, 70, client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight());
            for (int mode = 0; mode < 5; mode++) {
                BossBarProbe.clearForeignHooks();
                BossBarProbe.cancelRender = mode == 0;
                BossBarProbe.failRender = mode == 1;
                BossBarProbe.cancelProgress = mode == 2;
                BossBarProbe.failProgress = mode == 3;
                BossBarProbe.replaceProgress = mode == 4;
                var draw = new GuiGraphicsExtractor(client, new net.minecraft.client.renderer.state.gui.GuiRenderState(), 0, 0);
                draw.pose().translate(7.25F, 11.5F);
                Matrix3x2f before = new Matrix3x2f(draw.pose());
                float[] previous = PhazeGfx.getShaderColor().clone();
                PhazeGfx.setShaderColor(.5F, .6F, .75F, 1);
                boolean thrown = false;
                BossBarProbe.start();
                try {
                    client.gui.hud.getBossOverlay().extractRenderState(draw);
                } catch (BossBarProbe.ForeignRenderException expected) {
                    thrown = true;
                } finally {
                    check(draw.pose().equals(before, 0.00001F),
                            "foreign cancellation/exception leaves the caller's complete matrix stack intact: " + mode);
                    check(java.util.Arrays.equals(PhazeGfx.getShaderColor(), new float[]{.5F, .6F, .75F, 1}), "foreign cancellation/exception restores the caller's tint: " + mode);
                    PhazeGfx.setShaderColor(previous[0], previous[1], previous[2], previous[3]);
                }
                check(thrown == (mode == 1 || mode == 3), "foreign exceptions propagate unchanged");
                check(BossBarProbe.foreignRenders == 1, "foreign top-level injection was really reached");
                if (mode == 2) check(BossBarProbe.quads.stream().noneMatch(BossBarProbe.Quad::progress), "foreign cancellation suppresses progress only");
                if (mode == 4) check(BossBarProbe.quads.stream().anyMatch(quad -> quad.texture().equals(BossBarProbe.FOREIGN_TEXTURE)),
                        "a foreign replacement sprite survives the neutral-texture hook");
                BossBarProbe.stop();
            }
            BossBarProbe.clearForeignHooks();
            resetBossBar();
        });
        System.out.println("Boss Bar foreign cancellation, exceptions, replacement textures, matrix and tint restoration PASSED");
    }

    private static void gameplayAndCache(ClientGameTestContext context, boolean exordium) {
        context.runOnClient(client -> {
            client.gui.setScreen(null);
            MODULE.fillColor.setColor(FILL);
        });
        render(context, 24);
        context.runOnClient(client -> {
            BossBarProbe.start();
            render(client, 120);
            if (exordium) {
                check(BossBarProbe.bufferCalls == 120 && BossBarProbe.renders <= 1 && BossBarProbe.cachedDraws >= 119,
                        "real Exordium serves unchanged Custom from its cache: renders=" + BossBarProbe.renders + ", cached=" + BossBarProbe.cachedDraws);
                check(!(boolean) BossBarProbe.field(ExordiumAnimationBridge.class, "reflectionFailed", null), "Exordium bridge reflection succeeded");
            } else {
                check(BossBarProbe.renders == 120 && BossBarProbe.foreignRenders == 120, "the real gameplay layer retains the vanilla renderer every frame");
            }
            BossBarProbe.stop();
            MODULE.fillColor.setColor(0xFFEEAA33);
            BossBarProbe.start();
            render(client, 1);
            check(!exordium || BossBarProbe.captures == 1, "Custom picker change immediately invalidates the real Exordium capture");
            BossBarProbe.stop();
            MODULE.colorMode.setSelected("Rainbow");
            MODULE.rainbowSpeed.setValue(1);
            BossBarProbe.start();
            long started = System.nanoTime();
            render(client, 240);
            long elapsed = System.nanoTime() - started;
            if (exordium) check(BossBarProbe.captures <= 2 + (long) Math.ceil(elapsed * 60.0 / 1_000_000_000),
                    "real Rainbow captures remain within the 60 FPS budget: " + BossBarProbe.captures);
            check(BossBarProbe.quads.stream().filter(BossBarProbe.Quad::progress).map(BossBarProbe.Quad::color).distinct().count() > 1,
                    "real Rainbow changes vertex colors across display frames");
            check(BossBarProbe.images == 0 && BossBarProbe.uploads == 0 && BossBarProbe.registrations == 0,
                    "Rainbow reuses the existing texture resources");
            BossBarProbe.stop();
            NoRender.getInstance().setStateSilent(true);
            NoRender.getInstance().particleTypes.selected("Boss Bar");
            BossBarProbe.start();
            render(client, 3);
            check(BossBarProbe.renders == 0, "NoRender suppresses the actual vanilla/Exordium boss-bar layer");
            if (exordium) {
                var map = (Map<?, ?>) BossBarProbe.field(ExordiumAnimationBridge.class, "COMPONENT_BY_BUFFER", null);
                Object buffer = map.entrySet().stream().filter(entry -> ExordiumAnimationBridge.BOSS_BAR.equals(entry.getValue()))
                        .map(Map.Entry::getKey).findFirst().orElseThrow();
                check(ExordiumAnimationBridge.deferBufferedComponent(buffer), "NoRender also suppresses a previously cached boss-bar texture");
            }
            BossBarProbe.stop();
            NoRender.getInstance().setStateSilent(false);
            if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
            BossBarProbe.start();
            render(client, 3);
            check(BossBarProbe.renders == 0, "F1 suppresses live boss bars too");
            BossBarProbe.stop();
            if (client.gui.hud.isHidden()) client.gui.hud.toggle();
            resetBossBar();
        });
        screenshot(context, exordium ? "exordium-live-custom" : "gameplay-live-custom");
        System.out.println("Boss Bar real gameplay, NoRender, F1 and " + (exordium ? "Exordium Custom/Rainbow cache" : "vanilla path") + " PASSED");
    }

    private static void cachedResourceReload(ClientGameTestContext context) {
        context.runOnClient(client -> {
            MODULE.renderText.setValue(true);
            MODULE.fillColor.setColor(FILL);
        });
        render(context, 24);
        context.runOnClient(client -> {
            BossBarProbe.start();
            render(client, 120);
            check(BossBarProbe.bufferCalls == 120 && BossBarProbe.captures <= 1 && BossBarProbe.cachedDraws >= 119,
                    "resource reload starts with a warmed, unchanged Exordium Custom cache");
            BossBarProbe.stop();
        });
        var reload = context.computeOnClient(client -> {
            BossBarProbe.start();
            return client.reloadResourcePacks();
        });
        context.waitFor(client -> reload.isDone() && client.gui.overlay() == null);
        check(!reload.isCompletedExceptionally(), "resource reload succeeds with an already-cached Exordium Custom bar");
        render(context, 4);
        context.runOnClient(client -> {
            check(BossBarProbe.captures >= 1 && BossBarProbe.renders >= 1,
                    "resource reload refreshes the real Exordium boss-bar capture without changing a setting");
            check(BossBarProbe.quads.stream().filter(BossBarProbe.Quad::progress).anyMatch(quad -> quad.color() == FILL),
                    "the refreshed Exordium capture retains Custom progress tint");
            check(BossBarProbe.textDraws >= visibleRows(client), "the refreshed cache redraws the live vanilla names");
            check(!(boolean) BossBarProbe.field(ExordiumAnimationBridge.class, "reflectionFailed", null),
                    "the Exordium bridge remains usable after resource reload");
            BossBarProbe.stop();
        });
        screenshot(context, "exordium-custom-after-warmed-reload");
        context.runOnClient(client -> {
            BossBarProbe.start();
            render(client, 120);
            check(BossBarProbe.captures <= 1 && BossBarProbe.cachedDraws >= 119,
                    "unchanged Custom returns to stable Exordium cache reuse after reload");
            BossBarProbe.stop();
            resetBossBar();
        });
        System.out.println("Boss Bar warmed Exordium Custom cache, real resource reload and stable cache reuse PASSED");
    }

    private static void editor(ClientGameTestContext context) {
        try (var mouse = new NativeMouseInput()) {
            context.getInput().resizeWindow(1600, 900);
            context.runOnClient(client -> {
                resetBossBar();
                MODULE.setHudPosition(80, 80, 1600, 900);
                Animations.getInstance().setStateSilent(true);
                client.gui.setScreen(new ChatScreen("", false));
            });
            render(context, 5);
            screenshot(context, "editor-live-bars");
            context.getInput().setCursorPos(110, 100);
            render(context, 2);
            context.getInput().holdMouse(org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LEFT);
            context.runOnClient(client -> {
                check(((BossBarTestMixins.MouseState) client.mouseHandler).phazeTest$getActiveButton().button() == org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LEFT,
                        "Fabric delivered the synthetic mouse callback");
                check(!KeyCodes.isMouseDown(0),
                        "Fabric's callback does not alter native SDL button state");
            });
            mouse.hold(context);
            render(context, 2);
            context.runOnClient(client -> check(interaction("RECT_DRAGGING"), "native chat mouse press begins the shared Boss Bar drag"));
            context.getInput().setCursorPos(240, 250);
            render(context, 3);
            context.runOnClient(client -> {
                close(MODULE.getHudX(), 210, "drag preserves pointer X offset");
                close(MODULE.getHudY(), 230, "drag preserves pointer Y offset");
                check(!MODULE.isHudPositionAutomatic(), "a real drag switches to saved manual positioning");
                check(KeyCodes.isMouseDown(0) && !interaction("RECT_RESIZING"), "only one editor interaction owns the button");
            });
            screenshot(context, "editor-drag-white-frame");
            mouse.release(context);
            render(context, 2);
            context.runOnClient(client -> {
                check(!interaction("RECT_DRAGGING"), "release ends the drag");
                // Keep the fixed-pointer resize fixture at the native 182-pixel bar width.
                MODULE.renderText.setValue(false);
                MODULE.setHudPosition(80, 80, 1600, 900);
            });
            render(context, 2);
            double[] corner = context.computeOnClient(client -> new double[]{MODULE.getHudX() + MODULE.getBaseWidth() * MODULE.getRenderHudScale(),
                    MODULE.getHudY() + MODULE.getBaseHeight() * MODULE.getRenderHudScale()});
            context.getInput().setCursorPos(corner[0], corner[1]);
            render(context, 2);
            mouse.hold(context);
            render(context, 2);
            context.runOnClient(client -> {
                check(interaction("RECT_RESIZING"), "the actual bottom-right corner starts shared resizing");
                check(KeyCodes.isMouseDown(0) && !interaction("RECT_DRAGGING"), "only one editor interaction owns the button");
            });
            context.getInput().setCursorPos(1550, 860);
            render(context, 3);
            context.runOnClient(client -> {
                close(MODULE.getHudScale(), 3, "real corner drag reaches the common 3x maximum");
                check("x3.00".equals(BossBarProbe.field(ScaleSnapOverlay.class, "valueText", null)), "large chat readout shows the actual native-relative scale");
            });
            screenshot(context, "editor-resize-3x");
            context.runOnClient(client -> {
                check(KeyCodes.isMouseDown(0),
                        "native mouse stays held across the resize screenshot; focused=" + client.isWindowActive());
                check(interaction("RECT_RESIZING"), "shared resizing remains active across the screenshot");
            });
            context.getInput().setCursorPos(50, 50);
            render(context, 3);
            context.runOnClient(client -> close(MODULE.getHudScale(), 0.5F,
                    "real corner drag reaches the 0.5x minimum; native="
                            + KeyCodes.isMouseDown(0)
                            + ", resizing=" + interaction("RECT_RESIZING")
                            + ", pointer=" + client.mouseHandler.xpos() + "," + client.mouseHandler.ypos()
                            + ", focused=" + client.isWindowActive()));
            screenshot(context, "editor-resize-half");
            mouse.release(context);
            render(context, 2);
            context.runOnClient(client -> check(!interaction("RECT_RESIZING"), "release ends resizing"));
            for (boolean disable : new boolean[]{true, false}) {
                context.runOnClient(client -> {
                    MODULE.setStateSilent(true);
                    MODULE.setHudScale(1);
                    MODULE.setHudPosition(80, 80, 1600, 900);
                    client.gui.setScreen(new ChatScreen("", false));
                });
                context.getInput().setCursorPos(110, 100);
                render(context, 2);
                mouse.hold(context);
                render(context, 2);
                context.runOnClient(client -> {
                    check(interaction("RECT_DRAGGING"), "drag is live before interruption");
                    if (disable) MODULE.setStateSilent(false);
                    else client.gui.setScreen(null);
                });
                render(context, 2);
                context.runOnClient(client -> check(!interaction("RECT_DRAGGING") && !interaction("RECT_RESIZING"),
                        "disable/exit chat clears both interaction guards"));
                mouse.release(context);
            }
        }
        context.runOnClient(client -> {
            resetBossBar();
            Animations.getInstance().setStateSilent(false);
            client.gui.setScreen(null);
        });
        context.getInput().resizeWindow(1280, 720);
        System.out.println("Boss Bar shared white editor, drag/release, corner resize 0.5-3x and interrupted interaction PASSED");
    }

    private static void performance(ClientGameTestContext context, boolean exordium) {
        context.runOnClient(client -> {
            resetBossBar();
            MODULE.renderText.setValue(true);
            MODULE.fillColor.setColor(0xFFFFFFFF);
            client.gui.setScreen(null);
            render(client, 100);
            List<Double> vanilla = new ArrayList<>(), custom = new ArrayList<>(), rainbow = new ArrayList<>();
            List<Double> vanillaBoss = new ArrayList<>(), customBoss = new ArrayList<>(), rainbowBoss = new ArrayList<>();
            for (int round = 0; round < 12; round++) {
                for (int pass = 0; pass < 3; pass++) {
                    int mode = (round + (round % 2 == 0 ? pass : 2 - pass)) % 3;
                    MODULE.setStateSilent(mode != 0);
                    MODULE.colorMode.setSelected(mode == 2 ? "Rainbow" : "Custom");
                    render(client, 8);
                    double[] result = measureFrames(client, 60);
                    (mode == 0 ? vanilla : mode == 1 ? custom : rainbow).add(result[0]);
                    (mode == 0 ? vanillaBoss : mode == 1 ? customBoss : rainbowBoss).add(result[1]);
                }
            }
            double base = median(vanilla), current = median(custom), animated = median(rainbow);
            System.out.printf(Locale.ROOT, "Boss Bar performance%s: synchronized full-frame median vanilla=%.3f ms, Custom=%.3f ms, Rainbow=%.3f ms; boss renderer vanilla=%.3f us, Custom=%.3f us, Rainbow=%.3f us%n",
                    exordium ? " + Exordium" : "", base, current, animated, median(vanillaBoss) * 1000, median(customBoss) * 1000, median(rainbowBoss) * 1000);
            // Alternate samples, synchronize the GPU, and allow normal renderer/OS noise rather than promising identical nanoseconds.
            check(current <= base * 1.05 + 0.05, "Custom has no measurable full-frame regression against the identical vanilla scene");
            check(animated <= base * 1.10 + 0.10, "Rainbow remains close to vanilla full-frame cost");
            resetBossBar();
        });
    }

    private static double[] measureFrames(Minecraft client, int frames) {
        HudPixels.awaitGpu();
        BossBarProbe.renders = 0;
        BossBarProbe.renderNanos = 0;
        BossBarProbe.timing = true;
        long started = System.nanoTime();
        try {
            for (int frame = 0; frame < frames; frame++) {
                client.renderFrame(true);
                HudPixels.awaitGpu();
            }
        } finally {
            BossBarProbe.timing = false;
        }
        return new double[]{(System.nanoTime() - started) / (frames * 1_000_000.0),
                BossBarProbe.renderNanos / (frames * 1_000_000.0)};
    }

    private static void removeServerBars(TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            for (var bar : List.copyOf(server.getCustomBossEvents().getEvents())) {
                bar.removeAllPlayers();
                server.getCustomBossEvents().remove(bar);
            }
        });
    }

    private static void preview(ClientGameTestContext context) {
        context.runOnClient(client -> {
            resetBossBar();
            MODULE.setHudPosition(80, 80, client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight());
            MODULE.renderText.setValue(true);
            client.gui.setScreen(new ChatScreen("", false));
            BossBarProbe.start();
            render(client, 3);
            check(bars(client).isEmpty() && !MODULE.hasLiveBars(), "preview never inserts a fake server event into the live map");
            check(BossBarProbe.foreignProgress > 0 && BossBarProbe.quads.stream().anyMatch(BossBarProbe.Quad::progress),
                    "empty-map editor preview still reaches vanilla progress and foreign hooks");
            check(java.util.Arrays.equals(PhazeGfx.getShaderColor(), new float[]{1, 1, 1, 1}), "preview leaves subsequent GUI vertex tint untouched");
            BossBarProbe.stop();
            var access = (BossBarHudAccess) client.gui.hud.getBossOverlay();
            var draw = new GuiGraphicsExtractor(client, new net.minecraft.client.renderer.state.gui.GuiRenderState(), 0, 0);
            MODULE.invalidateNameWidths();
            BossBarProbe.startWidths();
            access.phaze$updateLayout();
            access.phaze$renderPreview(PhazeGraphics.of(draw));
            int first = BossBarProbe.widthReads;
            BossBarProbe.startWidths();
            access.phaze$updateLayout();
            access.phaze$renderPreview(PhazeGraphics.of(draw));
            check(first == 1 && BossBarProbe.widthReads == 0, "preview name width is cached across frames too");
            MODULE.renderText.setValue(false);
            MODULE.invalidateNameWidths();
            BossBarProbe.startWidths();
            access.phaze$updateLayout();
            access.phaze$renderPreview(PhazeGraphics.of(draw));
            check(BossBarProbe.widthReads == 0, "hidden preview text is never measured");
            BossBarProbe.stop();
            MODULE.renderText.setValue(true);
        });
        screenshot(context, "editor-empty-preview");
        context.runOnClient(client -> {
            client.gui.setScreen(null);
            BossBarProbe.start();
            render(client, 2);
            check(BossBarProbe.quads.stream().noneMatch(BossBarProbe.Quad::progress), "preview appears only in chat, never ordinary gameplay");
            BossBarProbe.stop();
        });
        System.out.println("Boss Bar empty-map vanilla preview and chat-only visibility PASSED");
    }

    private static void verifyTint(boolean text, int visible) {
        check(BossBarProbe.renders == 1 && BossBarProbe.textDraws == (text ? visible : 0), "one real vanilla render with the expected name draws");
        for (var quad : BossBarProbe.quads) {
            if (!quad.inBossRender()) {
                check(quad.color() == 0xFFFFFFFF, "later GUI sentinel is not tinted");
            } else if (quad.progress()) {
                check(quad.color() == MODULE.getActiveFillColor(), "only progress vertices receive the selected fill color");
                if (!quad.texture().getPath().contains("notched")) check(quad.texture().equals(SENTINEL), "base progress uses the neutral white vanilla sprite");
            } else if (quad.background()) {
                check(quad.color() == 0xFFFFFFFF, "background vertices retain their original white multiplier");
            }
        }
        check(BossBarProbe.quads.stream().anyMatch(BossBarProbe.Quad::progress), "real progress quads were observed, not just settings");
        check(java.util.Arrays.equals(PhazeGfx.getShaderColor(), new float[]{1, 1, 1, 1}), "tint is restored after the complete vanilla render");
    }

    private static void compareUnchangedPixels(ClientGameTestContext context, Path vanilla, Path custom, int rows) {
        int gui = context.computeOnClient(client -> (int) client.getWindow().getGuiScale());
        try (var inA = Files.newInputStream(vanilla); var inB = Files.newInputStream(custom);
             NativeImage first = NativeImage.read(inA); NativeImage second = NativeImage.read(inB)) {
            int left = first.getWidth() / 2 - 91 * gui;
            int changedFill = 0;
            for (int row = 0; row < rows; row++) {
                for (int y = (3 + row * 19) * gui; y < (11 + row * 19) * gui; y++) {
                    for (int x = 0; x < first.getWidth(); x++) {
                        check(first.getPixel(x, y) == second.getPixel(x, y), "custom fill leaves actual name pixels and shadows unchanged");
                    }
                }
                for (int y = (12 + row * 19) * gui; y < (17 + row * 19) * gui; y++) {
                    for (int x = left + 160 * gui; x < left + 180 * gui; x++) {
                        check(first.getPixel(x, y) == second.getPixel(x, y), "custom fill leaves unfilled background/notch pixels unchanged");
                    }
                    for (int x = left + 10 * gui; x < left + 100 * gui; x++) {
                        if (first.getPixel(x, y) != second.getPixel(x, y)) changedFill++;
                    }
                }
            }
            check(changedFill > 500, "custom fill really changed framebuffer pixels");
            for (int y = first.getHeight() - 60; y < first.getHeight() - 20; y++) {
                for (int x = 0; x < 420; x++) {
                    check(first.getPixel(x, y) == second.getPixel(x, y), "later GUI sprite/text sentinel is pixel-identical");
                }
            }
        } catch (IOException e) {
            throw new AssertionError("Could not compare real boss-bar framebuffer pixels", e);
        }
    }

    private static void requireIsolatedRun(Minecraft client) {
        try {
            Path run = client.gameDirectory.toPath().toRealPath();
            check(System.getProperty("fabric.client.gametest") != null && run.getParent().getFileName().equals(Path.of("build")),
                    "Boss Bar integration requires an isolated build/ runner");
            check(ConfigManager.getInstance().getConfigsDir().toPath().toRealPath().startsWith(run), "all config writes stay inside the runner");
        } catch (IOException e) {
            throw new AssertionError("Could not verify test isolation", e);
        }
    }

    private static void resetBossBar() {
        MODULE.settings().forEach(Setting::reset);
        MODULE.resetHudTransform();
        MODULE.invalidateNameWidths();
        MODULE.setStateSilent(true);
    }

    private static void disableModules() {
        for (Module module : Main.getInstance().getModuleProvider().getModules()) module.setStateSilent(false);
    }

    private static Map<UUID, LerpingBossEvent> bars(Minecraft client) {
        return ((BossBarTestMixins.Bars) client.gui.hud.getBossOverlay()).phazeTest$getBars();
    }

    private static int visibleRows(Minecraft client) {
        return Math.min(bars(client).size(), Math.max(1, (client.getWindow().getGuiScaledHeight() / 3 - 12 + 18) / 19));
    }

    private static boolean interaction(String field) {
        return ((boolean[]) BossBarProbe.field(CustomHudRenderer.class, field, null))[HUD_INDEX];
    }

    private static AbstractSettingComponent row(Setting setting) {
        return MenuScreen.INSTANCE.getModuleDetailComponent().getSettingComponents().stream()
                .filter(component -> component.getSetting() == setting).findFirst().orElseThrow();
    }

    private static void menuClick(ClientGameTestContext context, double x, double y) {
        menuHover(context, x, y);
        context.getInput().pressMouse(org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LEFT);
        render(context, 3);
    }

    private static void menuHover(ClientGameTestContext context, double x, double y) {
        double[] point = context.computeOnClient(client -> {
            var menu = MenuScreen.INSTANCE;
            double scale = menu.getOverlayRenderScale() * client.getWindow().getGuiScale();
            double guiScale = MenuUiSettings.getInstance().getGuiScale();
            double centerX = menu.x + menu.width / 2, centerY = menu.y + menu.height / 2;
            return new double[]{(centerX + (x - centerX) * guiScale) * scale,
                    (centerY + (y - centerY) * guiScale) * scale};
        });
        context.getInput().setCursorPos(point[0], point[1]);
        render(context, 3);
    }

    private static Path screenshot(ClientGameTestContext context, String name) {
        context.waitTicks(5);
        render(context, 4);
        Path screenshot = context.takeScreenshot("boss-bar-" + name);
        System.out.println("Boss Bar screenshot: " + screenshot);
        return screenshot;
    }

    private static void render(ClientGameTestContext context, int frames) { context.runOnClient(client -> render(client, frames)); }

    private static void render(Minecraft client, int frames) {
        for (int frame = 0; frame < frames; frame++) client.renderFrame(true);
    }

    private static double median(List<Double> values) {
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).toArray();
        Arrays.sort(sorted);
        return (sorted[(sorted.length - 1) / 2] + sorted[sorted.length / 2]) / 2;
    }

    private static void loadFile(boolean profile, String name) {
        if (profile) check((boolean) invoke(MenuProfileManager.getInstance(), "loadProfile", new Class<?>[]{String.class}, name), "actual profile loader succeeds");
        else ConfigManager.getInstance().loadConfig(name);
    }

    private static void writeJson(Path path, JsonObject json) {
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, json.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) { throw new AssertionError("Could not write isolated fixture " + path, e); }
    }

    private static JsonObject readJson(Path path) {
        try { return JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject(); }
        catch (IOException e) { throw new AssertionError("Could not read isolated fixture " + path, e); }
    }

    private static JsonObject decodeExport(String value) {
        check(value != null && value.startsWith("PHAZE1:"), "config export has the expected portable format");
        try (var gzip = new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(value.substring(7))))) {
            return JsonParser.parseString(new String(gzip.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) { throw new AssertionError("Could not decode exported configuration", e); }
    }

    private static Object invoke(Object target, String name) { return invoke(target, name, new Class<?>[0]); }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... arguments) {
        try {
            var method = target.getClass().getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(target, arguments);
        } catch (InvocationTargetException e) {
            throw new AssertionError("Real method failed: " + name, e.getCause());
        } catch (ReflectiveOperationException e) { throw new AssertionError("Could not invoke " + name, e); }
    }

    private static void setField(Object target, String name, Object value) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) { throw new AssertionError("Could not restore " + name, e); }
    }

    private static void close(float actual, float expected, String message) { check(Math.abs(actual - expected) < 0.002F, message + ": " + actual + " != " + expected); }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private record SavedState(JsonObject config, Object activeFile, String activeName, String language, Screen screen,
                              int width, int height, int guiScale, int viewDistance, boolean hudHidden, boolean pause,
                              Consumer<Setting> settings, Consumer<Module> modules) {
        @SuppressWarnings("unchecked")
        static SavedState capture(Minecraft client) {
            var configs = ConfigManager.getInstance();
            return new SavedState((JsonObject) invoke(configs, "buildCurrentConfigJson"), BossBarProbe.field(ConfigManager.class, "currentConfig", configs),
                    configs.getCurrentConfigName(), Lang.getActive(), client.gui.screen(), client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight(),
                    client.options.guiScale().get(), client.options.renderDistance().get(), client.gui.hud.isHidden(), client.options.pauseOnLostFocus,
                    (Consumer<Setting>) BossBarProbe.field(Setting.class, "globalChangeListener", null),
                    (Consumer<Module>) BossBarProbe.field(Module.class, "globalStateChangeListener", null));
        }

        void restore(Minecraft client) {
            try {
                var configs = ConfigManager.getInstance();
                invoke(configs, "applyInCodeDefaults");
                invoke(configs, "applyConfigJson", new Class<?>[]{JsonObject.class}, config);
                setField(configs, "currentConfig", activeFile);
                configs.setCurrentConfigName(activeName);
                Lang.setActive(language);
                client.options.guiScale().set(guiScale);
                client.options.renderDistance().set(viewDistance);
                if (client.gui.hud.isHidden() != hudHidden) client.gui.hud.toggle();
                client.options.pauseOnLostFocus = pause;
                client.gui.setScreen(screen);
            } finally {
                Setting.setGlobalChangeListener(settings);
                Module.setGlobalStateChangeListener(modules);
            }
        }
    }

    private static final class RenderFixture extends Screen {
        RenderFixture() { super(Component.literal("Vanilla Boss Bar framebuffer reference")); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            context.nextStratum();
            context.fill(0, 0, width, height, 0xFF242424);
            context.nextStratum();
            BossBarProbe.start();
            minecraft.gui.hud.getBossOverlay().extractRenderState(context);
            context.blitSprite(RenderPipelines.GUI_TEXTURED, SENTINEL, 182, 5, 0, 0, 12, height - 28, 182, 5);
            context.text(font, "GUI sentinel", 12, height - 16, 0xFFFFFFFF);
            context.nextStratum();
            BossBarProbe.stop();
        }

        @Override
        public boolean isPauseScreen() { return false; }

        @Override
        public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {}
    }
}
