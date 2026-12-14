package vorga.phazeclient.implement.menu;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import vorga.phazeclient.api.system.logging.FullLog;
import vorga.phazeclient.api.system.logging.FullLogRuntime;
import vorga.phazeclient.implement.features.modules.hud.ArmorHud;
import vorga.phazeclient.implement.features.modules.other.ChunkAnimator;
import vorga.phazeclient.implement.features.modules.other.AspectRatio;
import vorga.phazeclient.implement.features.modules.other.AutoEat;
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

    private static void checkAutoEat(net.minecraft.client.Minecraft mc) {
        var inventory = mc.player.getInventory();
        var autoEat = AutoEat.getInstance();
        int slot = inventory.getSelectedSlot();
        ItemStack[] saved = new ItemStack[36];
        for (int i = 0; i < saved.length; i++) saved[i] = inventory.getItem(i);
        try {
            for (int i = 0; i < saved.length; i++) inventory.setItem(i, ItemStack.EMPTY);
            inventory.setItem(slot, new ItemStack(Items.STONE));
            inventory.setItem(35, new ItemStack(Items.APPLE));
            var start = AutoEat.class.getDeclaredMethod("startEating", net.minecraft.client.Minecraft.class, int.class);
            start.setAccessible(true);
            try {
                start.invoke(autoEat, mc, 10);
                if (inventory.getItem(slot).getItem() != Items.APPLE || inventory.getItem(35).getItem() != Items.STONE)
                    throw new AssertionError("AutoEat failed to take food from slot 35");
            } finally {
                autoEat.deactivate();
            }
            if (inventory.getItem(slot).getItem() != Items.STONE || inventory.getItem(35).getItem() != Items.APPLE)
                throw new AssertionError("AutoEat failed to restore slot 35");
            System.out.println("AutoEat slot 35 swap and restore passed");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        } finally {
            for (int i = 0; i < saved.length; i++) inventory.setItem(i, saved[i]);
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
                checkWeather(mc);
                checkSprint(mc);
                checkAutoEat(mc);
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
