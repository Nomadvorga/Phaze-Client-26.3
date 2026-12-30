package vorga.phazeclient.implement.menu;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.CameraType;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.Difficulty;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.system.animation.Direction;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.implement.cosmetics.CosmeticsCatalog;
import vorga.phazeclient.implement.cosmetics.CosmeticsRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticsState;
import vorga.phazeclient.implement.features.modules.client.Settings;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import vorga.phazeclient.implement.menu.components.implement.other.CosmeticsViewComponent;

public final class CosmeticsPageClientTest implements FabricClientGameTest {
    private static int checks;
    private static void setHudHidden(net.minecraft.client.Minecraft client, boolean hidden) {
        if (client.gui.hud.isHidden() != hidden) client.gui.hud.toggle();
    }
    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(client -> {
            Path run = client.gameDirectory.toPath().toAbsolutePath().normalize();
            check(System.getProperty("fabric.client.gametest") != null && run.getParent() != null
                    && run.getParent().getFileName().equals(Path.of("build")),
                    "cosmetics checks use an isolated build directory");
        });
        Saved saved = context.computeOnClient(client -> new Saved(Settings.getInstance().language.getSelected(),
                Settings.getInstance().menuTheme.getSelected(), MenuUiSettings.getInstance().getGuiScale(),
                client.getWindow().getWidth(), client.getWindow().getHeight(), client.options.getCameraType(),
                client.options.enableVsync().get(), client.options.framerateLimit().get(),
                CosmeticsState.getInstance().getSelectedWing(), CosmeticsState.getInstance().getSelectedHat(),
                CosmeticsState.getInstance().isWingEquipped(), CosmeticsState.getInstance().isHatEquipped()));
        try (var world = context.worldBuilder().adjustSettings(creator -> {
            creator.setName("Phaze Cosmetics Page Test");
            creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            creator.setDifficulty(Difficulty.PEACEFUL);
        }).create()) {
            context.waitFor(client -> client.player != null && client.level != null);
            context.runOnClient(client -> {
                Settings.getInstance().language.setSelected(Lang.EN);
                Settings.getInstance().menuTheme.setSelected("Blue");
                MenuUiSettings.getInstance().setGuiScale(1.0F);
                check(CosmeticsState.getInstance().getCatalog().stream().map(CosmeticsState.CosmeticEntry::name).sorted().toList()
                                .equals(CosmeticsCatalog.entries().stream().map(CosmeticsCatalog.Definition::id).sorted().toList()),
                        "catalog contains the curated Blockbench cosmetics");
                check(CosmeticsState.getInstance().getCatalog().stream()
                                .allMatch(entry -> entry.file().getFileName().toString().endsWith(".bbmodel")),
                        "catalog contains only Blockbench models");
                MenuScreen.INSTANCE.openGui();
                MenuScreen.INSTANCE.animation.setDirectionAndFinish(Direction.FORWARDS);
                MenuScreen.INSTANCE.openCosmeticsView();
            });
            if ("catalog-close".equals(System.getProperty("phaze.cosmetics.capture"))) {
                checkCatalogClose(context);
                return;
            }
            if ("trails".equals(System.getProperty("phaze.cosmetics.capture"))) {
                resize(context, 1280, 720);
                benchmarkOnPlayer(context);
                return;
            }
            boolean pastelFit = "pastel-fit".equals(System.getProperty("phaze.cosmetics.capture"));
            boolean owlFit = "owl-fit".equals(System.getProperty("phaze.cosmetics.capture"));
            if (owlFit || pastelFit || "glass-fit".equals(System.getProperty("phaze.cosmetics.capture"))) {
                resize(context, 1280, 720);
                context.runOnClient(client -> {
                    MenuScreen.INSTANCE.closeCosmeticsView();
                    MenuScreen.INSTANCE.onClose();
                    client.gui.setScreen(null);
                    client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                    setHudHidden(client, true);
                    client.options.fov().set(30);
                    client.player.setXRot(0);
                    client.player.setYRot(0);
                    var state = CosmeticsState.getInstance();
                    for (var entry : state.getCatalog()) if (state.isEquipped(entry.name())) state.setEquipped(entry.name(), false);
                });
                context.waitTicks(30);
                if (owlFit) {
                    context.runOnClient(client -> {
                        var state = CosmeticsState.getInstance();
                        state.setSelected("shoulder_owl_pet");
                        state.setEquipped("shoulder_owl_pet", true);
                        client.player.setYHeadRot(0);
                        client.player.setYBodyRot(0);
                    });
                    for (int pose = 0; pose < 4; pose++) {
                        context.waitTicks(12);
                        worldScreenshot(context, "owl-fit-front-" + pose);
                    }
                    context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
                    context.waitTicks(5);
                    worldScreenshot(context, "owl-fit-back");
                    return;
                }
                if (pastelFit) {
                    capturePastelFit(context);
                    return;
                }
                for (String id : List.of("baseline", "golden_monocle_chain", "brass_diving_helmet", "pineapple_pixel_sunglasses")) {
                    if (!id.equals("baseline")) context.runOnClient(client -> {
                        var state = CosmeticsState.getInstance();
                        state.setSelected(id);
                        state.setEquipped(id, true);
                        check(state.isEquipped(id), "glass capture equipped " + id);
                    });
                    context.waitTicks(12);
                    worldScreenshot(context, "glass-fit-" + id);
                }
                context.runOnClient(client -> {
                    var state = CosmeticsState.getInstance();
                    state.setEquipped("pineapple_pixel_sunglasses", false);
                    state.setEquipped("iridescent_soap_bubbles_trail", true);
                    client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    client.options.keyUp.setDown(true);
                });
                try {
                    context.waitTicks(20);
                    worldScreenshot(context, "glass-fit-bubbles");
                } finally {
                    context.runOnClient(client -> client.options.keyUp.setDown(false));
                }
                context.waitTicks(25);
                worldScreenshot(context, "glass-fit-back");
                context.runOnClient(client -> {
                    var stamps = (java.util.Deque<?>) rendererField("TRAIL_STAMPS");
                    check(stamps.isEmpty(), "expired bubbles clear before overlap capture");
                    try {
                        var ctor = Class.forName(CosmeticsRenderer.class.getPackageName() + ".CosmeticTrail$TrailStamp").getDeclaredConstructors()[0];
                        ctor.setAccessible(true);
                        double now = (double) rendererField("companionTime");
                        for (int i = 0; i < 6; i++) {
                            var pos = client.player.position().add((i % 3 - 1) * .12, 1.32 + i / 3 * .13, -.48);
                            ((java.util.Deque<Object>) stamps).add(ctor.newInstance(pos, 0F, now, i));
                        }
                    } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
                });
                context.waitTicks(2);
                worldScreenshot(context, "glass-fit-overlap");
                return;
            }
            if ("red-dragon-fit".equals(System.getProperty("phaze.cosmetics.capture"))) {
                captureRedDragonFit(context);
                return;
            }
            if (List.of("spectrum-fit", "seasons-fit").contains(System.getProperty("phaze.cosmetics.capture", ""))) {
                captureSeasonalFit(context);
                return;
            }
            context.waitTicks(40);
            context.runOnClient(client -> {
                check((float) read(page(), "previewYaw") == -35.0F && (float) read(page(), "previewPitch") == 18.0F,
                        "fitting room starts in the requested elevated three-quarter pose");
                check(((vorga.phazeclient.api.system.animation.Animation) read(page(), "sortAnimation")).getMs() == 250,
                        "the complete sort popup uses the requested 0.25 second transition");
            });
            if (!"before".equals(System.getProperty("phaze.cosmetics.capture"))) {
                context.runOnClient(client -> check((boolean) call(playerFrame(), "isOpen"),
                        "small fitting room uses the player snapshot cache"));
            }
            System.out.println("Cosmetics page screenshot: " + context.takeScreenshot("cosmetics-" + System.getProperty("phaze.cosmetics.capture", "redesign") + "-en"));
            if (!"before".equals(System.getProperty("phaze.cosmetics.capture"))) {
                exerciseInteractions(context);
                screenshot(context, "cosmetics-redesign-cached-preview");
                long revision = context.computeOnClient(client -> (long) call(playerFrame(), "revision"));
                float originalYaw = context.computeOnClient(client -> (float) read(page(), "previewYaw"));
                context.runOnClient(client -> write(page(), "previewYaw", originalYaw + 1));
                context.waitTicks(3);
                screenshot(context, "cosmetics-redesign-live-preview");
                context.runOnClient(client -> {
                    check((long) call(playerFrame(), "revision") > revision, "player pose invalidates the session cache");
                    write(page(), "previewYaw", originalYaw);
                });
                context.runOnClient(client -> Settings.getInstance().language.setSelected(Lang.RU));
                context.waitTicks(5);
                screenshot(context, "cosmetics-redesign-ru-854");
                resize(context, 720, 480);
                context.runOnClient(client -> check((int) call(layout(), "columns") == 2,
                        "minimum window uses two readable catalog columns"));
                screenshot(context, "cosmetics-redesign-ru-minimum");
                resize(context, 1280, 720);
                screenshot(context, "cosmetics-redesign-ru-1280");
                resize(context, 1920, 1080);
                context.runOnClient(client -> {
                    Settings.getInstance().language.setSelected(Lang.EN);
                    MenuUiSettings.getInstance().setGuiScale(1.5F);
                });
                context.waitTicks(5);
                checkActionToggle(context);
                screenshot(context, "cosmetics-redesign-en-scale-1.5");
                context.runOnClient(client -> {
                    MenuUiSettings.getInstance().setGuiScale(0.9F);
                    Settings.getInstance().menuTheme.setSelected("Snow");
                });
                context.waitTicks(10);
                screenshot(context, "cosmetics-redesign-snow-scale-0.9");
                context.runOnClient(client -> {
                    Settings.getInstance().menuTheme.setSelected("Blue");
                    MenuUiSettings.getInstance().setGuiScale(1.0F);
                });
                var reload = context.computeOnClient(client -> client.reloadResourcePacks());
                context.waitFor(client -> reload.isDone() && client.gui.overlay() == null);
                reload.join();
                context.waitTicks(10);
                context.runOnClient(client -> check((boolean) call(playerFrame(), "isOpen"),
                        "player cache recovers after resource reload"));
                screenshot(context, "cosmetics-redesign-after-reload");
                context.runOnClient(client -> {
                    MenuScreen.INSTANCE.closeCosmeticsView();
                    MenuScreen.INSTANCE.openCosmeticsView();
                });
                context.waitTicks(10);
                screenshot(context, "cosmetics-redesign-reopened");
                if (Boolean.getBoolean("phaze.cosmetics.performance")) resize(context, saved.width(), saved.height());
                else resize(context, 1280, 720);
                benchmarkOnPlayer(context);
            }
        } finally {
            resize(context, saved.width(), saved.height());
            context.runOnClient(client -> {
                MenuScreen.INSTANCE.closeCosmeticsView();
                Settings.getInstance().language.setSelected(saved.language());
                Settings.getInstance().menuTheme.setSelected(saved.theme());
                MenuUiSettings.getInstance().setGuiScale(saved.scale());
                client.options.setCameraType(saved.perspective());
                client.options.enableVsync().set(saved.vsync());
                client.options.framerateLimit().set(saved.maxFps());
                client.getFramerateLimitTracker().setFramerateLimit(saved.maxFps());
                CosmeticsState cosmetics = CosmeticsState.getInstance();
                cosmetics.setEquipped(cosmetics.getSelectedWing(), false);
                cosmetics.setEquipped(cosmetics.getSelectedHat(), false);
                cosmetics.setSelected(saved.selectedWing());
                cosmetics.setSelectedHat(saved.selectedHat());
                cosmetics.setEquipped(saved.selectedWing(), saved.wingEquipped());
                cosmetics.setEquipped(saved.selectedHat(), saved.hatEquipped());
            });
        }
        System.out.println("Cosmetics page client checks passed: " + checks);
    }

    private static void checkCatalogClose(ClientGameTestContext context) {
        resize(context, 1280, 720);
        context.runOnClient(client -> {
            client.options.enableVsync().set(false);
            client.options.framerateLimit().set(260);
            client.getFramerateLimitTracker().setFramerateLimit(10_000);
        });
        context.waitTicks(60);
        int openFps = averageFps(context);
        var animation = MenuScreen.INSTANCE.animation;
        int duration = animation.getMs();
        class Samples {
            int frames, missing, cards;
            long first, last;
        }
        var samples = new Samples();
        try {
            context.runOnClient(client -> {
                var cards = thumbnails().values().stream().filter(card -> (boolean) read(card, "populated")).toList();
                samples.cards = cards.size();
                check(cards.size() > 2, "warm catalog exceeds the per-frame capture budget");
                ScreenEvents.afterExtract(MenuScreen.INSTANCE).register((screen, draw, x, y, delta) -> {
                    if (!animation.isDirection(Direction.BACKWARDS) || animation.getOutputFloat() < 0.4F) return;
                    samples.last = System.nanoTime();
                    if (samples.frames++ == 0) samples.first = samples.last;
                    for (var card : cards) if (!(boolean) read(card, "populated")) {
                        samples.missing++;
                        break;
                    }
                });
                animation.setMs(2000).setDirectionAndFinish(Direction.FORWARDS).setDirection(Direction.BACKWARDS);
            });
            context.waitTicks(10);
            System.out.println("Catalog closing: " + context.takeScreenshot("catalog-close"));
            context.waitFor(client -> client.gui.screen() != MenuScreen.INSTANCE);
            System.out.printf(Locale.ROOT, "CATALOG_CLOSE open_fps=%d close_fps=%.1f cards=%d frames=%d missing_frames=%d%n",
                    openFps, (samples.frames - 1) * 1e9 / (samples.last - samples.first), samples.cards, samples.frames, samples.missing);
            check(samples.frames > 1 && samples.missing == 0, "cached catalog models stay visible throughout closing");
        } finally {
            context.runOnClient(client -> animation.setMs(duration));
        }
    }

    private static void captureSeasonalFit(ClientGameTestContext context) {
        resize(context, 1280, 720);
        List<String> previous = context.computeOnClient(client -> CosmeticsState.getInstance().getCatalog().stream()
                .filter(entry -> CosmeticsState.getInstance().isEquipped(entry.name()))
                .map(CosmeticsState.CosmeticEntry::name).toList());
        boolean hiddenHud = context.computeOnClient(client -> client.gui.hud.isHidden());
        try {
            context.runOnClient(client -> {
                CosmeticsState state = CosmeticsState.getInstance();
                for (var entry : state.getCatalog()) if (state.isEquipped(entry.name())) state.setEquipped(entry.name(), false);
                write(page(), "hideEquippedCosmetics", true);
                write(page(), "previewPitch", 8.0F);
            });
            List<String> ids = CosmeticsCatalog.entries().stream().map(CosmeticsCatalog.Definition::id).toList();
            check(ids.size() == 239, "all collections are installed");
            for (String id : ids) {
                context.runOnClient(client -> {
                    var entry = CosmeticsState.getInstance().resolveEntry(id);
                    write(page(), "previewSelection", id);
                    boolean back = switch (entry.type()) { case WING, BACK, TAIL, TRAIL -> true; default -> false; };
                    write(page(), "previewYaw", back ? 145.0F : -20.0F);
                    check(!Lang.t("cosmetics.name." + id).equals("cosmetics.name." + id), "localized name for " + id);
                });
                context.waitTicks(3);
                System.out.println("Catalog fit: " + context.takeScreenshot("seasons-fit-" + id));
            }
            context.runOnClient(client -> {
                Settings.getInstance().language.setSelected(Lang.RU);
                for (String id : ids) check(!Lang.t("cosmetics.name." + id).equals("cosmetics.name." + id), "Russian name for " + id);
                write(page(), "previewSelection", "jingle_bell_anklet_boots");
            });
            context.waitTicks(4);
            System.out.println("Russian UI: " + context.takeScreenshot("seasons-fit-russian-bell"));
            context.runOnClient(client -> {
                CosmeticsState state = CosmeticsState.getInstance();
                for (String id : List.of("snowflake_ice_crystal_wings", "aurora_borealis_halo", "fluffy_arctic_fox_tail",
                        "knit_frost_scarf", "cute_arctic_penguin_pet", "iridescent_soap_bubbles_trail", "polar_bear_fluffy_mittens",
                        "figure_ice_skates_boots", "quilted_puffer_winter_parka")) {
                    state.setSelected(id); state.setEquipped(id, true);
                    check(state.isEquipped(id), "winter set includes " + id);
                }
                MenuScreen.INSTANCE.closeCosmeticsView();
                MenuScreen.INSTANCE.onClose(); client.gui.setScreen(null);
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                setHudHidden(client, true);
                client.player.setYRot(0); client.player.setXRot(15);
            });
            context.waitTicks(15);
            context.runOnClient(client -> check(read(rendererField("LOCAL_PET"), "position") != null, "world hook placed the companion"));
            System.out.println("Winter set: " + context.takeScreenshot("seasons-fit-world-back"));
            context.runOnClient(client -> client.options.keyUp.setDown(true));
            context.waitTicks(16);
            context.runOnClient(client -> {
                check(!((java.util.Collection<?>) rendererField("TRAIL_STAMPS")).isEmpty(), "movement creates trail stamps");
                client.options.keyUp.setDown(false);
            });
            System.out.println("Walking: " + context.takeScreenshot("seasons-fit-world-moving"));
            context.waitTicks(25);
            context.runOnClient(client -> check(((java.util.Collection<?>) rendererField("TRAIL_STAMPS")).isEmpty(),
                    "trail disappears after standing still"));
            checkWorldMotion(context);
            context.runOnClient(client -> { client.options.setCameraType(CameraType.FIRST_PERSON); setHudHidden(client, false); });
            context.waitTicks(8);
            System.out.println("First person: " + context.takeScreenshot("seasons-fit-first-person"));
            Object originalTextures = context.computeOnClient(client -> {
                Object entry = client.getConnection().getPlayerInfo(client.player.getUUID());
                Object original = read(entry, "skinLookup");
                var textures = new net.minecraft.world.entity.player.PlayerSkin(
                        new net.minecraft.core.ClientAsset.ResourceTexture(net.minecraft.resources.Identifier.withDefaultNamespace("textures/entity/player/slim/alex.png")), null, null,
                        net.minecraft.world.entity.player.PlayerModelType.SLIM, false);
                write(entry, "skinLookup", (Supplier<net.minecraft.world.entity.player.PlayerSkin>) () -> textures);
                return original;
            });
            try {
                context.waitTicks(8);
                context.runOnClient(client -> check(client.player.getSkin().model()
                        == net.minecraft.world.entity.player.PlayerModelType.SLIM, "Alex uses slim arms"));
                System.out.println("Alex hands: " + context.takeScreenshot("seasons-fit-alex-first-person"));
                for (String gloves : List.of("wool_knitted_fingerless_gloves", "celestial_starlight_gauntlets")) {
                    context.runOnClient(client -> CosmeticsState.getInstance().setEquipped(gloves, true));
                    context.waitTicks(6);
                    System.out.println("Alex hands: " + context.takeScreenshot("alex-first-" + gloves));
                }
                context.runOnClient(client -> {
                    client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                    CosmeticsState state = CosmeticsState.getInstance();
                    state.setSelected("celestial_starlight_gauntlets"); state.setEquipped("celestial_starlight_gauntlets", true);
                    setHudHidden(client, true);
                });
                context.waitTicks(8);
                System.out.println("Alex fit: " + context.takeScreenshot("seasons-fit-alex-front"));
                for (var pair : List.of(List.of("polar_bear_fluffy_mittens", "wooden_sleigh_runner_boots"),
                        List.of("red_crab_claw_gauntlets", "buckled_leather_explorer_boots"),
                        List.of("crimson_vampire_coat"), List.of("leather_alchemist_apron_tunic"),
                        List.of("frozen_ice_lantern_backpack"), List.of("brass_telescope_backpack"))) {
                    context.runOnClient(client -> {
                        CosmeticsState state = CosmeticsState.getInstance();
                        for (var entry : state.getCatalog()) if (state.isEquipped(entry.name())) state.setEquipped(entry.name(), false);
                        for (String id : pair) state.setEquipped(id, true);
                        boolean pack = pair.getFirst().endsWith("backpack");
                        client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                        client.player.setXRot(pack ? -76 : -6);
                        client.options.keyShift.setDown(true);
                    });
                    context.waitTicks(8);
                    context.runOnClient(client -> check(client.player.isCrouching(), "Alex crouches with " + pair));
                    System.out.println("Alex crouch: " + context.takeScreenshot("alex-crouch-" + pair.getFirst()));
                }
            } finally {
                context.runOnClient(client -> client.options.keyShift.setDown(false));
                context.runOnClient(client -> write(client.getConnection().getPlayerInfo(client.player.getUUID()),
                        "skinLookup", originalTextures));
            }
            for (String id : List.of("snowflake_ice_crystal_wings", "peppermint_candy_cane_ribbon_wings", "icicle_mantle_wings",
                    "stained_glass_sunburst_wings", "astral_constellation_wings", "midnight_crow_feather_wings")) {
                context.runOnClient(client -> {
                    CosmeticsState state = CosmeticsState.getInstance();
                    for (var entry : state.getCatalog()) if (state.isEquipped(entry.name())) state.setEquipped(entry.name(), false);
                    state.setSelected(id); state.setEquipped(id, true);
                    client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    setHudHidden(client, true);
                    client.player.setYRot(0); client.player.setXRot(10);
                });
                context.waitTicks(8);
                System.out.println("Detailed wing fit: " + context.takeScreenshot("wing-fit-" + id));
                if (id.equals("astral_constellation_wings")) {
                    context.waitTicks(20);
                    System.out.println("Detailed wing motion: " + context.takeScreenshot("wing-fit-astral-next-pose"));
                }
            }
            for (String id : List.of("fluffy_arctic_fox_tail", "iridescent_mermaid_tail_fin", "glowing_blue_comet_tail", "emerald_peacock_fan_tail",
                    "orbiting_moon_phases_halo", "radiant_sunflower_halo", "aurora_borealis_halo", "daisy_flower_crown_halo")) {
                context.runOnClient(client -> {
                    CosmeticsState state = CosmeticsState.getInstance();
                    for (var entry : state.getCatalog()) if (state.isEquipped(entry.name())) state.setEquipped(entry.name(), false);
                    state.setSelected(id); state.setEquipped(id, true);
                });
                context.waitTicks(8);
                System.out.println("Unique cosmetic fit: " + context.takeScreenshot("unique-fit-" + id));
            }
            context.runOnClient(client -> check(((java.util.Set<?>) read(rendererField("MODELS"), "failed", true)).isEmpty(),
                    "every exercised model decoded and uploaded in the real client"));
            System.out.println("Seasonal client checks passed: " + checks);
        } finally {
            context.runOnClient(client -> {
                client.options.keyUp.setDown(false);
                setHudHidden(client, hiddenHud);
                CosmeticsState state = CosmeticsState.getInstance();
                for (var entry : state.getCatalog()) if (state.isEquipped(entry.name())) state.setEquipped(entry.name(), false);
                for (String id : previous) { state.setSelected(id); state.setEquipped(id, true); }
            });
        }
    }

    private static void checkWorldMotion(ClientGameTestContext context) {
        int[] rings = {0};
        SoundEventListener listener = (sound, set, range) -> {
            if (sound.getIdentifier().equals(SoundEvents.AMETHYST_BLOCK_CHIME.location())) rings[0]++;
        };
        context.runOnClient(client -> {
            client.getSoundManager().addListener(listener);
            CosmeticsState.getInstance().setEquipped("jingle_bell_anklet_boots", true);
            client.options.keyDown.setDown(true);
        });
        try {
            context.waitTicks(20);
            context.runOnClient(client -> {
                var stamps = (java.util.Deque<?>) rendererField("TRAIL_STAMPS");
                Vec3 origin = (Vec3) read(stamps.getLast(), "position");
                Vec3 last = (Vec3) rendererField("lastTrailPosition");
                check(Math.abs(origin.z - last.z - .18) < .01, "backward trail starts at the hip");
                check(stamps.size() >= 2 && stamps.size() <= 10, "sparse bubbles while walking");
                check(stamps.stream().map(stamp -> ((Vec3) read(stamp, "position")).x).distinct().count() > 1,
                        "bubbles vary across a straight stride");
                check(rings[0] > 0, "ankle bells sound on actual footsteps");
                CosmeticsState.getInstance().setEquipped("jingle_bell_anklet_boots", false);
                rings[0] = 0;
                client.options.keyDown.setDown(false);
                client.options.keyLeft.setDown(true);
            });
            context.waitTicks(20);
            context.runOnClient(client -> {
                var stamps = (java.util.Deque<?>) rendererField("TRAIL_STAMPS");
                Vec3 origin = (Vec3) read(stamps.getLast(), "position");
                Vec3 last = (Vec3) rendererField("lastTrailPosition");
                check(Math.abs(last.x - origin.x - .18) < .01, "strafing trail starts at the right hip");
                check(rings[0] == 0, "footsteps are free of chimes after removing the bells");
            });
        } finally {
            context.runOnClient(client -> {
                client.getSoundManager().removeListener(listener);
                client.options.keyDown.setDown(false);
                client.options.keyLeft.setDown(false);
                CosmeticsState.getInstance().setEquipped("figure_ice_skates_boots", true);
            });
        }
        context.waitTicks(30);
        Vec3 start = context.computeOnClient(client -> {
            client.player.setYRot(180);
            return (Vec3) read(rendererField("LOCAL_PET"), "position");
        });
        for (int tick = 0; tick < 18; tick++) {
            context.waitTicks(1);
            context.runOnClient(client -> {
                Vec3 pos = (Vec3) read(rendererField("LOCAL_PET"), "position");
                check(pos.subtract(client.player.position()).horizontalDistance() >= .94, "pet clears owner on a half-turn");
            });
        }
        context.runOnClient(client -> {
            Vec3 end = (Vec3) read(rendererField("LOCAL_PET"), "position");
            check(end.subtract(start).horizontalDistance() > 1.8, "pet reaches opposite side after a half-turn");
            client.player.setYRot(0);
            checkPetDiagonalsAndDescent();
        });
        context.waitTicks(20);
    }

    private static void checkPetDiagonalsAndDescent() {
        Object pet = rendererField("LOCAL_PET");
        Object savedPosition = read(pet, "position"), savedCenter = read(pet, "lastCenter");
        Vec3 center = new Vec3(10, 200, 15);
        Vec3 offset = new Vec3(.85F, .03, -.45F);
        Class<?>[] signature = {Vec3.class, Vec3.class, double.class, double.class};
        try {
            Vec3 position = center.add(offset);
            for (Vec3 velocity : List.of(new Vec3(4, 0, 4), new Vec3(-4, 0, 4), new Vec3(6, -52, 6), new Vec3(0, -32, 0))) {
                for (int i = 0; i < 60; i++) {
                    double dt = 1.0 / (i % 2 == 0 ? 30 : 144);
                    write(pet, "position", position);
                    write(pet, "lastCenter", center);
                    center = center.add(velocity.scale(dt));
                    Vec3 target = center.add(offset);
                    position = (Vec3) call(pet, "follow", signature, center, target, 1 - Math.exp(-dt * 6), dt);
                    check(position.distanceTo(target) < 1e-6, "pet keeps offset during diagonal movement and descent");
                }
            }
        } finally {
            write(pet, "position", savedPosition);
            write(pet, "lastCenter", savedCenter);
        }
    }

    private static Object rendererField(String name) {
        try {
            if (name.equals("companionTime")) return call(rendererField("COMPANION_CLOCK"), "seconds");
            if (name.equals("TRAIL_STAMPS") || name.equals("lastTrailPosition")) {
                Object trail = rendererField("LOCAL_TRAIL");
                Field member = trail.getClass().getDeclaredField(name.equals("TRAIL_STAMPS") ? "stamps" : "lastPosition");
                member.setAccessible(true);
                return member.get(trail);
            }
            Field field = CosmeticsRenderer.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(null);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static void resize(ClientGameTestContext context, int width, int height) {
        context.getInput().resizeWindow(width, height);
        context.waitFor(client -> client.getWindow().getWidth() == width && client.getWindow().getHeight() == height);
        context.waitTicks(5);
    }

    private static void screenshot(ClientGameTestContext context, String name) {
        context.runOnClient(client -> {
            checkLayout();
            checkCatalogOrder((boolean) read(page(), "sortDescending"));
        });
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(8);
        Path capture = context.takeScreenshot(name);
        System.out.println("Cosmetics page screenshot: " + capture);
        if (context.computeOnClient(client -> {
            String selection = (String) read(page(), "previewSelection");
            return !CosmeticsState.getInstance().isAvailable(selection) || CosmeticsState.getInstance().isEquipped(selection);
        })) return;
        double[] point = cursor(context, () -> {
            Object action = rect("action");
            return new double[]{number(action, "x") + 8, number(action, "centerY")};
        });
        int expected = 0xFF12351B;
        try {
            var image = ImageIO.read(capture.toFile());
            int actual = image.getRGB((int) Math.round(point[0]), (int) Math.round(point[1]));
            int error = Math.max(Math.abs((actual & 255) - (expected & 255)),
                    Math.max(Math.abs(((actual >> 8) & 255) - ((expected >> 8) & 255)),
                            Math.abs(((actual >> 16) & 255) - ((expected >> 16) & 255))));
            check(error <= 12, "rendered action matches pointer coordinates at this window and GUI scale: "
                    + name + " (actual=" + Integer.toHexString(actual) + ", expected=" + Integer.toHexString(expected) + ")");
        } catch (java.io.IOException failure) {
            throw new AssertionError("Cannot inspect native screenshot " + capture, failure);
        }
    }

    private static void exerciseInteractions(ClientGameTestContext context) {
        exerciseCatalogControls(context);
        clickCategory(context, "WINGS");
        exerciseSelection(context, 1);
        float yaw = context.computeOnClient(client -> (float) read(page(), "previewYaw"));
        float pitch = context.computeOnClient(client -> (float) read(page(), "previewPitch"));
        drag(context, () -> center(rect("playerViewport")), () -> {
            double[] point = center(rect("playerViewport"));
            point[0] += 16;
            point[1] += 12;
            return point;
        });
        context.runOnClient(client -> check(Math.abs((float) read(page(), "previewYaw") - yaw + 16 * 2.2F) < 4,
                "horizontal dragging uses the requested inverted direction"));
        context.runOnClient(client -> check(Math.abs((float) read(page(), "previewPitch") - pitch + 12 * 2.2F) < 4,
                "vertical dragging uses the inverted direction without a jump"));
        context.runOnClient(client -> check(!(boolean) read(page(), "draggingPreview"),
                "releasing the pointer ends the preview drag"));
        screenshot(context, "cosmetics-redesign-wings-rotated");
        for (int i = 0; i < 4; i++) {
            drag(context, () -> center(rect("playerViewport")), () -> {
                double[] point = center(rect("playerViewport"));
                point[1] += 48;
                return point;
            });
            int turns = i + 1;
            context.runOnClient(client -> {
                float expected = (pitch - 12 * 2.2F - turns * 48 * 2.2F) % 360;
                check(Math.abs((float) read(page(), "previewPitch") - expected) < 4,
                        "pitch continues past both poles and wraps through a full turn: " + turns
                                + " actual=" + read(page(), "previewPitch") + " expected=" + expected);
            });
            if (i == 0) screenshot(context, "cosmetics-redesign-upside-down");
        }
        context.runOnClient(client -> {
            write(page(), "previewYaw", yaw);
            write(page(), "previewPitch", pitch);
        });
        clickCategory(context, "HATS");
        exerciseSelection(context, 0);
        screenshot(context, "cosmetics-redesign-hats");
        java.util.Map<?, ?> idleBefore = context.computeOnClient(client ->
                java.util.Map.copyOf((java.util.Map<?, ?>) read(page(), "catalogPreviewCaptureTimes")));
        context.waitTicks(12);
        context.runOnClient(client -> {
            java.util.Map<?, ?> idleAfter = (java.util.Map<?, ?>) read(page(), "catalogPreviewCaptureTimes");
            check(idleBefore.entrySet().stream().anyMatch(entry -> idleAfter.get(entry.getKey()) instanceof Long next
                            && next > (long) entry.getValue()),
                    "visible mannequin poses keep refreshing while the pointer is idle");
        });
        double[] hover = cursor(context, () -> visibleCardPoint(0));
        context.getInput().setCursorPos(hover[0], hover[1]);
        context.waitTicks(5);
        System.out.println("Cosmetics page screenshot: " + context.takeScreenshot("cosmetics-redesign-card-hover"));
        double[] point = cursor(context, () -> center(rect("catalog")));
        context.getInput().setCursorPos(point[0], point[1]);
        context.getInput().scroll(0, -1);
        context.waitTicks(10);
        context.runOnClient(client -> check((double) read(page(), "catalogScroll") < 0,
                "wheel scroll reaches catalog items"));
        double[] scrollHandle = cursor(context, () -> {
            Object track = call(layout(), "catalogScrollTrack");
            return new double[]{number(track, "centerX"), number(track, "y") + 4};
        });
        context.getInput().setCursorPos(scrollHandle[0], scrollHandle[1]);
        context.waitTicks(1);
        context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(2);
        java.util.Map<?, ?> scrollBefore = context.computeOnClient(client -> {
            check((boolean) read(page(), "draggingCatalogScrollbar"), "native scrollbar press enters scrolling mode");
            return java.util.Map.copyOf((java.util.Map<?, ?>) read(page(), "catalogPreviewCaptureTimes"));
        });
        context.waitTicks(6);
        context.runOnClient(client -> {
            java.util.Map<?, ?> scrollAfter = (java.util.Map<?, ?>) read(page(), "catalogPreviewCaptureTimes");
            check(scrollBefore.entrySet().stream().anyMatch(entry -> scrollAfter.get(entry.getKey()) instanceof Long next
                            && next > (long) entry.getValue()),
                    "already cached cosmetic animations continue while the scrollbar is held");
        });
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        drag(context, () -> {
            Object track = call(layout(), "catalogScrollTrack");
            return new double[]{number(track, "centerX"), number(track, "y") + 4};
        }, () -> {
            Object track = call(layout(), "catalogScrollTrack");
            return new double[]{number(track, "centerX"), number(track, "bottom") - 4};
        });
        context.runOnClient(client -> {
            check((double) read(page(), "catalogScroll") < -100,
                    "dragging the catalog scrollbar reaches lower rows");
            check(!(boolean) read(page(), "draggingCatalogScrollbar"), "releasing ends the catalog scrollbar drag");
        });
        clickCategory(context, "HATS");
        point = cursor(context, () -> center(rect("catalog")));
        context.getInput().setCursorPos(point[0], point[1]);
        context.getInput().scroll(0, -1);
        context.waitTicks(10);
        click(context, () -> visibleCardPoint(1));
        String preview = context.computeOnClient(client -> (String) read(page(), "previewSelection"));
        click(context, () -> {
            Object card = card(0);
            return new double[]{number(card, "centerX"), number(rect("catalog"), "y") - 4};
        });
        context.runOnClient(client -> check(preview.equals(read(page(), "previewSelection")),
                "clipped part of a card cannot receive clicks above the catalog"));
        screenshot(context, "cosmetics-redesign-scrolled");
        clickCategory(context, "ACCESSORIES");
        exerciseSelection(context, 0);
        screenshot(context, "cosmetics-redesign-accessories");
        for (String category : List.of("HALOS", "BACK_WINGS", "PETS", "TAILS", "GLOVES", "HAND_EFFECTS", "BOOTS", "JACKETS", "AURAS", "TRAILS")) {
            clickCategory(context, category);
        }
        clickCategory(context, "ALL");
        selectCard(context, 0);
        exercisePreviewControls(context);
    }

    private static void exerciseCatalogControls(ClientGameTestContext context) {
        clickCategory(context, "ALL");
        exerciseCardEdges(context);
        List<String> before = context.computeOnClient(client -> equipment());
        click(context, () -> center(rect("search")));
        context.runOnClient(client -> {
            for (char character : "DRAGON".toCharArray()) {
                check(MenuScreen.INSTANCE.charTyped(new vorga.phazeclient.implement.menu.MenuChar(character, 0)), "focused search accepts typed characters");
            }
            check("DRAGON".equals(read(page(), "searchQuery")), "search stores the entered query");
            List<?> matches = (List<?>) call(page(), "allCatalogItems");
            check(!matches.isEmpty(), "case-insensitive search finds bundled dragon cosmetics");
            check(matches.stream().allMatch(item -> ((String) call(item, "label")).toLowerCase(Locale.ROOT).contains("dragon")
                            || ((String) call(item, "id")).toLowerCase(Locale.ROOT).contains("dragon")),
                    "search removes cosmetics whose name and id do not match");
        });
        context.runOnClient(client -> {
            for (int i = 0; i < "DRAGON".length(); i++) {
                check(MenuScreen.INSTANCE.keyPressed(new vorga.phazeclient.implement.menu.MenuKey(KeyCodes.KEY_BACKSPACE, 0, 0)), "focused search handles backspace");
            }
            check("".equals(read(page(), "searchQuery")), "backspace clears the typed search query");
            write(page(), "searchQuery", "no-cosmetic-matches-this-query");
            check(((List<?>) call(page(), "allCatalogItems")).isEmpty(), "unmatched search produces an empty catalog");
            write(page(), "searchQuery", "");
            check(((List<?>) call(page(), "allCatalogItems")).size() == CosmeticsCatalog.entries().size(), "clearing search restores the complete collection");
        });
        click(context, () -> center(rect("sort")));
        context.runOnClient(client -> check((boolean) read(page(), "sortOpen"), "sort button opens its choices"));
        context.waitTicks(6);
        context.runOnClient(client -> check(((vorga.phazeclient.api.system.animation.Animation)
                        read(page(), "sortAnimation")).isFinished(Direction.FORWARDS),
                "sort popup fully finishes its fade and slide within 0.3 seconds"));
        screenshot(context, "cosmetics-redesign-sort-menu");
        context.runOnClient(client -> {
            Object menu = call(layout(), "sortMenu");
            check(Math.abs(number(menu, "x") - number(rect("sort"), "x")) < 0.01,
                    "sort popup aligns with the left edge of the sort button");
        });
        chooseSort(context, true);
        List<String> descending = context.computeOnClient(client -> catalogIds());
        context.runOnClient(client -> {
            check((boolean) read(page(), "sortDescending"), "descending sort choice updates the direction");
            check(!(boolean) read(page(), "sortOpen"), "choosing a sort direction closes its menu");
            checkCatalogOrder(true);
        });
        click(context, () -> center(rect("sort")));
        chooseSort(context, false);
        context.runOnClient(client -> {
            check(!(boolean) read(page(), "sortDescending"), "ascending sort choice restores the direction");
            checkCatalogOrder(false);
            List<String> reversed = new ArrayList<>(catalogIds());
            java.util.Collections.reverse(reversed);
            check(reversed.equals(descending), "opposite sort directions reverse the complete catalog");
        });
        context.runOnClient(client -> check(before.equals(equipment()), "search and sort preserve the original equipment"));
    }

    private static void exerciseCardEdges(ClientGameTestContext context) {
        String previous = context.computeOnClient(client -> (String) read(page(), "previewSelection"));
        String id = context.computeOnClient(client -> catalogIds().getFirst());
        context.runOnClient(client -> write(page(), "previewSelection", CosmeticsState.NONE));
        click(context, () -> {
            Object bounds = card(0);
            return new double[]{number(bounds, "right") - 3, number(bounds, "bottom") - 3};
        });
        context.runOnClient(client -> check(id.equals(read(page(), "previewSelection")),
                "the bottom corner of the visible card receives its own click"));
        click(context, () -> {
            Object bounds = card(0);
            return new double[]{number(bounds, "centerX"), number(bounds, "bottom") + 3};
        });
        context.runOnClient(client -> check(id.equals(read(page(), "previewSelection")),
                "caption space below the card cannot toggle the selected cosmetic"));
        click(context, () -> {
            Object left = card(0), right = card(1);
            return new double[]{(number(left, "right") + number(right, "x")) / 2, number(left, "centerY")};
        });
        context.runOnClient(client -> {
            check(id.equals(read(page(), "previewSelection")),
                    "the gap between card columns cannot select either cosmetic");
            write(page(), "previewSelection", previous);
        });
    }

    private static void checkCatalogOrder(boolean descending) {
        List<?> items = (List<?>) call(page(), "allCatalogItems");
        Collator collator = Collator.getInstance(Lang.EN.equals(Lang.getActive()) ? Locale.ENGLISH : Locale.of("ru"));
        for (int i = 1; i < items.size(); i++) {
            int order = collator.compare(call(items.get(i - 1), "label"), call(items.get(i), "label"));
            check(descending ? order >= 0 : order <= 0, "catalog sorts displayed names in the chosen direction");
        }
    }

    private static List<String> catalogIds() {
        return ((List<?>) call(page(), "allCatalogItems")).stream().map(item -> (String) call(item, "id")).toList();
    }

    private static void chooseSort(ClientGameTestContext context, boolean descending) {
        click(context, () -> center(call(layout(), "sortOption", new Class<?>[]{int.class}, descending ? 1 : 0)));
    }

    private static void choosePreviewItem(ClientGameTestContext context) {
        int material = context.computeOnClient(client -> (int) read(page(), "selectedMaterial"));
        try {
            context.runOnClient(client -> {
                write(page(), "selectedMaterial", 0);
                call(MenuScreen.INSTANCE, "invalidateFrame");
            });
            context.waitTicks(6);
            checkItemHover(context, "itemTypeRect", 0, "tool");
        } finally {
            context.runOnClient(client -> {
                write(page(), "selectedMaterial", material);
                call(MenuScreen.INSTANCE, "invalidateFrame");
            });
        }
        click(context, () -> center(call(layout(), "itemTypeRect", new Class<?>[]{int.class}, 0)));
        context.runOnClient(client -> check((boolean) read(page(), "materialPickerOpen"),
                "choosing an item type expands its material choices"));
        context.waitTicks(6);
        checkItemHover(context, "materialRect", 0, "material");
        click(context, () -> center(call(layout(), "materialRect", new Class<?>[]{int.class}, 2)));
        context.runOnClient(client -> check(((ItemStack) read(page(), "selectedPreviewItem")).is(Items.IRON_SWORD),
                "item material choice puts the selected sword in the preview hand"));
        screenshot(context, "cosmetics-redesign-item-picker");
        context.runOnClient(client -> check(MenuScreen.INSTANCE.keyPressed(new vorga.phazeclient.implement.menu.MenuKey(KeyCodes.KEY_ESCAPE, 0, 0)),
                "Escape reaches the open item picker"));
        context.runOnClient(client -> check(!(boolean) read(page(), "itemPickerOpen"),
                "Escape collapses the preview item picker"));
        context.waitTicks(6);
    }

    private static void checkItemHover(ClientGameTestContext context, String rectMethod, int index, String name) {
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(5);
        Path idle = context.takeScreenshot("cosmetics-picker-" + name + "-muted");
        double[] point = cursor(context, () -> center(call(layout(), rectMethod, new Class<?>[]{int.class}, index)));
        context.getInput().setCursorPos(point[0], point[1]);
        context.waitTicks(5);
        Path hover = context.takeScreenshot("cosmetics-picker-" + name + "-hover");
        System.out.println("Cosmetics page screenshot: " + idle);
        System.out.println("Cosmetics page screenshot: " + hover);
        double[] topLeft = cursor(context, () -> {
            Object slot = call(layout(), rectMethod, new Class<?>[]{int.class}, index);
            return new double[]{number(slot, "x") + 2, number(slot, "y") + 2};
        });
        double[] bottomRight = cursor(context, () -> {
            Object slot = call(layout(), rectMethod, new Class<?>[]{int.class}, index);
            return new double[]{number(slot, "right") - 2, number(slot, "bottom") - 2};
        });
        try {
            var idleImage = ImageIO.read(idle.toFile());
            var hoverImage = ImageIO.read(hover.toFile());
            int idlePeak = 0, hoverPeak = 0;
            int idleChroma = 0, hoverChroma = 0;
            for (int py = (int) Math.ceil(topLeft[1]); py < (int) bottomRight[1]; py++) {
                for (int px = (int) Math.ceil(topLeft[0]); px < (int) bottomRight[0]; px++) {
                    int idleRgb = idleImage.getRGB(px, py), hoverRgb = hoverImage.getRGB(px, py);
                    idlePeak = Math.max(idlePeak, Math.max((idleRgb >> 16) & 255,
                            Math.max((idleRgb >> 8) & 255, idleRgb & 255)));
                    hoverPeak = Math.max(hoverPeak, Math.max((hoverRgb >> 16) & 255,
                            Math.max((hoverRgb >> 8) & 255, hoverRgb & 255)));
                    int idleMin = Math.min((idleRgb >> 16) & 255, Math.min((idleRgb >> 8) & 255, idleRgb & 255));
                    int hoverMin = Math.min((hoverRgb >> 16) & 255, Math.min((hoverRgb >> 8) & 255, hoverRgb & 255));
                    idleChroma += Math.max((idleRgb >> 16) & 255, Math.max((idleRgb >> 8) & 255, idleRgb & 255)) - idleMin;
                    hoverChroma += Math.max((hoverRgb >> 16) & 255, Math.max((hoverRgb >> 8) & 255, hoverRgb & 255)) - hoverMin;
                }
            }
            check(hoverPeak > idlePeak + 20, "native " + name + " icon restores its full color on hover: idle="
                    + idlePeak + " hover=" + hoverPeak);
            if (name.equals("tool")) check(hoverChroma > idleChroma * 1.5,
                    "idle tools are desaturated grey instead of being darkened to black");
        } catch (java.io.IOException failure) {
            throw new AssertionError("Cannot inspect picker hover screenshots", failure);
        }
    }

    private static void exercisePreviewControls(ClientGameTestContext context) {
        List<String> equipped = context.computeOnClient(client -> equipment());
        ItemStack heldItem = context.computeOnClient(client -> client.player.getMainHandItem().copy());
        String preview = context.computeOnClient(client -> (String) read(page(), "previewSelection"));
        boolean hidden = context.computeOnClient(client -> (boolean) read(page(), "hideEquippedCosmetics"));
        List<String> catalog = context.computeOnClient(client -> catalogIds());
        click(context, () -> center(rect("hideEquipped")));
        context.runOnClient(client -> {
            check((boolean) read(page(), "hideEquippedCosmetics") != hidden,
                    "hide-equipped control toggles equipped cosmetics in the player preview");
            check(preview.equals(read(page(), "previewSelection")) && equipped.equals(equipment()),
                    "hiding equipped cosmetics preserves selection and equipment");
            check(catalog.equals(catalogIds()), "preview visibility preserves the available catalog");
        });
        click(context, () -> center(rect("hideEquipped")));
        context.waitTicks(5);
        System.out.println("Cosmetics page screenshot: " + context.takeScreenshot("cosmetics-redesign-visibility-tooltip"));
        click(context, () -> center(rect("itemPicker")));
        context.runOnClient(client -> check((boolean) read(page(), "itemPickerOpen"), "item button expands the preview item picker"));
        click(context, () -> center(rect("itemPicker")));
        context.runOnClient(client -> check(!(boolean) read(page(), "itemPickerOpen"),
                "separate item button collapses its picker without rotating the player"));
        click(context, () -> center(rect("itemPicker")));
        choosePreviewItem(context);
        context.runOnClient(client -> {
            check(!((ItemStack) read(page(), "selectedPreviewItem")).isEmpty(), "choosing an item equips the preview hand");
            check(equipped.equals(equipment()), "preview item choice preserves cosmetic equipment");
            check(ItemStack.matches(heldItem, client.player.getMainHandItem()),
                    "rendering a preview item restores the actual player's held item");
        });
        screenshot(context, "cosmetics-redesign-held-item");
        click(context, () -> visibleCardPoint(0));
        context.runOnClient(client -> {
            String cleared = (String) read(page(), "previewSelection");
            check(CosmeticsState.NONE.equalsIgnoreCase(cleared), "clicking the selected catalog card clears the cosmetic preview selection");
            check(equipped.equals(equipment()), "clearing the fitting-room preview preserves equipped cosmetics");
        });
        click(context, () -> center(rect("action")));
        context.runOnClient(client -> check(equipped.equals(equipment()), "empty-preview action leaves equipment unchanged"));
        screenshot(context, "cosmetics-redesign-preview-cleared");
        selectCard(context, 0);
        context.runOnClient(client -> {
            check(CosmeticsState.getInstance().isAvailable((String) read(page(), "previewSelection")),
                    "a catalog card restores the preview after clearing");
        });
        click(context, () -> center(rect("itemPicker")));
        context.waitTicks(6);
        double[] clearHover = cursor(context, () -> center(call(layout(), "itemClear")));
        context.getInput().setCursorPos(clearHover[0], clearHover[1]);
        context.waitTicks(5);
        System.out.println("Cosmetics page screenshot: " + context.takeScreenshot("cosmetics-picker-clear-tooltip"));
        click(context, () -> center(call(layout(), "itemClear")));
        context.runOnClient(client -> {
            check(((ItemStack) read(page(), "selectedPreviewItem")).isEmpty(), "item-picker clear removes the preview held item");
            check(!(boolean) read(page(), "itemPickerOpen") && !(boolean) read(page(), "materialPickerOpen"),
                    "clearing the preview item closes both picker rails");
            check(equipped.equals(equipment()), "clearing the held item preserves cosmetic equipment");
        });
        context.waitTicks(6);
    }

    private static String exerciseSelection(ClientGameTestContext context, int index) {
        List<?> items = context.computeOnClient(client -> (List<?>) call(page(), "allCatalogItems"));
        check(items.size() > index, "bundled category contains an available cosmetic");
        String id = (String) call(items.get(index), "id");
        List<String> before = context.computeOnClient(client -> equipment());
        selectCard(context, index);
        context.runOnClient(client -> {
            check(id.equals(read(page(), "previewSelection")), "card click selects the cosmetic preview");
            check(before.equals(equipment()), "previewing a card preserves every equipped cosmetic");
        });
        boolean equipped = context.computeOnClient(client -> CosmeticsState.getInstance().isEquipped(id));
        click(context, () -> center(rect("action")));
        context.runOnClient(client -> check(CosmeticsState.getInstance().isEquipped(id) != equipped,
                "action button equips or removes the previewed cosmetic"));
        if (!equipped) screenshot(context, "cosmetics-equipped-" + id);
        click(context, () -> center(rect("action")));
        context.runOnClient(client -> check(CosmeticsState.getInstance().isEquipped(id) == equipped,
                "action button reverses equipping or removal"));
        return id;
    }

    private static void selectCard(ClientGameTestContext context, int index) {
        String id = context.computeOnClient(client -> catalogIds().get(index));
        boolean selected = context.computeOnClient(client -> id.equals(read(page(), "previewSelection")));
        click(context, () -> visibleCardPoint(index));
        if (selected) {
            context.runOnClient(client -> check(CosmeticsState.NONE.equals(read(page(), "previewSelection")),
                    "clicking the selected card toggles its preview off"));
            click(context, () -> visibleCardPoint(index));
        }
    }

    private static void checkActionToggle(ClientGameTestContext context) {
        String id = context.computeOnClient(client -> (String) read(page(), "previewSelection"));
        boolean equipped = context.computeOnClient(client -> CosmeticsState.getInstance().isEquipped(id));
        click(context, () -> center(rect("action")));
        context.runOnClient(client -> check(CosmeticsState.getInstance().isEquipped(id) != equipped,
                "scaled action button receives clicks at its rendered position"));
        click(context, () -> center(rect("action")));
        context.runOnClient(client -> check(CosmeticsState.getInstance().isEquipped(id) == equipped,
                "scaled action button restores the original equipment state"));
    }

    private static void benchmarkOnPlayer(ClientGameTestContext context) {
        boolean profile = Boolean.getBoolean("phaze.cosmetics.performance");
        List<CosmeticsState.CosmeticEntry> catalog = context.computeOnClient(client ->
                List.copyOf(CosmeticsState.getInstance().getCatalog()));
        List<String> equipped = context.computeOnClient(client -> catalog.stream().map(CosmeticsState.CosmeticEntry::name)
                .filter(CosmeticsState.getInstance()::isEquipped).toList());
        boolean trailsOnly = "trails".equals(System.getProperty("phaze.cosmetics.capture"));
        boolean hudHidden = context.computeOnClient(client -> client.gui.hud.isHidden());
        int fov = context.computeOnClient(client -> client.options.fov().get());
        try {
            captureOnPlayer(context, profile, trailsOnly ? catalog.stream()
                    .filter(entry -> entry.type() == CosmeticsState.CosmeticType.TRAIL).toList() : catalog, equipped);
        } finally {
            context.runOnClient(client -> {
                setHudHidden(client, hudHidden);
                client.options.fov().set(fov);
                client.options.keyShift.setDown(false);
                client.options.keyUp.setDown(false);
                CosmeticsState state = CosmeticsState.getInstance();
                for (var item : catalog) if (state.isEquipped(item.name())) state.setEquipped(item.name(), false);
                for (String id : equipped) {
                    state.setSelected(id);
                    state.setEquipped(id, true);
                }
            });
        }
    }

    private static void captureOnPlayer(ClientGameTestContext context, boolean profile,
                                         List<CosmeticsState.CosmeticEntry> catalog, List<String> equipped) {
        context.runOnClient(client -> {
            MenuScreen.INSTANCE.closeCosmeticsView();
            client.gui.setScreen(null);
            client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            if (!profile) setHudHidden(client, true);
            client.player.setYRot(0.0F);
            client.player.setYHeadRot(0.0F);
            client.player.setYBodyRot(0.0F);
            client.options.enableVsync().set(false);
            client.options.framerateLimit().set(260);
            client.getFramerateLimitTracker().setFramerateLimit(10_000);
            CosmeticsState state = CosmeticsState.getInstance();
            for (String id : equipped) state.setEquipped(id, false);
            if ("trails".equals(System.getProperty("phaze.cosmetics.capture"))) {
                client.player.setXRot(27);
                client.options.keyUp.setDown(true);
            }
            CosmeticsRenderer.resetRenderCosts();
        });
        context.waitTicks(profile ? 80 : 5);
        int baselineFps = profile ? averageFps(context) : 0;
        if (profile) System.out.println("Cosmetics world FPS baseline (no cosmetic): " + baselineFps);

        for (CosmeticsState.CosmeticEntry entry : catalog) {
            context.runOnClient(client -> {
                CosmeticsState state = CosmeticsState.getInstance();
                boolean rear = switch (entry.type()) { case WING, BACK, TAIL, TRAIL -> true; default -> false; };
                client.options.setCameraType(rear ? CameraType.THIRD_PERSON_BACK : CameraType.THIRD_PERSON_FRONT);
                if (!profile) {
                    client.options.fov().set(switch (entry.type()) {
                        case BOOTS -> 57;
                        case TAIL, HAND_EFFECT, AURA, PET -> 50;
                        case TRAIL -> 65;
                        case HALO -> 45;
                        default -> 40;
                    });
                    client.player.setXRot(entry.type() == CosmeticsState.CosmeticType.TRAIL ? 27 : rear ? 8 : -8);
                }
                state.setSelected(entry.name());
                state.setEquipped(entry.name(), true);
                check(state.isEquipped(entry.name()), "isolated cosmetic is equipped on the player: " + entry.name());
            });
            boolean trail = entry.type() == CosmeticsState.CosmeticType.TRAIL;
            if (trail) {
                context.runOnClient(client -> client.options.keyUp.setDown(true));
                context.waitTicks(10);
                context.runOnClient(client -> {
                    var stamps = (java.util.Deque<?>) rendererField("TRAIL_STAMPS");
                    check(!stamps.isEmpty(), "moving emits " + entry.name());
                    var origin = (net.minecraft.world.phys.Vec3) read(stamps.getLast(), "position");
                    var last = (net.minecraft.world.phys.Vec3) rendererField("lastTrailPosition");
                    check(Math.abs(origin.z - last.z + .18) < .01 && Math.abs(origin.x - last.x) <= .21,
                            "trail starts behind the player: " + entry.name());
                    if (entry.name().equals("glowing_arcane_runes_trail")) {
                        check(Math.abs(origin.y - last.y - .015) < .001, "runes rest on the ground");
                        check(stamps.stream().map(s -> ((Vec3) read(s, "position")).x).distinct().count() == 2,
                                "runes alternate between feet");
                    } else check(origin.y - last.y >= .61 && origin.y - last.y <= .751, "trail starts near the waist: " + entry.name());
                });
            }
            if (!profile) {
                worldScreenshot(context, "cosmetics-world-" + entry.name());
                context.runOnClient(client -> check(call(rendererField("MODELS"), "get", new Class<?>[]{String.class}, entry.name()) != null,
                        "rendered model is available on the player: " + entry.name()));
                if (entry.type() == CosmeticsState.CosmeticType.PET) {
                    context.runOnClient(client -> check(read(rendererField("LOCAL_PET"), "position") != null, "pet placed in world: " + entry.name()));
                }
                if (List.of("cute_arctic_penguin_pet", "gingerbread_cookie_pet", "glass_snowglobe_pet", "cute_watermelon_slice_pet").contains(entry.name())) {
                    context.runOnClient(client -> client.options.keyUp.setDown(true));
                    context.waitTicks(10);
                    context.runOnClient(client -> check((float) read(rendererField("LOCAL_PET"), "walkWeight") > .1F, "moving pet blends into walk: " + entry.name()));
                    worldScreenshot(context, "cosmetics-walk-" + entry.name());
                    context.runOnClient(client -> client.options.keyUp.setDown(false));
                    context.waitTicks(22);
                    context.runOnClient(client -> check((float) read(rendererField("LOCAL_PET"), "walkWeight") < .1F, "pet returns to idle: " + entry.name()));
                }
                if (trail) {
                    context.runOnClient(client -> client.options.keyUp.setDown(false));
                    context.waitTicks(32);
                    context.runOnClient(client -> check(((java.util.Collection<?>) rendererField("TRAIL_STAMPS")).isEmpty(),
                            "trail fades after stopping: " + entry.name()));
                }
                if (entry.type() == CosmeticsState.CosmeticType.WING && !List.of("amber_monarch_wings", "red_dragon_wings",
                        "clockwork_brass_wings", "origami_paper_wings", "abyssal_jellyfish_wings").contains(entry.name())) {
                    context.runOnClient(client -> client.options.keyShift.setDown(true));
                    context.waitTicks(18);
                    context.runOnClient(client -> check(client.player.isCrouching(), "player crouched with " + entry.name()));
                    worldScreenshot(context, "cosmetics-fold-" + entry.name());
                    context.runOnClient(client -> client.options.keyShift.setDown(false));
                    context.waitTicks(16);
                }
                context.runOnClient(client -> CosmeticsState.getInstance().setEquipped(entry.name(), false));
                continue;
            }
            context.waitTicks(40);
            context.runOnClient(client -> CosmeticsRenderer.resetRenderCosts());
            long sampleStarted = System.nanoTime();
            int averageFps = averageFps(context);
            long sampleNanos = Math.max(1L, System.nanoTime() - sampleStarted);
            WorldSample sample = context.computeOnClient(client -> {
                CosmeticsRenderer.RenderCost cost = CosmeticsRenderer.renderCostSnapshot().get(entry.name());
                return new WorldSample(averageFps, cost == null ? 0 : cost.calls(),
                        cost == null ? 0 : cost.totalNanos());
            });
            check(sample.renderCalls() > 0,
                    "equipped cosmetic is rendered on the real player: " + entry.name());
            double averageMicros = sample.totalRenderNanos() / (double) sample.renderCalls() / 1_000.0D;
            double cpuPercent = sample.totalRenderNanos() * 100.0D / sampleNanos;
            System.out.printf(java.util.Locale.ROOT,
                    "COSMETIC_PERF id=%s fps=%d delta=%+d render_us=%.2f cpu_percent=%.2f calls=%d%n",
                    entry.name(), sample.fps(), sample.fps() - baselineFps,
                    averageMicros, cpuPercent, sample.renderCalls());
            worldScreenshot(context, "cosmetics-world-" + entry.name());
            if (trail) context.runOnClient(client -> client.options.keyUp.setDown(false));
            context.runOnClient(client -> CosmeticsState.getInstance().setEquipped(entry.name(), false));
        }
        context.runOnClient(client -> check(((java.util.Set<?>) read(rendererField("MODELS"), "failed", true)).isEmpty(),
                "all equipped models decoded and uploaded in the real client"));
    }

    private static int averageFps(ClientGameTestContext context) {
        int total = 0;
        for (int sample = 0; sample < 3; sample++) {
            context.runOnClient(client -> client.getFramerateLimitTracker().onInputReceived());
            context.waitTicks(20);
            total += context.computeOnClient(client -> client.getFps());
        }
        return total / 3;
    }

    private static void capturePastelFit(ClientGameTestContext context) {
        for (String effect : List.of("spectral_mist", "void_rings")) {
            context.runOnClient(client -> {
                var state = CosmeticsState.getInstance();
                state.setEquipped(effect, true);
                check(state.isEquipped(effect), effect + " on both hands");
            });
            context.waitTicks(12);
            worldScreenshot(context, "pastel-fit-" + effect);
        }
        for (String color : List.of("pink", "blue")) {
            String prefix = "pastel_" + color + "_";
            boolean pink = color.equals("pink");
            context.runOnClient(client -> {
                var state = CosmeticsState.getInstance();
                state.setEquipped("void_rings", false);
                client.options.fov().set(46);
                client.player.setXRot(6);
                var outfit = List.of(pink ? "cat_ears" : "bunny_ears", pink ? "knit_mitts" : "goth_mitts",
                        pink ? "lace_stockings" : "platform_stockings", "heart_choker", "pleated_hoodie",
                        "cat_tail", "plush_pet", "heart_aura");
                for (String item : outfit) {
                    state.setSelected(prefix + item);
                    state.setEquipped(prefix + item, true);
                }
                for (String item : outfit) check(state.isEquipped(prefix + item), prefix + item + " in outfit");
            });
            for (var view : List.of(CameraType.THIRD_PERSON_FRONT, CameraType.THIRD_PERSON_BACK)) {
                context.runOnClient(client -> client.options.setCameraType(view));
                context.waitTicks(18);
                worldScreenshot(context, "pastel-fit-" + color + "-" + view);
            }
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                var state = CosmeticsState.getInstance();
                state.setEquipped(prefix + "garters", true);
                check(state.isEquipped(prefix + "garters"), "independent garters");
            });
            worldScreenshot(context, "pastel-fit-" + color + "-garters");
        }
    }

    private static void worldScreenshot(ClientGameTestContext context, String name) {
        context.waitTicks(2);
        Path screenshot = context.takeScreenshot(name);
        System.out.println("Cosmetic rendered on player: " + screenshot);
    }

    private static void captureRedDragonFit(ClientGameTestContext context) {
        resize(context, 1280, 720);
        context.runOnClient(client -> {
            CosmeticsState state = CosmeticsState.getInstance();
            var dragon = state.resolveEntry("red_dragon_wings");
            check(dragon != null && dragon.attachmentDepthAdjustment() == 0.0F,
                    "Red Dragon sits flush on the back without a harness depth offset");
            check(state.getCatalog().stream()
                            .allMatch(entry -> entry.attachmentDepthAdjustment() == 0.0F),
                    "All cosmetic attachment depths are zero");
            state.setEquipped(state.getSelectedWing(), false);
            state.setEquipped(state.getSelectedHat(), false);
            state.setSelected(dragon.name());
            state.setEquipped(dragon.name(), true);
            write(page(), "previewSelection", dragon.name());
        });
        for (int yaw : new int[]{0, 45, 90, 180}) {
            context.runOnClient(client -> write(page(), "previewYaw", (float) yaw));
            context.waitTicks(10);
            screenshot(context, "red-dragon-fit-menu-" + yaw);
        }
        context.runOnClient(client -> {
            MenuScreen.INSTANCE.closeCosmeticsView();
            client.gui.setScreen(null);
            client.player.setYRot(0.0F);
            client.player.setYHeadRot(0.0F);
            client.player.setYBodyRot(0.0F);
            client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
        });
        context.waitTicks(20);
        worldScreenshot(context, "red-dragon-fit-world-front");
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        context.waitTicks(5);
        worldScreenshot(context, "red-dragon-fit-world-back");
        System.out.println("Red Dragon fitting client checks passed: " + checks);
    }

    private static List<String> equipment() {
        CosmeticsState state = CosmeticsState.getInstance();
        return List.of(state.getSelectedWing(), state.getSelectedCape(), state.getSelectedHat(), state.getSelectedPet(),
                Boolean.toString(state.isWingEquipped()), Boolean.toString(state.isCapeEquipped()),
                Boolean.toString(state.isHatEquipped()), Boolean.toString(state.isPetEquipped()));
    }

    private static void clickCategory(ClientGameTestContext context, String category) {
        int index = context.computeOnClient(client -> List.of((String[]) read(page(), "CATEGORIES")).indexOf(category));
        check(index >= 0, "category available: " + category);
        click(context, () -> center(call(layout(), "categoryRect", new Class<?>[]{int.class}, index)));
        context.runOnClient(client -> {
            check(category.equals(read(page(), "category")), "category navigation receives the pointer: " + category);
            check((double) read(page(), "catalogScroll") == 0 && (double) read(page(), "smoothedCatalogScroll") == 0,
                    "category change resets both catalog scroll positions");
            List<String> expected = CosmeticsCatalog.entries().stream()
                    .filter(entry -> "ALL".equals(category) || entry.category().name().equals(category))
                    .map(CosmeticsCatalog.Definition::id).sorted().toList();
            check(!expected.isEmpty() && catalogIds().stream().sorted().toList().equals(expected),
                    "category shows the curated Blockbench models: " + category);
        });
    }

    private static void checkLayout() {
        Object panel = rect("previewPanel");
        Object stage = rect("playerViewport");
        Object action = rect("action");
        Object categories = rect("categories");
        Object catalog = rect("catalog");
        check(number(categories, "right") < number(catalog, "x"), "category rail stays left of the collection");
        check(number(catalog, "right") < number(panel, "x"), "collection stays left of the fitting room");
        for (int i = 0; i < ((String[]) read(page(), "CATEGORIES")).length; i++) {
            Object category = call(layout(), "categoryRect", new Class<?>[]{int.class}, i);
            check(number(category, "y") >= number(categories, "y")
                            && number(category, "bottom") <= number(categories, "bottom"),
                    "category remains inside the rail at every window size: " + i);
        }
        check(number(stage, "height") > 0, "player stage has usable height");
        check(number(stage, "bottom") <= number(action, "y"), "player stays above the action button");
        check(number(action, "y") > number(panel, "bottom"), "action sits below the fitting room with a visible gap");
        check(number(action, "bottom") <= number(catalog, "bottom"), "action fits within the cosmetics page height");
        check((int) call(layout(), "columns") == 2, "collection keeps two wide cards per row at every window size");
        Object firstCard = card(0), secondCard = card(1);
        Object firstCell = call(layout(), "cardRect", new Class<?>[]{int.class, double.class},
                0, read(page(), "smoothedCatalogScroll"));
        Object thumbnail = call(layout(), "thumbnailRect", new Class<?>[]{firstCell.getClass()}, firstCell);
        check(Math.abs(number(thumbnail, "bottom") - number(firstCard, "bottom")) < 0.01,
                "headwear thumbnails reach the exact bottom edge of the card surface");
        check(Math.abs(number(secondCard, "x") - number(firstCard, "right") - 4) < 0.01,
                "card columns keep the requested compact four-unit gap");
        Object firstSortOption = call(layout(), "sortOption", new Class<?>[]{int.class}, 0);
        Object secondSortOption = call(layout(), "sortOption", new Class<?>[]{int.class}, 1);
        check(Math.abs(number(secondSortOption, "y") - number(firstSortOption, "bottom") - 2) < 0.01,
                "sort choices keep a two-unit gap between their backgrounds");
        Object itemRail = call(layout(), "itemRail");
        Object materialRail = call(layout(), "materialRail");
        check(number(itemRail, "x") >= number(rect("itemPicker"), "right") + 4
                        && Math.abs(number(itemRail, "y") - number(rect("itemPicker"), "y")) < 0.1,
                "tool choices open to the right of the trigger with a separate background and visible gap");
        check(number(materialRail, "y") >= number(rect("itemPicker"), "bottom") + 4,
                "material choices stay separate from the tool choices");
        for (String name : List.of("search", "sort", "hideEquipped", "itemPicker", "outfit")) {
            Object control = rect(name);
            check(number(control, "width") > 0 && number(control, "height") > 0,
                    "toolbar control has a usable hit target at every window size: " + name);
        }
    }

    private static Object layout() { return call(page(), "layout"); }
    private static Object rect(String name) { return call(layout(), name); }
    private static double number(Object owner, String accessor) { return ((Number) call(owner, accessor)).doubleValue(); }
    private static double[] center(Object rectangle) { return new double[]{number(rectangle, "centerX"), number(rectangle, "centerY")}; }
    private static Object card(int index) {
        return call(layout(), "cardVisualRect", new Class<?>[]{int.class, double.class}, index, read(page(), "smoothedCatalogScroll"));
    }
    private static double[] visibleCardPoint(int index) {
        Object card = card(index);
        Object viewport = rect("catalog");
        return new double[]{number(card, "centerX"),
                (Math.max(number(card, "y"), number(viewport, "y"))
                        + Math.min(number(card, "bottom"), number(viewport, "bottom"))) / 2};
    }
    private static CosmeticsViewComponent page() {
        try {
            Field field = MenuScreen.class.getDeclaredField("cosmeticsView");
            field.setAccessible(true);
            return (CosmeticsViewComponent) field.get(MenuScreen.INSTANCE);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Cannot inspect the active cosmetics page", failure);
        }
    }

    private static Object playerFrame() {
        return read(read(read(page(), "loadout", true), "playerPreview"), "previewFrame");
    }
    private static Map<?, ?> thumbnails() {
        try {
            var type = Class.forName(CosmeticsRenderer.class.getPackageName() + ".CosmeticGuiElementRenderer");
            Field field = type.getDeclaredField("thumbnails"); field.setAccessible(true);
            return (Map<?, ?>) field.get(null);
        } catch (ReflectiveOperationException failure) { throw new AssertionError("Cannot inspect native thumbnail cache", failure); }
    }

    private static Object read(Object owner, String name) {
        if (owner instanceof CosmeticsViewComponent) {
            Object ui = read(owner, "ui", true);
            switch (name) {
                case "sortAnimation": return read(read(owner, "toolbar", true), name);
                case "draggingPreview": return read(read(owner, "input", true), "rotating");
                case "draggingCatalogScrollbar": return read(read(ui, "scroll"), "dragging");
                case "catalogScroll": return read(read(ui, "scroll"), "target");
                case "smoothedCatalogScroll": return read(read(ui, "scroll"), "offset");
                case "searchQuery": return read(read(ui, "search"), "query");
                case "CATEGORIES": return ((List<?>) read(ui, name)).toArray(String[]::new);
                case "catalogPreviewCaptureTimes": {
                    var phases = new java.util.HashMap<Object, Long>();
                    thumbnails().forEach((key, thumbnail) -> phases.put(key, (long) read(thumbnail, "animationFrame")));
                    return phases;
                }
                default: return read(ui, name);
            }
        }
        return read(owner, name, true);
    }

    private static Object read(Object owner, String name, boolean direct) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Cannot inspect cosmetics " + name, failure);
        }
    }

    private static Object call(Object owner, String name) {
        return call(owner, name, new Class<?>[0]);
    }

    private static Object call(Object owner, String name, Class<?>[] parameters, Object... arguments) {
        if (owner instanceof CosmeticsViewComponent && name.equals("allCatalogItems")) { owner = read(owner, "ui", true); name = "items"; }
        try {
            Method method = owner.getClass().getDeclaredMethod(name, parameters);
            method.setAccessible(true);
            return method.invoke(owner, arguments);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Cannot inspect cosmetics layout " + name, failure);
        }
    }

    private static void write(Object owner, String name, Object value) {
        if (owner instanceof CosmeticsViewComponent) {
            Object ui = read(owner, "ui", true);
            if (name.equals("searchQuery")) { call(read(ui, "search"), "edit", new Class<?>[]{String.class}, value); return; }
            owner = ui;
        }
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, value);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Cannot exercise cosmetics " + name, failure);
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static double[] cursor(ClientGameTestContext context, Supplier<double[]> logicalPoint) {
        return context.computeOnClient(client -> {
            double[] point = logicalPoint.get();
            MenuScreen menu = MenuScreen.INSTANCE;
            double centerX = menu.x + menu.width / 2.0;
            double centerY = menu.y + menu.height / 2.0;
            double physicalScale = menu.getOverlayRenderScale() * client.getWindow().getGuiScale();
            double scale = MenuUiSettings.getInstance().getGuiScale();
            return new double[]{(centerX + (point[0] - centerX) * scale) * physicalScale,
                    (centerY + (point[1] - centerY) * scale) * physicalScale};
        });
    }

    private static void click(ClientGameTestContext context, Supplier<double[]> point) {
        double[] position = cursor(context, point);
        context.getInput().setCursorPos(position[0], position[1]);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(2);
    }

    private static void drag(ClientGameTestContext context, Supplier<double[]> from, Supplier<double[]> to) {
        double[] start = cursor(context, from);
        double[] end = cursor(context, to);
        context.getInput().setCursorPos(start[0], start[1]);
        context.waitTicks(1);
        context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.getInput().setCursorPos(end[0], end[1]);
        context.waitTicks(2);
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
    }

    private record WorldSample(int fps, long renderCalls, long totalRenderNanos) { }
    private record Saved(String language, String theme, float scale, int width, int height,
                         CameraType perspective, boolean vsync, int maxFps,
                         String selectedWing, String selectedHat,
                         boolean wingEquipped, boolean hatEquipped) { }
}

