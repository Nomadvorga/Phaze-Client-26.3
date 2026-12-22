package vorga.phazeclient.implement.features.modules.hud;

import com.google.gson.JsonObject;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.hud.HudPixels;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import vorga.phazeclient.implement.hud.CustomHudRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.setting.Setting;
import vorga.phazeclient.api.system.hud.BatchedHudBuffer;
import vorga.phazeclient.api.system.hud.HudAnimationRefreshClock;
import vorga.phazeclient.api.system.hud.HudBuffer;
import vorga.phazeclient.api.system.hud.HudCachedTransform;
import vorga.phazeclient.api.system.hud.HudRefreshPolicy;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.config.ConfigManager;
import vorga.phazeclient.implement.features.modules.client.Theme;
import vorga.phazeclient.implement.features.modules.other.Animations;
import vorga.phazeclient.implement.features.modules.other.HudOptimizer;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.menu.components.implement.settings.ScaleSnapOverlay;
import vorga.phazeclient.implement.menu.components.implement.window.WindowManager;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.CRC32;

public final class HudEditorClientTest implements FabricClientGameTest {
    private static int checks;

    @Override
    public void runTest(ClientGameTestContext context) {
        checks = 0;
        context.waitFor(client -> client.gui.overlay() == null);
        SavedState saved = context.computeOnClient(client -> {
            check(System.getProperty("fabric.client.gametest") != null && client.level == null
                            && client.gameDirectory.toPath().toAbsolutePath().normalize().getParent().getFileName().equals(Path.of("build")),
                    "HUD editor checks require an isolated build/ runner");
            return SavedState.capture(client);
        });
        TestSingleplayerContext world = null;
        try (var mouse = new NativeMouseInput()) {
            context.runOnClient(client -> {
                Setting.setGlobalChangeListener(null);
                Module.setGlobalStateChangeListener(null);
                disableModules();
                if (client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.options.pauseOnLostFocus = false;
                client.options.renderDistance().set(2);
                client.options.guiScale().set(2);
                client.gui.toastManager().clear();
                if (client.getDebugOverlay().showDebugScreen()) client.debugEntries.toggleDebugOverlay();
                MenuScreen.INSTANCE.closeModuleDetail();
                WindowManager.INSTANCE.clear();
            });
            context.getInput().resizeWindow(1600, 900);
            world = context.worldBuilder().adjustSettings(creator -> {
                creator.setName("Phaze cached HUD editor integration");
                creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                creator.setDifficulty(Difficulty.PEACEFUL);
            }).create();
            world.getConnection().waitForChunksRender();
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
                player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
                player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
                player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
                Item[] items = {Items.GOLDEN_APPLE, Items.ENDER_PEARL, Items.TOTEM_OF_UNDYING,
                        Items.DIAMOND, Items.EMERALD, Items.OAK_LOG, Items.IRON_INGOT, Items.APPLE, Items.STONE};
                for (int slot = 9; slot < 36; slot++) player.getInventory().setItem(slot, new ItemStack(items[(slot - 9) % items.length], 16));
                player.containerMenu.broadcastChanges();
            });
            context.waitFor(client -> client.player != null && client.gui.overlay() == null
                    && client.player.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET)
                    && client.player.getInventory().getItem(9).is(Items.GOLDEN_APPLE));
            context.runOnClient(client -> {
                HudEditorProbe.start();
                client.gui.hud.getChat().addClientSystemMessage(Component.literal("LIVE CHAT — never captured in the Phaze HUD texture"));
            });
            List<Target> targets = context.computeOnClient(client -> List.of(new Target(FpsHud.getInstance(), 0),
                    new Target(PotionHud.getInstance(), 7),
                    new Target(ArmorHud.getInstance(), 29), new Target(Consumable.getInstance(), 22),
                    new Target(InventoryHud.getInstance(), 26), new Target(PaperDoll.getInstance(), 24)));
            if (Boolean.getBoolean("phaze.hudPictures")) {
                pictures(context, targets.get(1));
                return;
            }
            for (int guiScale : new int[]{1, 2, 3}) for (Target target : targets) dragAndResize(context, mouse, target, guiScale);
            idleBudgets(context, targets.getFirst());
            backgroundBudgets(context, mouse, targets.getFirst());
            for (Target target : targets) {
                optimizerToggle(context, mouse, target);
                for (String interruption : List.of("screen", "F1", "disable", "guiScale", "framebuffer")) {
                    interrupt(context, mouse, target, interruption);
                }
            }
            context.runOnClient(client -> {
                check(HudEditorProbe.cachedItems > 0 && HudEditorProbe.cachedModels > 0, "real item and entity renderers participated in cache captures");
                check(HudEditorProbe.chatRenders > 0 && HudEditorProbe.capturedChat == 0, "vanilla chat remains live outside both caches");
                check(PhazeOffscreen.capturing() == null && !PhazeGfx.isRecording(), "editor leaves no framebuffer redirect behind");
                HudPixels.awaitGpu();
            });
        } finally {
            try {
                context.runOnClient(client -> {
                    HudEditorProbe.recording = false;
                    disableModules();
                    client.gui.setScreen(null);
                    MenuScreen.INSTANCE.closeModuleDetail();
                    WindowManager.INSTANCE.clear();
                    ScaleSnapOverlay.hide();
                });
                if (world != null) world.close();
            } finally {
                context.getInput().resizeWindow(saved.width(), saved.height());
                context.runOnClient(client -> saved.restore(client));
            }
        }
        System.out.println("HUD cached editor native integration PASSED: " + checks
                + " checks; six widgets at GUI scale 1/2/3, independent background clocks and interruptions (no game FPS benchmark)");
    }

    private static void pictures(ClientGameTestContext context, Target potion) {
        configure(context, potion, 2);
        context.runOnClient(c -> {
            c.player.setXRot(85);
            int y = 64;
            for (var h : List.of(PingHud.getInstance(), WailaHud.getInstance(), SprintHud.getInstance())) {
                h.setStateSilent(true);
                solid(h);
                h.setHudScale(1);
                h.setHudPosition(480, y, 1600, 900);
                y += 112;
            }
            PingHud.getInstance().background.setValue(false);
            WailaHud.getInstance().background.setValue(false);
            PingHud.getInstance().showBrackets.setValue(true);
            PingHud.getInstance().reverseOrder.setValue(false);
            WailaHud.getInstance().showBrackets.setValue(true);
        });
        double[] p = point(context, potion, false);
        context.getInput().setCursorPos(p[0], p[1]);
        context.waitTicks(12);
        context.takeScreenshot("hud-brackets-hover");
        context.getInput().setCursorPos(960, 600);
        context.runOnClient(c -> PingHud.getInstance().reverseOrder.setValue(true));
        context.waitTicks(10);
        context.takeScreenshot("hud-brackets-reverse");
        context.runOnClient(c -> c.gui.setScreen(null));
        context.waitTicks(5);
        var start = context.computeOnClient(c -> c.player.position());
        try {
            context.runOnClient(c -> {
                c.options.keyUp.setDown(true);
                c.options.keySprint.setDown(true);
            });
            for (int i = 0; i < 6; i++) {
                context.waitTicks(4);
                context.runOnClient(c -> System.out.println("HUD sample distance=" + start.distanceTo(c.player.position())
                        + " sprint=" + c.player.isSprinting() + " held=" + c.options.keySprint.isDown()));
                context.takeScreenshot("hud-run-" + i);
            }
        } finally {
            context.runOnClient(c -> {
                c.options.keyUp.setDown(false);
                c.options.keySprint.setDown(false);
            });
        }
    }

    private static void dragAndResize(ClientGameTestContext context, NativeMouseInput mouse, Target target, int guiScale) {
        configure(context, target, guiScale);
        double[] pointer = point(context, target, false);
        context.getInput().setCursorPos(pointer[0], pointer[1]);
        render(context, 2);
        mouse.hold(context);
        render(context, 2);
        Frozen drag = context.computeOnClient(client -> {
            check(target.interaction(false) && selected() == target.index(), target.label() + ": native press starts cached drag");
            check(vorga.phazeclient.base.util.input.KeyCodes.isMouseDown(0) && !target.interaction(true), "only the selected interaction owns the pressed button");
            check(!hasAlpha(HudEditorProbe.batchFramebuffer, bounds(target)), "selected widget is removed from the shared texture");
            check(!hasAlpha(HudEditorProbe.batchFramebuffer, new float[]{0, 720, 420, 180}), "vanilla chat/input rows never enter the shared texture");
            check(hasAlpha(HudEditorProbe.childFramebuffer, bounds(target)), "selected texture contains the actual widget");
            return Frozen.capture();
        });
        float[] origin = context.computeOnClient(client -> bounds(target));
        for (int step = 1; step <= 3; step++) {
            double dx = 37.25 * step, dy = 29.5 * step;
            context.getInput().setCursorPos(pointer[0] + dx, pointer[1] + dy);
            context.runOnClient(client -> {
                render(client, 3);
                close(bounds(target)[0], origin[0] + (float) dx, target.label() + ": drag keeps its pixel X offset");
                close(bounds(target)[1], origin[1] + (float) dy, target.label() + ": drag keeps its pixel Y offset");
                drag.assertUnchanged();
            });
        }
        release(context, mouse, target, false);

        pointer = point(context, target, true);
        context.getInput().setCursorPos(pointer[0], pointer[1]);
        render(context, 2);
        mouse.hold(context);
        render(context, 2);
        Frozen resize = context.computeOnClient(client -> {
            check(target.interaction(true) && selected() == target.index(), target.label() + ": native corner starts cached resize");
            check(vorga.phazeclient.base.util.input.KeyCodes.isMouseDown(0) && !target.interaction(false), "only the selected interaction owns the pressed button");
            return Frozen.capture();
        });
        float reference = context.computeOnClient(client -> target.model() ? PaperDoll.BASE_WIDTH
                : target.index() == 29 || target.index() == 22
                ? 60 : ((float[]) hudField("HUD_LAYOUT_BASE_WIDTH"))[target.index()]);
        for (int step = 1; step <= 3; step++) {
            double delta = reference / 3.0 * step * (target.model() ? guiScale : 1);
            float expected = 1 + 0.15F * step;
            context.getInput().setCursorPos(pointer[0] + delta, pointer[1] + delta);
            context.runOnClient(client -> {
                render(client, 3);
                close(target.scale(), expected, target.label() + ": resize preserves its legacy sensitivity");
                float pixelScale = target.scale() * 2 * (target.model() ? guiScale : 1);
                close(bounds(target)[2], ((float[]) hudField("HUD_LAYOUT_BASE_WIDTH"))[target.index()] * pixelScale, "live resize updates the snap width");
                close(bounds(target)[3], ((float[]) hudField("HUD_LAYOUT_BASE_HEIGHT"))[target.index()] * pixelScale, "live resize updates the snap height");
                check(field(ScaleSnapOverlay.class, "valueText", null) != null, "scale readout stays live outside the textures");
                resize.assertUnchanged();
            });
        }
        release(context, mouse, target, true);
        System.out.println("HUD native cached drag/resize PASSED: " + target.label() + ", GUI scale " + guiScale);
    }

    private static void idleBudgets(ClientGameTestContext context, Target target) {
        configure(context, target, 2);
        for (int fps : new int[]{10, 30, 120}) for (boolean menu : new boolean[]{false, true}) {
            context.runOnClient(client -> {
                HudOptimizer.getInstance().refreshRate.setValue(fps);
                if (menu) MenuScreen.INSTANCE.openGui(); else client.gui.setScreen(new ChatScreen("", false));
                render(client, 3);
                park(BatchedHudBuffer.INSTANCE);
                HudEditorProbe.Counts before = HudEditorProbe.counts();
                render(client, 60);
                check(before.equals(HudEditorProbe.counts()), "idle chat/MenuScreen does not force captures on display frames");
                check(BatchedHudBuffer.INSTANCE.getTargetFps() == fps, "chat/MenuScreen keep the configured static-HUD rate");
                clock(BatchedHudBuffer.INSTANCE).reset();
                int initial = HudEditorProbe.batchCaptures;
                long started = System.nanoTime();
                render(client, 90);
                long elapsed = System.nanoTime() - started;
                int captures = HudEditorProbe.batchCaptures - initial;
                check(captures >= 1 && captures <= Math.ceil(elapsed * fps / 1_000_000_000.0) + 2,
                        "real captures obey their wall-clock budget instead of screen/display FPS");
            });
        }
    }

    private static void backgroundBudgets(ClientGameTestContext context, NativeMouseInput mouse, Target target) {
        configure(context, target, 2);
        context.runOnClient(client -> {
            CpsHud.getInstance().backgroundPreset.setSelected("Custom Color");
            CpsHud.getInstance().backgroundBlurRadius.setValue(4);
            HudOptimizer.getInstance().blurBackgroundFps.setValue(180);
            render(client, 3);
        });
        double[] pointer = point(context, target, false);
        context.getInput().setCursorPos(pointer[0], pointer[1]);
        render(context, 2);
        mouse.hold(context);
        render(context, 2);
        context.runOnClient(client -> {
            Frozen selected = Frozen.capture();
            check(clock(editedBuffer()).due(System.nanoTime()) == false && (int) field(HudAnimationRefreshClock.class, "fps", clock(editedBuffer())) == 30,
                    "a static selection keeps 30 Hz beside a faster blurred neighbour");
            for (int frame = 0; frame < 5; frame++) {
                clock(BatchedHudBuffer.INSTANCE).reset();
                int parent = HudEditorProbe.batchCaptures;
                render(client, 1);
                check(HudEditorProbe.batchCaptures == parent + 1 && HudEditorProbe.childCaptures == selected.counts().child(),
                        "a due parent does not force an early child capture");
                check(selected.transform() == transform() && selected.crc() == crc(selected.child()), "parent refresh preserves the child's published pixels/transform");
            }
            park(BatchedHudBuffer.INSTANCE);
            clock(editedBuffer()).reset();
            HudEditorProbe.Counts before = HudEditorProbe.counts();
            render(client, 1);
            check(before.equals(HudEditorProbe.counts()), "a child deadline never forces an early parent capture");
            clock(BatchedHudBuffer.INSTANCE).reset();
            render(client, 1);
            check(HudEditorProbe.childCaptures == before.child() + 1, "the due child updates when the shared batch refreshes");
            check(selected.child() == HudEditorProbe.childFramebuffer, "child captures reuse a single allocation");

            CpsHud.getInstance().backgroundPreset.setSelected("Vanilla");
            CpsHud.getInstance().backgroundBlurRadius.setValue(0);
            for (int blurFps : new int[]{30, 180, 360}) for (boolean blur : new boolean[]{false, true}) {
                HudOptimizer.getInstance().blurBackgroundFps.setValue(blurFps);
                FpsHud.getInstance().backgroundPreset.setSelected("Custom Color");
                FpsHud.getInstance().backgroundBlurRadius.setValue(blur ? 4 : 0);
                clock(BatchedHudBuffer.INSTANCE).reset();
                clock(editedBuffer()).reset();
                render(client, 1);
                int expected = HudRefreshPolicy.edited(30, blur, blurFps);
                check((int) field(HudAnimationRefreshClock.class, "fps", clock(editedBuffer())) == expected,
                        "selected background respects configured blur cadence");
                check(BatchedHudBuffer.INSTANCE.getTargetFps() == HudRefreshPolicy.batch(30, blur, blurFps),
                        "shared cache preserves the existing background budget");
                Frozen frozen = Frozen.capture();
                render(client, 12);
                frozen.assertUnchanged();
            }

            HudOptimizer.getInstance().blurBackgroundFps.setValue(30);
            FpsHud.getInstance().backgroundBlurRadius.setValue(0);
            clock(BatchedHudBuffer.INSTANCE).reset();
            clock(editedBuffer()).reset();
            render(client, 1);
            Frozen frozen = Frozen.capture();
            FpsHud.getInstance().backgroundBlurRadius.setValue(4);
            render(client, 1);
            check(HudEditorProbe.childCaptures == frozen.counts().child() + 1 && transform() != frozen.transform(),
                    "blur flip immediately repairs the selected background");
            check(HudEditorProbe.uncachedModels == 0, "PaperDoll has no separate unthrottled render path");
        });
        release(context, mouse, target, false);
    }

    private static void optimizerToggle(ClientGameTestContext context, NativeMouseInput mouse, Target target) {
        configure(context, target, 2);
        double[] pointer = point(context, target, false);
        context.getInput().setCursorPos(pointer[0], pointer[1]);
        render(context, 2);
        mouse.hold(context);
        render(context, 2);
        context.runOnClient(client -> {
            HudOptimizer.getInstance().setStateSilent(false);
            render(client, 2);
            check(target.interaction(false) && selected() == -1, "disabling the optimizer preserves the current native drag");
        });
        context.getInput().setCursorPos(pointer[0] + 47.5, pointer[1] + 31.25);
        context.runOnClient(client -> {
            render(client, 2);
            close(bounds(target)[0], 111.5F, "direct fallback retains the drag offset");
            HudOptimizer.getInstance().setStateSilent(true);
            render(client, 2);
            check(target.interaction(false) && selected() == target.index(), "re-enabling the optimizer resumes isolated dragging without another press");
            Frozen frozen = Frozen.capture();
            render(client, 15);
            frozen.assertUnchanged();
        });
        release(context, mouse, target, false);
    }

    private static void interrupt(ClientGameTestContext context, NativeMouseInput mouse, Target target, String kind) {
        configure(context, target, 2);
        double[] pointer = point(context, target, false);
        context.getInput().setCursorPos(pointer[0], pointer[1]);
        render(context, 2);
        mouse.hold(context);
        render(context, 2);
        context.runOnClient(client -> {
            check(target.interaction(false), target.label() + ": interaction is live before " + kind);
            switch (kind) {
                case "screen" -> MenuScreen.INSTANCE.openGui();
                case "F1" -> { if (!client.gui.hud.isHidden()) client.gui.hud.toggle(); }
                case "disable" -> target.module().setStateSilent(false);
                case "guiScale" -> { client.options.guiScale().set(3); client.resizeGui(); }
                case "framebuffer" -> { }
                default -> throw new AssertionError(kind);
            }
        });
        if (kind.equals("framebuffer")) context.getInput().resizeWindow(1440, 810);
        context.runOnClient(client -> {
            render(client, 2);
            check(!target.interaction(false) && !target.interaction(true) && selected() == -1,
                    target.label() + ": " + kind + " clears both interaction guards and isolated membership");
            if (client.gui.hud.isHidden()) client.gui.hud.toggle();
            target.module().setStateSilent(true);
            client.gui.setScreen(new ChatScreen("", false));
            BatchedHudBuffer.INSTANCE.invalidate();
            render(client, 2);
            check(!target.interaction(false) && !target.interaction(true), "restoring the HUD while held does not synthesize another press");
        });
        float[] restored = context.computeOnClient(client -> bounds(target));
        context.getInput().setCursorPos(pointer[0] + 65, pointer[1] + 45);
        context.runOnClient(client -> {
            render(client, 2);
            check(!target.interaction(false) && !target.interaction(true), "held motion after interruption cannot restart editing");
            close(bounds(target)[0], restored[0], "interrupted drag never jumps on subsequent mouse motion");
            close(bounds(target)[1], restored[1], "interrupted vertical offset is not reused");
        });
        mouse.release(context);
        render(context, 2);
        if (kind.equals("framebuffer")) context.getInput().resizeWindow(1600, 900);
    }

    private static void configure(ClientGameTestContext context, Target target, int guiScale) {
        context.runOnClient(client -> {
            disableModules();
            if (client.gui.hud.isHidden()) client.gui.hud.toggle();
            client.options.guiScale().set(guiScale);
            client.resizeGui();
            check(client.getWindow().getGuiScale() == guiScale, "requested native GUI scale is active");
            HudOptimizer optimizer = HudOptimizer.getInstance();
            optimizer.setStateSilent(true);
            optimizer.refreshRate.setValue(30);
            optimizer.blurBackgroundFps.setValue(120);
            Animations.getInstance().setStateSilent(true);
            CpsHud neighbour = CpsHud.getInstance();
            neighbour.setStateSilent(true);
            solid(neighbour);
            neighbour.setHudScale(1);
            neighbour.setHudPosition(1200, 36, 1600, 900);
            if (target.module() instanceof RectHudModule rect) {
                solid(rect);
                rect.setHudScale(1);
                float coordinateScale = target.model() ? guiScale : 1;
                rect.setHudPosition(64 / coordinateScale, 64 / coordinateScale,
                        target.model() ? client.getWindow().getGuiScaledWidth() : client.getWindow().getScreenWidth(),
                        target.model() ? client.getWindow().getGuiScaledHeight() : client.getWindow().getScreenHeight());
                if (target.model()) PaperDoll.getInstance().headMode.setSelected(PaperDoll.HEAD_LOCKED);
            } else {
                ArmorHud armor = (ArmorHud) target.module();
                armor.background.setValue(true);
                armor.backgroundPreset.setSelected("Custom Color");
                armor.backgroundBlurRadius.setValue(0);
                armor.cornerRounding.setValue(4);
                armor.setHudScale(1);
                armor.setHudPosition(64, 64, client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight());
            }
            target.module().setStateSilent(true);
            client.gui.setScreen(new ChatScreen("", false));
            BatchedHudBuffer.INSTANCE.invalidate();
            render(client, 3);
            check(((boolean[]) hudField("HUD_SNAP_VALID"))[target.index()], target.label() + ": warm capture publishes native bounds");
        });
    }

    private static void solid(RectHudModule hud) {
        hud.background.setValue(true);
        hud.backgroundPreset.setSelected("Custom Color");
        hud.backgroundBlurRadius.setValue(0);
        hud.cornerRounding.setValue(4);
    }

    private static double[] point(ClientGameTestContext context, Target target, boolean corner) {
        return context.computeOnClient(client -> {
            float[] bounds = bounds(target);
            float coordinateScale = target.model() ? (float) client.getWindow().getGuiScale() : 1;
            if (!corner) return new double[]{bounds[0] + 20 * coordinateScale, bounds[1] + 20 * coordinateScale};
            float inset = target.model() ? 7 * coordinateScale : 0;
            return new double[]{bounds[0] + bounds[2] - inset, bounds[1] + bounds[3]};
        });
    }

    private static void release(ClientGameTestContext context, NativeMouseInput mouse, Target target, boolean resize) {
        int before = context.computeOnClient(client -> HudEditorProbe.batchCaptures);
        mouse.release(context);
        context.runOnClient(client -> {
            render(client, 3);
            check(!target.interaction(false) && !target.interaction(true) && selected() == -1 && transform() == null,
                    target.label() + ": release clears cached " + (resize ? "resize" : "drag"));
            check(HudEditorProbe.batchCaptures > before && hasAlpha(HudEditorProbe.batchFramebuffer, bounds(target)),
                    "release immediately merges the widget into the shared texture at its final transform");
            check(!editedBuffer().hasContent(), "released isolated pixels cannot be replayed as a ghost");
        });
    }

    private static void disableModules() {
        for (Module module : Main.getInstance().getModuleProvider().getModules()) module.setStateSilent(false);
    }

    private static void render(ClientGameTestContext context, int frames) { context.runOnClient(client -> render(client, frames)); }

    private static void render(Minecraft client, int frames) {
        for (int frame = 0; frame < frames; frame++) client.renderFrame(true);
    }

    private static int selected() { return (int) hudField("isolatedHudIndex"); }
    private static HudCachedTransform transform() { return (HudCachedTransform) hudField("editedHudTransform"); }
    private static HudBuffer editedBuffer() { return (HudBuffer) hudField("PHAZE_EDITED_HUD_BUFFER"); }
    private static Object hudField(String name) { return field(CustomHudRenderer.class, name, null); }

    private static float[] bounds(Target target) {
        int index = target.index();
        return new float[]{((float[]) hudField("HUD_SNAP_X"))[index], ((float[]) hudField("HUD_SNAP_Y"))[index],
                ((float[]) hudField("HUD_SNAP_WIDTH"))[index], ((float[]) hudField("HUD_SNAP_HEIGHT"))[index]};
    }

    private static HudAnimationRefreshClock clock(Object buffer) { return (HudAnimationRefreshClock) field(buffer.getClass(), "refreshClock", buffer); }

    private static void park(Object buffer) { clock(buffer).captured(System.nanoTime() + 60_000_000_000L); }

    private static long crc(PhazeOffscreen framebuffer) {
        CRC32 crc = new CRC32();
        crc.update(HudPixels.read(framebuffer));
        return crc.getValue();
    }

    private static boolean hasAlpha(PhazeOffscreen framebuffer, float[] rectangle) {
        int left = Math.clamp((int) Math.floor(rectangle[0]), 0, framebuffer.width());
        int top = Math.clamp((int) Math.floor(rectangle[1]), 0, framebuffer.height());
        int right = Math.clamp((int) Math.ceil(rectangle[0] + rectangle[2]), left, framebuffer.width());
        int bottom = Math.clamp((int) Math.ceil(rectangle[1] + rectangle[3]), top, framebuffer.height());
        if (right == left || bottom == top) return false;
        byte[] pixels = HudPixels.read(framebuffer);
        for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) {
            if (pixels[((framebuffer.height() - 1 - y) * framebuffer.width() + x) * 4 + 3] != 0) return true;
        }
        return false;
    }

    private record Frozen(HudEditorProbe.Counts counts, HudCachedTransform transform, PhazeOffscreen child, long crc) {
        static Frozen capture() {
            check(HudEditorClientTest.transform() != null && editedBuffer().hasContent(), "selected capture publishes pixels with their transform");
            park(BatchedHudBuffer.INSTANCE);
            park(editedBuffer());
            return new Frozen(HudEditorProbe.counts(), HudEditorClientTest.transform(), HudEditorProbe.childFramebuffer,
                    HudEditorClientTest.crc(HudEditorProbe.childFramebuffer));
        }

        void assertUnchanged() {
            check(counts.equals(HudEditorProbe.counts()), "mouse/display frames do not recapture content, items, entity models or blur masks");
            check(transform == HudEditorClientTest.transform(), "live input never overwrites a cached image's published transform");
            check(child == HudEditorProbe.childFramebuffer && crc == HudEditorClientTest.crc(child), "drag/resize keeps the same FBO and pixels");
        }
    }

    private record Target(Module module, int index) {
        boolean model() { return index == 24; }
        String label() { return module.getVisibleName(); }
        float scale() { return module instanceof RectHudModule rect ? rect.getHudScale() : ((ArmorHud) module).getHudScale(); }
        boolean interaction(boolean resize) {
            return index == 29 ? (boolean) hudField(resize ? "armorResizing" : "armorDragging")
                    : ((boolean[]) hudField(resize ? "RECT_RESIZING" : "RECT_DRAGGING"))[index];
        }
    }

    private record SavedState(JsonObject config, String language, Screen screen, int width, int height, int guiScale,
                              int viewDistance, boolean hidden, boolean pause, Consumer<Setting> settings, Consumer<Module> modules) {
        @SuppressWarnings("unchecked")
        static SavedState capture(Minecraft client) {
            return new SavedState(((JsonObject) invoke(ConfigManager.getInstance(), "buildCurrentConfigJson", new Class<?>[0])).deepCopy(),
                    Theme.getInstance().language.getSelected(), client.gui.screen(), client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight(),
                    client.options.guiScale().get(), client.options.renderDistance().get(), client.gui.hud.isHidden(),
                    client.options.pauseOnLostFocus, (Consumer<Setting>) field(Setting.class, "globalChangeListener", null),
                    (Consumer<Module>) field(Module.class, "globalStateChangeListener", null));
        }

        void restore(Minecraft client) {
            try {
                invoke(ConfigManager.getInstance(), "applyConfigJson", new Class<?>[]{JsonObject.class}, config);
                client.options.guiScale().set(guiScale);
                client.resizeGui();
                client.options.renderDistance().set(viewDistance);
                if (client.gui.hud.isHidden() != hidden) client.gui.hud.toggle();
                client.options.pauseOnLostFocus = pause;
                Lang.setActive(language);
                client.gui.setScreen(screen);
                BatchedHudBuffer.INSTANCE.invalidate();
            } finally {
                Setting.setGlobalChangeListener(settings);
                Module.setGlobalStateChangeListener(modules);
            }
        }
    }

    private static Object field(Class<?> owner, String name, Object instance) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(instance);
        } catch (ReflectiveOperationException failure) { throw new AssertionError(owner.getName() + "." + name, failure); }
    }

    private static Object invoke(Object instance, String name, Class<?>[] types, Object... arguments) {
        try {
            var method = instance.getClass().getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(instance, arguments);
        } catch (ReflectiveOperationException failure) { throw new AssertionError(name, failure); }
    }

    private static void close(float actual, float expected, String message) { check(Math.abs(actual - expected) < 0.05F, message + ": " + actual + " vs " + expected); }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
