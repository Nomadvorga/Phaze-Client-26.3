package vorga.phazeclient.implement.menu;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import vorga.phazeclient.implement.features.modules.other.BetterF3;
import vorga.phazeclient.implement.features.modules.other.BetterF3Renderer;
import vorga.phazeclient.api.system.logging.FullLog;
import vorga.phazeclient.api.system.logging.FullLogRuntime;
import vorga.phazeclient.implement.features.modules.hud.ArmorHud;
import vorga.phazeclient.implement.features.modules.other.ChunkAnimator;
import vorga.phazeclient.implement.features.modules.other.AspectRatio;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Run with runGuiBench -PportParity -PprobeHooks=vanilla|sodium|irisOff|iris. */
public final class HookParity {
    public static java.util.function.Consumer<net.minecraft.client.renderer.culling.Frustum> aspectProbe;
    private static void checkAspect(net.minecraft.client.Minecraft mc) {
        var aspect = AspectRatio.getInstance();
        boolean enabled = aspect.isState(), preset = aspect.usePreset.isValue();
        float factor = aspect.factor.getValue(), yaw = mc.player.getYRot(), oldYaw = mc.player.yRotO;
        var renderer = mc.levelRenderer;
        var graph = renderer.sectionOcclusionGraph();
        try {
            aspect.usePreset.setValue(false);
            aspect.factor.setValue(4f);
            aspect.setStateSilent(true);
            mc.renderFrame(true);
            mc.player.yRotO = yaw + 85;
            mc.player.setYRot(yaw + 85);
            mc.renderFrame(true);
            int wide = renderer.visibleSections().size();
            for (float ratio : new float[]{0, 0.5f, 4f, 0}) {
                if (ratio > 0) aspect.factor.setValue(ratio);
                aspect.setStateSilent(ratio > 0);
                // LevelRenderer updates the graph later in the same frame. Compare during extraction.
                aspectProbe = frustum -> {
                    var expected = new ArrayList<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection>();
                    graph.addSectionsInFrustum(frustum, expected, new ArrayList<>());
                    System.out.println("Aspect check wide=" + wide + " ratio=" + ratio + " visible=" + renderer.visibleSections().size() + " expected=" + expected.size());
                    if (expected.isEmpty() || !expected.equals(renderer.visibleSections()) || graph != renderer.sectionOcclusionGraph())
                        throw new AssertionError("Stale visibility after aspect change " + ratio);
                    aspectProbe = null;
                };
                mc.renderFrame(true);
                if (aspectProbe != null) throw new AssertionError("Missing visibility refresh for " + ratio);
            }
        } finally {
            aspectProbe = null;
            mc.player.yRotO = oldYaw;
            mc.player.setYRot(yaw);
            aspect.factor.setValue(factor);
            aspect.usePreset.setValue(preset);
            aspect.setStateSilent(enabled);
        }
    }

    private static void checkBetterF3(net.minecraft.client.Minecraft mc) {
        var module = BetterF3.getInstance();
        var entries = mc.debugEntries;
        var fps = entries.getStatus(DebugScreenEntries.FPS);
        boolean visible = entries.isOverlayVisible(), enabled = module.isState();
        try {
            var field = BetterF3Renderer.class.getDeclaredField("fpsHistory");
            field.setAccessible(true);
            var samples = (List<?>) field.get(null);
            module.setStateSilent(true);
            entries.setStatus(DebugScreenEntries.FPS, DebugScreenEntryStatus.ALWAYS_ON);
            entries.setOverlayVisible(false);
            for (boolean open : new boolean[]{false, true, false}) {
                if (entries.isOverlayVisible() != open) entries.toggleDebugOverlay();
                samples.clear();
                mc.renderFrame(true);
                if (samples.size() != (open ? 1 : 0))
                    throw new AssertionError("Better F3 samples=" + samples.size() + " overlay=" + open);
            }
            System.out.println("Better F3 closed/open/closed with pinned FPS passed");
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        } finally {
            entries.setStatus(DebugScreenEntries.FPS, fps);
            entries.setOverlayVisible(visible);
            module.setStateSilent(enabled);
        }
    }

    private static void checkShiftTap(net.minecraft.client.Minecraft mc) {
        var module = vorga.phazeclient.implement.features.modules.other.ShiftTap.getInstance();
        var input = new net.minecraft.client.player.KeyboardInput(mc.options);
        var target = new net.minecraft.world.entity.decoration.ArmorStand(mc.level, 0, 0, 0);
        target.setId(Integer.MAX_VALUE);
        var key = mc.options.keyShift;
        boolean enabled = module.isState(), held = key.isDown();
        var duration = module.sneakDuration.getValue();
        try {
            module.setStateSilent(true);
            key.setDown(false);
            for (int ms : new int[]{10, 50, 200}) {
                module.sneakDuration.setValue(ms);
                mc.gameMode.attack(mc.player, target);
                for (int tick = 0; tick < 5; tick++) {
                    input.tick();
                    if (input.keyPresses.shift() != (tick * 50 < ms) || key.isDown())
                        throw new AssertionError("Shift Tap duration=" + ms + " tick=" + tick);
                }
            }
            key.setDown(true);
            mc.gameMode.attack(mc.player, target);
            module.deactivate();
            input.tick();
            if (!input.keyPresses.shift() || !key.isDown()) throw new AssertionError("Manual Shift lost");
            System.out.println("Shift Tap entity attack and manual Shift passed");
        } finally {
            module.deactivate();
            module.setStateSilent(enabled);
            module.sneakDuration.setValue(duration);
            key.setDown(held);
        }
    }

    private static void checkSprint(net.minecraft.client.Minecraft mc) {
        var module = vorga.phazeclient.implement.features.modules.other.AutoSprint.getInstance();
        var input = new net.minecraft.client.player.KeyboardInput(mc.options);
        var key = mc.options.keySprint;
        boolean held = key.isDown(), enabled = module.isState();
        try {
            var tick = module.getClass().getDeclaredMethod("tick", net.minecraft.client.Minecraft.class);
            tick.setAccessible(true);
            var label = Class.forName("vorga.phazeclient.implement.hud.HudInfoText")
                    .getDeclaredMethod("getSprintHudText", net.minecraft.client.Minecraft.class);
            label.setAccessible(true);
            for (boolean manual : new boolean[]{true, false}) {
                key.setDown(manual);
                for (boolean auto : new boolean[]{false, true, false, false}) {
                    module.setStateSilent(auto);
                    input.tick();
                    tick.invoke(module, mc);
                    if (key.isDown() != manual || input.keyPresses.sprint() != (manual || auto))
                        throw new AssertionError("Sprint binding changed during toggle");
                    if (manual && !auto && !"Sprinting (Key Held)".equals(label.invoke(null, mc)))
                        throw new AssertionError("Manual sprint label changed");
                }
            }
            System.out.println("Sprint key and HUD checks passed");
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        } finally {
            module.setStateSilent(enabled);
            key.setDown(held);
        }
    }

    private static void checkWeather(net.minecraft.client.Minecraft mc) {
        var weather = vorga.phazeclient.implement.features.modules.other.WeatherChanger.getInstance();
        var level = mc.level;
        var pos = mc.player.blockPosition();
        var biome = level.getBiome(pos).value();
        boolean enabled = weather.isState();
        String mode = weather.weatherType.getSelected();
        var renderer = new net.minecraft.client.renderer.WeatherEffectRenderer();
        try {
            weather.setStateSilent(false);
            var precipitation = biome.getPrecipitationAt(pos, level.getSeaLevel());
            float rain = level.getRainLevel(1), thunder = level.getThunderLevel(1);
            weather.setStateSilent(true);
            for (String type : List.of("Snow", "Rain", "Thunder", "Clear")) {
                weather.weatherType.setSelected(type);
                var state = new net.minecraft.client.renderer.state.level.WeatherRenderState();
                renderer.extractRenderState(level, 1, mc.player.position().add(0, 32, 0), state);
                if (biome.getPrecipitationAt(pos, level.getSeaLevel()) != precipitation
                        || rain != level.getRainLevel(1) || thunder != level.getThunderLevel(1))
                    throw new AssertionError(type + " changed world weather");
                if ((!state.snowColumns.isEmpty()) != type.equals("Snow")
                        || (!state.rainColumns.isEmpty()) != (type.equals("Rain") || type.equals("Thunder")))
                    throw new AssertionError(type + " wrong rendered precipitation");
            }
            System.out.println("Weather visuals isolated from biome and level in all four modes");
        } finally {
            weather.weatherType.setSelected(mode);
            weather.setStateSilent(enabled);
            renderer.close();
        }
    }

    private static void checkFreeLook(net.minecraft.client.Minecraft mc) {
        var look = vorga.phazeclient.implement.features.modules.other.FreeLook.getInstance();
        var original = mc.options.getCameraType();
        boolean enabled = look.isState(), hold = look.hold.isValue();
        int key = look.keybind.getKey();
        try {
            look.setStateSilent(true);
            look.keybind.setKey(InputConstants.KEY_F4);
            for (var perspective : net.minecraft.client.CameraType.values()) {
                mc.options.setCameraType(perspective);
                look.hold.setValue(false);
                look.onBindStateChanged(InputConstants.KEY_F4, 1);
                look.onBindStateChanged(InputConstants.KEY_F4, 0);
                if (!look.isActive()) throw new AssertionError("Free Look toggle did not latch");
                look.onMouseLook(100, 50);
                look.hold.setValue(true);
                if (look.isActive() || mc.options.getCameraType() != perspective || look.onMouseLook(1, 1))
                    throw new AssertionError("Free Look stuck after enabling Hold from " + perspective);
                look.onBindStateChanged(InputConstants.KEY_F4, 1);
                if (!look.isActive()) throw new AssertionError("Hold press ignored");
                look.onBindStateChanged(InputConstants.KEY_F4, 0);
                if (look.isActive() || mc.options.getCameraType() != perspective)
                    throw new AssertionError("Hold release failed from " + perspective);
            }
            System.out.println("Free Look toggle to Hold passed for all perspectives");
        } finally {
            look.deactivate();
            look.keybind.setKey(key);
            look.hold.setValue(hold);
            look.setStateSilent(enabled);
            mc.options.setCameraType(original);
        }
    }

    private static void checkFastExp(net.minecraft.client.Minecraft mc) {
        var module = vorga.phazeclient.implement.features.modules.other.FastExp.getInstance();
        var main = net.minecraft.world.InteractionHand.MAIN_HAND;
        var off = net.minecraft.world.InteractionHand.OFF_HAND;
        var previousMain = mc.player.getItemInHand(main);
        var previousOff = mc.player.getItemInHand(off);
        var hit = mc.hitResult;
        boolean enabled = module.isState(), held = mc.options.keyUse.isDown();
        float delay = module.delay.getValue();
        try {
            var cooldown = net.minecraft.client.Minecraft.class.getDeclaredField("rightClickDelay");
            var handle = net.minecraft.client.Minecraft.class.getDeclaredMethod("handleKeybinds");
            cooldown.setAccessible(true);
            handle.setAccessible(true);
            int saved = cooldown.getInt(mc);
            try {
                mc.hitResult = net.minecraft.world.phys.BlockHitResult.miss(mc.player.position(),
                        net.minecraft.core.Direction.UP, mc.player.blockPosition());
                mc.options.keyUse.setDown(true);
                for (int ms : new int[]{50, 60, 100, 150, 200, 0, -1}) {
                    module.setStateSilent(ms != 0);
                    module.delay.setValue(Math.max(50, ms));
                    mc.player.setItemInHand(main, ms == -1 ? new ItemStack(Items.SNOWBALL)
                            : ms == 100 ? ItemStack.EMPTY : new ItemStack(Items.EXPERIENCE_BOTTLE));
                    mc.player.setItemInHand(off, ms == 100 || ms == -1 ? new ItemStack(Items.EXPERIENCE_BOTTLE) : ItemStack.EMPTY);
                    int interval = switch (ms) { case 50 -> 1; case 60, 100 -> 2; case 150 -> 3; default -> 4; };
                    cooldown.setInt(mc, 0);
                    // Replay vanilla's tick decrement and actual held-use handler without waiting on a clock.
                    for (int tick = 0; tick < 12; tick++) {
                        cooldown.setInt(mc, Math.max(0, cooldown.getInt(mc) - 1));
                        handle.invoke(mc);
                        if (cooldown.getInt(mc) != interval - tick % interval)
                            throw new AssertionError("FastExp ms=" + ms + " tick=" + tick + " cooldown=" + cooldown.getInt(mc));
                    }
                }
                System.out.println("FastExp held use passed: 7 cases x 12 simulated input ticks");
            } finally {
                cooldown.setInt(mc, saved);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        } finally {
            mc.options.keyUse.setDown(held);
            mc.hitResult = hit;
            mc.player.setItemInHand(main, previousMain);
            mc.player.setItemInHand(off, previousOff);
            module.delay.setValue(delay);
            module.setStateSilent(enabled);
        }
    }

    static void run(ClientGameTestContext context) {
        String profile = System.getProperty("phaze.probeHooks");
        var loader = FabricLoader.getInstance();
        if (loader.isModLoaded("sodium") != !profile.equals("vanilla")
                || loader.isModLoaded("iris") != profile.startsWith("iris")) throw new AssertionError(profile);
        if (profile.equals("vanilla")) context.waitTicks(80);
        context.runOnClient(mc -> {
            if (profile.equals("vanilla")) {
                vorga.phazeclient.implement.features.modules.other.MentionHighlightChecks.run(mc);
                checkWeather(mc);
                checkSprint(mc);
                checkShiftTap(mc);
                checkBetterF3(mc);
                checkFastExp(mc);
                checkFreeLook(mc);
                checkAspect(mc);
            }
            vorga.phazeclient.test.CameraWorldFogClientTest.run(mc);
            vorga.phazeclient.implement.features.modules.other.TabSmoothScrollClientTest.run(mc);
            vorga.phazeclient.implement.features.modules.other.RenderTweaksSkinsClientTest.run(mc);
            if (profile.startsWith("iris")) {
                try {
                    var api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    Object instance = api.getMethod("getInstance").invoke(null);
                    boolean active = (boolean) api.getMethod("isShaderPackInUse").invoke(instance);
                    System.out.println("HOOKS Iris shader active=" + active);
                    if (active != profile.equals("iris")) throw new AssertionError("Shader state: " + profile);
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            }
        });
        try {
            Path directory = Files.createTempDirectory(Path.of("."), "hook-logs-");
            boolean enabled = context.computeOnClient(mc -> ChunkAnimator.getInstance().isEnabled());
            int frame = context.computeOnClient(mc -> {
                var animator = ChunkAnimator.getInstance();
                animator.setState(true);
                animator.onF3AReload();
                FullLogRuntime.refreshFeatures();
                return animator.frameId();
            });
            FullLog.start(directory);
            try {
                var input = context.getInput();
                input.pressKey(InputConstants.KEY_SPACE);
                input.scroll(1);
                input.holdMouseFor(InputConstants.MOUSE_BUTTON_LEFT, 2);
                input.holdMouseFor(InputConstants.MOUSE_BUTTON_RIGHT, 2);
                context.runOnClient(mc -> {
                    mc.gameMode.stopDestroyBlock();
                    var hud = ArmorHud.getInstance();
                    hud.setHudX(hud.getHudX());
                    MenuScreen.INSTANCE.openGui();
                });
                context.waitTicks(4);
                input.setCursorPos(1, 1);
                input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
                context.runOnClient(mc -> mc.gui.setScreen(null));
                context.waitTicks(24);
                context.runOnClient(mc -> {
                    if (ChunkAnimator.getInstance().frameId() == frame) throw new AssertionError("Chunk animation frame stalled");
                });
            } finally {
                FullLog.stop();
                context.runOnClient(mc -> ChunkAnimator.getInstance().setState(enabled));
            }
            StringBuilder log = new StringBuilder();
            try (var files = Files.list(directory)) {
                for (var path : files.toList()) log.append(Files.readString(path));
            }
            var missing = new ArrayList<String>();
            if (!profile.equals("vanilla") && log.indexOf("ENTER ChunkAnimator#writeRegionSectionAnimation") < 0)
                missing.add("Sodium animated regions");
            for (String event : List.of("ATTACK_INPUT", "ITEM_INPUT", "CANCEL_BLOCK_BREAKING", "GAMEPLAY_KEY",
                    "GAMEPLAY_MOUSE", "GAMEPLAY_SCROLL", "CROSSHAIR", "PACKET_SEND", "PACKET_RECEIVE",
                    "OPEN screen=MenuScreen", "CLOSE screen=MenuScreen", "CLICK_DISPATCH", "PHAZE_HUD_TRANSFORM")) {
                if (log.indexOf(event) < 0) missing.add(event);
            }
            if (!missing.isEmpty()) throw new AssertionError("Missing events " + missing + " in " + directory);
            System.out.println("HOOKS Full Logging passed " + directory);
        } catch (IOException e) { throw new AssertionError(e); }
    }
}
