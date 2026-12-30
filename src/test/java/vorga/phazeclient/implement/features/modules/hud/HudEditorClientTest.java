package vorga.phazeclient.implement.features.modules.hud;

import vorga.phazeclient.implement.features.modules.hud.HudNativeTestAccess;
import com.google.gson.JsonObject;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.implement.hud.HudStateProbe;
import vorga.phazeclient.implement.hud.HudTextDrawClientProbe;
import vorga.phazeclient.implement.hud.PaperDollRenderer;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.DeltaTracker;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;



import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.setting.Setting;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.api.system.draw.GuiProjection;
import vorga.phazeclient.api.system.hud.HudBlit;
import vorga.phazeclient.api.system.hud.BatchedHudBuffer;
import vorga.phazeclient.api.system.hud.HudAnimationRefreshClock;
import vorga.phazeclient.api.system.hud.HudBuffer;
import vorga.phazeclient.api.system.hud.HudCachedTransform;
import vorga.phazeclient.api.system.hud.HudCapture;
import vorga.phazeclient.api.system.hud.Render2DState;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.config.ConfigManager;
import vorga.phazeclient.implement.features.modules.client.Theme;
import vorga.phazeclient.implement.features.modules.graphics.Animations;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.menu.components.implement.settings.ScaleSnapOverlay;
import vorga.phazeclient.implement.menu.components.implement.window.WindowManager;
import vorga.phazeclient.testsupport.ClientGpu;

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
        boolean callbacks = Boolean.getBoolean("phaze.test.hudEditorCallbacks");
        boolean instrumented = context.computeOnClient(client -> (Object) client.mouseHandler instanceof HudEditorInput.ButtonState);
        check(callbacks == instrumented, "Fabric callback fixture must be loaded only for its explicit test run");
        String source = callbacks ? "Fabric callback" : "native";
        try (HudEditorInput mouse = callbacks ? new HudEditorInput.Callbacks() : new NativeMouseInput()) {
            context.runOnClient(client -> {
                verifyNativeDepthTarget();
                Setting.setGlobalChangeListener(null);
                Module.setGlobalStateChangeListener(null);
                disableModules();
                HudNativeTestAccess.setHudHidden(client, false);
                client.options.pauseOnLostFocus = false;
                client.options.renderDistance().set(2);
                client.options.guiScale().set(2);
                client.gui.toastManager().clear();
                if (client.gui.hud.getDebugOverlay().showDebugScreen()) client.debugEntries.toggleDebugOverlay();
                MenuScreen.INSTANCE.closeModuleDetail();
                WindowManager.INSTANCE.clear();
            });
            // The software-rendered loading screen can starve spawn preparation in lockstep tests.
            context.getInput().resizeWindow(480, 270);
            world = context.worldBuilder().adjustSettings(creator -> {
                creator.setName("Phaze cached HUD editor integration");
                creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                creator.setDifficulty(Difficulty.PEACEFUL);
            }).create();
            context.getInput().resizeWindow(1600, 900);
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
                checkModelLayers(client);
                HudTextDrawClientProbe.verify(client);
                HudEditorProbe.start();
                client.gui.hud.getChat().addClientSystemMessage(Component.literal("LIVE CHAT — never captured in the Phaze HUD texture"));
            });
            List<Target> targets = context.computeOnClient(client -> List.of(
                    new Target(FpsHud.getInstance()),
                    new Target(ArmorHud.getInstance()),
                    new Target(Consumable.getInstance()),
                    new Target(InventoryHud.getInstance()),
                    new Target(PaperDoll.getInstance()),
                    Target.content(ItemTrackerHud.getInstance()),
                    Target.content(DirectionHud.getInstance())));
            regionalCoverage(context);
            chatVisibility(context);
            for (int guiScale : new int[]{1, 2, 3}) for (Target target : targets) dragAndResize(context, mouse, target, guiScale);
            idleBudgets(context, targets.getFirst());
            backgroundBudgets(context, mouse, targets.getFirst());
            allPanelsOff(context, mouse, targets.getFirst());
            for (Target target : targets) {
                invalidateDuringDrag(context, mouse, target);
                for (String interruption : List.of("screen", "F1", "disable", "guiScale", "framebuffer")) {
                    interrupt(context, mouse, target, interruption);
                }
            }
            context.runOnClient(client -> {
                check(HudEditorProbe.cachedItems > 0 && HudEditorProbe.cachedModels > 0, "real item and entity renderers participated in cache captures");
                check(HudEditorProbe.chatRenders > 0 && HudEditorProbe.capturedChat == 0, "vanilla chat remains live outside both caches");
                check(!HudCapture.isActive() && PhazeOffscreen.capturing() == null, "editor leaves no framebuffer redirect behind");
                HudNativeTestAccess.awaitGpu();
                check(!GuiBatch.hasPending(), "native editor leaves no unsubmitted instance geometry");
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
        System.out.println("HUD cached editor " + source + " integration PASSED: " + checks
                + " checks; seven input paths at GUI scale 1/2/3, synchronized background layers and interruptions (no game FPS benchmark)");
    }

    private static void dragAndResize(ClientGameTestContext context, HudEditorInput mouse, Target target, int guiScale) {
        configure(context, target, guiScale);
        double[] pointer = point(context, target, false);
        context.getInput().setCursorPos(pointer[0], pointer[1]);
        render(context, 2);
        mouse.hold(context);
        render(context, 2);
        Frozen drag = context.computeOnClient(client -> {
            check(target.interaction(false) && HudStateProbe.selected() == target.module(), target.label() + ": press starts cached drag");
            check(!CursorManager.ownsCursor(client.gui.screen()), "chat HUD dragging leaves the cursor native-owned");
            check(!hasAlpha(HudEditorProbe.batchFramebuffer, bounds(target)), "selected widget is removed from the shared texture");
            check(!hasAlpha(HudEditorProbe.batchFramebuffer, new float[]{0, 720, 420, 180}), "vanilla chat/input rows never enter the shared texture");
            PhazeOffscreen child = HudEditorProbe.childFramebuffer;
            check(hasAlpha(child, bounds(target)), "selected texture contains the actual widget: child="
                    + (child == null ? "null" : child.width() + "x" + child.height() + " anyAlpha="
                    + hasAlpha(child, new float[]{0, 0, child.width(), child.height()}))
                    + " bounds=" + java.util.Arrays.toString(bounds(target)) + pipelineState());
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
        if (target.model()) {
            int width = context.computeOnClient(client -> client.getWindow().getWidth());
            for (int edge : new int[]{0, width - 1}) {
                context.getInput().setCursorPos(edge, pointer[1]);
                context.runOnClient(client -> {
                    render(client, 3);
                    float[] box = bounds(target);
                    if (edge == 0) close(box[0], 0, "PaperDoll reaches left edge");
                    else close(box[0] + box[2], width, "PaperDoll reaches right edge");
                });
            }
            context.getInput().setCursorPos(pointer[0], pointer[1]);
            render(context, 3);
        }
        release(context, mouse, target, false);

        pointer = point(context, target, true);
        context.getInput().setCursorPos(pointer[0], pointer[1]);
        render(context, 2);
        mouse.hold(context);
        render(context, 2);
        Frozen resize = context.computeOnClient(client -> {
            check(target.interaction(true) && HudStateProbe.selected() == target.module(), target.label() + ": corner starts cached resize");
            check(!CursorManager.ownsCursor(client.gui.screen()), "chat HUD resizing leaves the cursor native-owned");
            return Frozen.capture();
        });
        float reference = context.computeOnClient(client -> target.model() ? PaperDoll.BASE_WIDTH
                : target.module() instanceof ArmorHud || target.module() instanceof Consumable
                ? 60 : HudStateProbe.baseWidth(target.module()));
        for (int step = 1; step <= 3; step++) {
            double delta = reference / 3.0 * step * (target.model() ? guiScale : 1);
            float expected = 1 + 0.15F * step;
            context.getInput().setCursorPos(pointer[0] + delta, pointer[1] + delta);
            context.runOnClient(client -> {
                render(client, 3);
                close(target.scale(), expected, target.label() + ": resize preserves its legacy sensitivity");
                float pixelScale = target.scale() * 2 * (target.model() ? guiScale : 1);
                float expectedWidth = target.model() ? PaperDoll.panelWidth(target.scale() * 2) * guiScale
                        : HudStateProbe.baseWidth(target.module()) * pixelScale;
                close(bounds(target)[2], expectedWidth, "live resize updates the snap width");
                close(bounds(target)[3], HudStateProbe.baseHeight(target.module()) * pixelScale, "live resize updates the snap height");
                check(field(ScaleSnapOverlay.class, "valueText", null) != null, "scale readout stays live outside the textures");
                resize.assertUnchanged();
            });
        }
        release(context, mouse, target, true);
        System.out.println("HUD " + (mouse instanceof NativeMouseInput ? "native" : "Fabric callback") + " cached drag/resize PASSED: " + target.label() + ", GUI scale " + guiScale);
    }

    private static void chatVisibility(ClientGameTestContext context) {
        Target armor = context.computeOnClient(client -> new Target(ArmorHud.getInstance()));
        configure(context, armor, 2);
        context.runOnClient(client -> {
            RectHudModule panel = armor.module();
            client.gui.setScreen(null);
            panel.showWhileTyping.setValue(true);
            render(client, 2);
            check(HudStateProbe.valid(panel), "armor remains visible outside chat");
            client.gui.setScreen(new ChatScreen("", false));
            render(client, 1);
            check(!HudStateProbe.valid(panel), "opening empty chat immediately hides armor");
            check(HudStateProbe.valid(CpsHud.getInstance()), "other panels remain editable");
            client.gui.setScreen(null);
            render(client, 1);
            check(HudStateProbe.valid(panel), "closing chat immediately restores armor");
            panel.showWhileTyping.setValue(false);
            client.gui.setScreen(new ChatScreen("", false));
            render(client, 1);
            check(HudStateProbe.valid(panel), "disabling chat hiding keeps armor editable");
        });
    }

    private static void idleBudgets(ClientGameTestContext context, Target target) {
        configure(context, target, 2);
        for (boolean menu : new boolean[]{false, true}) {
            context.runOnClient(client -> {
                if (menu) MenuScreen.INSTANCE.openGui(); else client.gui.setScreen(new ChatScreen("", false));
                render(client, 3);
                parkBatch();
                HudEditorProbe.Counts before = HudEditorProbe.counts();
                render(client, 60);
                check(before.equals(HudEditorProbe.counts()), "idle chat/MenuScreen does not force captures on display frames");
                long now = System.nanoTime();
                long interval = 1_000_000_000L / 120;
                batchClock().reset();
                batchClock().captured(now);
                check(!BatchedHudBuffer.INSTANCE.shouldRefresh(false, now + interval - 1)
                                && BatchedHudBuffer.INSTANCE.shouldRefresh(false, now + interval),
                        "chat and menu honor the 120 Hz boundary");
                batchClock().reset();
                int initial = HudEditorProbe.batchCaptures;
                long started = System.nanoTime();
                render(client, 90);
                long elapsed = System.nanoTime() - started;
                int captures = HudEditorProbe.batchCaptures - initial;
                check(captures >= 1 && captures <= Math.ceil(elapsed / (double) interval) + 2,
                        "real captures obey their wall-clock budget instead of screen/display FPS");
            });
        }
    }

    private static void checkModelLayers(Minecraft client) {
        int scale = client.getWindow().getGuiScale();
        var target = ClientGpu.framebuffer("hud-item-model-layers", 128 * scale, 112 * scale, true);
        byte[] reference = null;
        try (GuiProjection.TargetSize ignored = GuiProjection.targetSize(128, 112)) {
            GuiProjection.begin();
            try {
                for (boolean separate : new boolean[]{true, false}) {
                    ClientGpu.clear(target, 0);
                    var context = ClientGpu.context(client);
                    try (HudCapture capture = HudCapture.begin(target)) {
                        context.renderItem(new ItemStack(Items.EMERALD), 8, 8);
                        context.renderItem(new ItemStack(Items.GOLD_BLOCK), 56, 46);
                        if (separate) context.flush();
                        context.drawString(client.font, "Waila over item", 15, 48, 0xFFFFFFFF, true);
                        if (separate) context.flush();
                        PaperDollRenderer.draw(context, PaperDoll.getInstance(), client.player, 64, 100, 44, 0);
                        if (separate) context.flush();
                        else check(queuedItems(context) > 0, "model keeps item draws queued in the same GUI submission");
                        context.fill(36, 58, 92, 62, 0xFFFF00FF);
                        capture.commit();
                    }
                    if (separate) {
                        reference = ClientGpu.readRgba(target);
                    } else {
                        int mismatch = java.util.Arrays.mismatch(reference, ClientGpu.readRgba(target));
                        check(mismatch < 0, "queued item, text, model and foreground match separate submissions, byte=" + mismatch);
                        check(hasAlpha(target, new float[]{8 * scale, 8 * scale, 16 * scale, 16 * scale}), "isolated item remains visible");
                        check(hasAlpha(target, new float[]{44 * scale, 18 * scale, 40 * scale, 24 * scale}), "player helmet remains visible");
                    }
                }
            } finally {
                GuiProjection.end();
            }
        } finally { target.close(); }
    }

    private static void regionalCoverage(ClientGameTestContext context) {
        for (int guiScale : new int[]{1, 2, 3}) context.runOnClient(client -> {
            disableModules();
            client.options.guiScale().set(guiScale);
            client.resizeGui();
            client.gui.setScreen(new ChatScreen("", false));
            int index = 0;
            for (Module module : Main.getInstance().getModuleProvider().getModules()) {
                if (!(module instanceof RectHudModule rect) || module instanceof PaperDoll) continue;
                solid(rect);
                rect.setHudScale(index % 3 == 0 ? 1.5F : 0.6F);
                rect.setHudPosition(12 + index % 7 * 215, 15 + index / 7 * 165,
                        client.getWindow().getWidth(), client.getWindow().getHeight());
                module.setStateSilent(true);
                index++;
            }
            for (boolean blur : new boolean[]{false, true}) {
                FpsHud.getInstance().backgroundBlurRadius.setValue(blur ? 8 : 0);
                BatchedHudBuffer.INSTANCE.invalidate();
                render(client, 2);
                check(hasRegionalBlit(),
                        "ordinary widgets use occupied coverage at GUI scale " + guiScale);
                assertBatchReplay("all HUDs, mixed scales, overlap and blur=" + blur + ", GUI=" + guiScale);
            }
            PaperDoll.getInstance().setStateSilent(true);
            BatchedHudBuffer.INSTANCE.invalidate();
            render(client, 2);
            assertBatchReplay("player model and neighbouring panels, GUI=" + guiScale);
            disableModules();
            PaperDoll model = PaperDoll.getInstance();
            model.setHudScale(0.5F);
            model.setStateSilent(true);
            BatchedHudBuffer.INSTANCE.invalidate();
            render(client, 2);
            check(hasRegionalBlit()
                            == HudStateProbe.localModelCapture(),
                    "model replay follows the native renderer's local or full-frame bounds");
            assertBatchReplay("isolated player model at minimum scale, GUI=" + guiScale);
        });
        System.out.println("HUD occupied coverage PASSED: all widgets, items, mixed scales, overlaps, blur and player model at GUI 1/2/3");
    }

    /** Native26 stores coverage directly instead of the newer buffer's mesh flag. */
    private static boolean hasRegionalBlit() {
        List<?> regions = (List<?>) field(BatchedHudBuffer.class, "blitRegions", BatchedHudBuffer.INSTANCE);
        if (regions == null) return false;
        if (regions.size() != 1) return true;
        var region = (vorga.phazeclient.api.system.hud.HudBlurPlanner.Rect) regions.getFirst();
        var framebuffer = (PhazeOffscreen) field(BatchedHudBuffer.class, "fbo", BatchedHudBuffer.INSTANCE);
        var target = (com.mojang.blaze3d.pipeline.RenderTarget) field(PhazeOffscreen.class, "target", framebuffer);
        return region.x() != 0 || region.y() != 0
                || region.width() != target.width || region.height() != target.height;
    }

    private static void assertBatchReplay(String scenario) {
        PhazeOffscreen source=HudEditorProbe.batchFramebuffer;
        check(source!=null&&BatchedHudBuffer.INSTANCE.hasContent(),"real HUD cache published: "+scenario);
        var target=ClientGpu.framebuffer("hud-coverage-integration",source.width(),source.height(),false);
        try(Render2DState state=Render2DState.capture()) {
            ClientGpu.clear(target,0xFF203040);
            try(HudCapture capture=HudCapture.begin(target)) {
                check(HudBlit.draw(source,RenderSystem.getSamplerCache().getClampToEdge(com.mojang.renderpearl.api.textures.FilterMode.NEAREST)),"full native reference submitted");
                capture.commit();
            }
            byte[] reference=ClientGpu.readRgba(target);
            ClientGpu.clear(target,0xFF203040);
            try(HudCapture capture=HudCapture.begin(target)) { BatchedHudBuffer.INSTANCE.blit();capture.commit(); }
            byte[] actual=ClientGpu.readRgba(target);
            int mismatch=java.util.Arrays.mismatch(reference,actual);
            check(mismatch<0,"occupied replay preserves every real HUD pixel: "+scenario+"; byte="+mismatch);
        } finally {target.close();}
    }

    private static void backgroundBudgets(ClientGameTestContext context, HudEditorInput mouse, Target target) {
        configure(context, target, 2);
        double[] pointer = point(context, target, false);
        context.getInput().setCursorPos(pointer[0], pointer[1]);
        render(context, 2);
        mouse.hold(context);
        render(context, 2);
        context.runOnClient(client -> {
            Frozen selected = Frozen.capture();
            // Change one layer at a time before the next deadline, then check the combined composition.
            RectHudModule neighbour = CpsHud.getInstance();
            for (RectHudModule panel : List.of(neighbour, target.module(), neighbour, target.module())) {
                panel.backgroundBlurRadius.setValue(panel.hasActiveBackgroundBlur() ? 0 : 4);
                render(client, 1);
                checkRefreshedSelection(selected);
                int expectedMasks = (neighbour.hasActiveBackgroundBlur() ? 1 : 0)
                        + (target.module().hasActiveBackgroundBlur() ? 1 : 0);
                check(HudEditorProbe.blurMasks - selected.counts().blur() == expectedMasks,
                        "each active background draws one blur mask, expected " + expectedMasks);
                selected = Frozen.capture();
                render(client, 12);
                selected.assertUnchanged();
            }
            batchClock().reset();
            render(client, 1);
            checkRefreshedSelection(selected);
            check(HudEditorProbe.uncachedModels == 0, "PaperDoll has no separate unthrottled render path");
        });
        release(context, mouse, target, false);
    }

    private static void checkRefreshedSelection(Frozen before) {
        check(HudEditorProbe.batchCaptures == before.counts().batch() + 1
                        && HudEditorProbe.childCaptures == before.counts().child() + 1,
                "a shared refresh rebuilds the selected layer exactly once");
        check(before.child() == HudEditorProbe.childFramebuffer && editedBuffer().hasContent(),
                "the selected layer reuses its framebuffer");
        check(transform() != null && transform() != before.transform(),
                "the refreshed selection publishes its current transform");
    }

    private static void allPanelsOff(ClientGameTestContext context, HudEditorInput mouse, Target target) {
        configure(context, target, 2);
        double[] pointer = point(context, target, false);
        context.getInput().setCursorPos(pointer[0], pointer[1]);
        render(context, 2);
        mouse.hold(context);
        render(context, 2);
        try {
            context.runOnClient(client -> {
                check(target.interaction(false) && editedBuffer().hasContent() && BatchedHudBuffer.INSTANCE.hasContent(),
                        "both layers contain panels before switching off the entire HUD");
                HudEditorProbe.Counts before = HudEditorProbe.counts();
                PhazeOffscreen batch = HudEditorProbe.batchFramebuffer;
                target.module().setStateSilent(false);
                CpsHud.getInstance().setStateSilent(false);
                render(client, 1);
                check(!target.interaction(false) && HudStateProbe.selected() == null && transform() == null,
                        "turning off the last panels releases the drag and its transform");
                check(!BatchedHudBuffer.INSTANCE.hasContent() && !editedBuffer().hasContent()
                                && !HudStateProbe.valid(target.module()) && !HudStateProbe.valid(CpsHud.getInstance()),
                        "the empty HUD cannot replay stale pixels or use stale hit boxes");
                render(client, 30);
                check(before.equals(HudEditorProbe.counts()), "no panel captures or blur masks while all HUDs are off");
                target.module().setStateSilent(true);
                render(client, 1);
                check(HudEditorProbe.batchCaptures == before.batch() + 1 && HudEditorProbe.childCaptures == before.child()
                                && batch == HudEditorProbe.batchFramebuffer && hasAlpha(batch, bounds(target)),
                        "the first enabled panel immediately reuses the framebuffer with fresh pixels");
                check(!target.interaction(false) && HudStateProbe.selected() == null,
                        "a held button cannot restart a drag after all HUDs were off");
            });
        } finally {
            mouse.release(context);
        }
        render(context, 2);
    }

    private static void invalidateDuringDrag(ClientGameTestContext context, HudEditorInput mouse, Target target) {
        configure(context, target, 2);
        double[] pointer = point(context, target, false);
        context.getInput().setCursorPos(pointer[0], pointer[1]);
        render(context, 2);
        mouse.hold(context);
        render(context, 2);
        context.getInput().setCursorPos(pointer[0] + 47.5, pointer[1] + 31.25);
        context.runOnClient(client -> {
            Frozen previous = Frozen.capture();
            BatchedHudBuffer.INSTANCE.invalidate();
            render(client, 1);
            checkRefreshedSelection(previous);
            check(target.interaction(false) && HudStateProbe.selected() == target.module(),
                    "invalidating the batch preserves isolated dragging without another press");
            close(bounds(target)[0], 111.5F, "refresh retains the horizontal drag offset");
            close(bounds(target)[1], 95.25F, "refresh retains the vertical drag offset");
            check(!hasAlpha(HudEditorProbe.batchFramebuffer, bounds(target)), "refresh keeps selected pixels out of the shared layer");
            Frozen frozen = Frozen.capture();
            render(client, 15);
            frozen.assertUnchanged();
        });
        release(context, mouse, target, false);
    }

    private static void interrupt(ClientGameTestContext context, HudEditorInput mouse, Target target, String kind) {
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
                case "F1" -> HudNativeTestAccess.setHudHidden(client, true);
                case "disable" -> target.module().setStateSilent(false);
                case "guiScale" -> { client.options.guiScale().set(3); client.resizeGui(); }
                case "framebuffer" -> { }
                default -> throw new AssertionError(kind);
            }
        });
        if (kind.equals("framebuffer")) context.getInput().resizeWindow(1440, 810);
        context.runOnClient(client -> {
            render(client, 2);
            check(!target.interaction(false) && !target.interaction(true) && HudStateProbe.selected() == null,
                    target.label() + ": " + kind + " clears both interaction guards and isolated membership");
            HudNativeTestAccess.setHudHidden(client, false);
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

    private static void verifyNativeDepthTarget() {
        var depth=new com.mojang.blaze3d.pipeline.TextureTarget("HUD native entity depth fixture",4,4,
                com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM,com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
        try {check(depth.getDepthTextureView()!=null && depth.getDepthTexture().getFormat()==com.mojang.renderpearl.api.GpuFormat.D32_FLOAT,
                "native entity target owns the required depth attachment");}
        finally {depth.destroyBuffers();}
    }
    private static int queuedItems(vorga.phazeclient.api.system.gfx.PhazeGraphics graphics) {
        int[] count={0};graphics.vanilla().guiRenderState.forEachItem(item->count[0]++);return count[0];
    }

    private static void configure(ClientGameTestContext context, Target target, int guiScale) {
        context.runOnClient(client -> {
            disableModules();
            HudNativeTestAccess.setHudHidden(client, false);
            client.options.guiScale().set(guiScale);
            client.resizeGui();
            check(client.getWindow().getGuiScale() == guiScale, "requested native GUI scale is active");
            Animations.getInstance().setStateSilent(true);
            CpsHud neighbour = CpsHud.getInstance();
            neighbour.setStateSilent(true);
            solid(neighbour);
            neighbour.setHudScale(1);
            neighbour.setHudPosition(1200, 36, 1600, 900);
            RectHudModule rect = target.module();
            solid(rect);
            rect.setHudScale(1);
            float coordinateScale = target.model() ? guiScale : 1;
            rect.setHudPosition(64 / coordinateScale, 64 / coordinateScale,
                    target.model() ? client.getWindow().getGuiScaledWidth() : client.getWindow().getWidth(),
                    target.model() ? client.getWindow().getGuiScaledHeight() : client.getWindow().getHeight());
            if (target.model()) PaperDoll.getInstance().headMode.setSelected(PaperDoll.HEAD_LOCKED);
            target.module().setStateSilent(true);
            client.gui.setScreen(new ChatScreen("", false));
            BatchedHudBuffer.INSTANCE.invalidate();
            render(client, 3);
            check(HudStateProbe.valid(target.module()), target.label() + ": warm capture publishes native bounds");
        });
    }

    private static void solid(RectHudModule hud) {
        hud.setHudLayoutSize(0, 0);
        hud.showWhileTyping.setValue(false);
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
            float inset = target.module() instanceof Consumable ? 5 : 0;
            return new double[]{bounds[0] + bounds[2] - inset, bounds[1] + bounds[3] - inset};
        });
    }

    private static void release(ClientGameTestContext context, HudEditorInput mouse, Target target, boolean resize) {
        int before = context.computeOnClient(client -> HudEditorProbe.batchCaptures);
        mouse.release(context);
        context.runOnClient(client -> {
            render(client, 3);
            check(!target.interaction(false) && !target.interaction(true) && HudStateProbe.selected() == null && transform() == null,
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
        for (int frame = 0; frame < frames; frame++) HudNativeTestAccess.render(client);
    }

    private static HudCachedTransform transform() { return HudStateProbe.transform(); }
    private static HudBuffer editedBuffer() { return HudStateProbe.editedBuffer(); }

    private static String pipelineState() {
        return " recording="+vorga.phazeclient.api.system.gfx.PhazeGfx.isRecording()
                +" capture="+PhazeOffscreen.capturing()+" pending="+GuiBatch.hasPending()
                +" scissor="+vorga.phazeclient.api.system.shape.batched.GuiClipState.isEnabled();
    }

    private static float[] bounds(Target target) {
        return HudStateProbe.bounds(target.module());
    }

    private static HudAnimationRefreshClock batchClock() {
        return (HudAnimationRefreshClock) field(BatchedHudBuffer.class, "refreshClock", BatchedHudBuffer.INSTANCE);
    }

    private static void parkBatch() {
        batchClock().captured(System.nanoTime() + 60_000_000_000L);
    }

    private static long crc(PhazeOffscreen framebuffer) {
        byte[] pixels = vorga.phazeclient.testsupport.ClientGpu.readRgba(framebuffer);
        CRC32 crc = new CRC32();
        crc.update(pixels);
        return crc.getValue();
    }

    private static boolean hasAlpha(PhazeOffscreen framebuffer, float[] rectangle) {
        int left = Math.clamp((int) Math.floor(rectangle[0]), 0, framebuffer.width());
        int top = Math.clamp((int) Math.floor(rectangle[1]), 0, framebuffer.height());
        int right = Math.clamp((int) Math.ceil(rectangle[0] + rectangle[2]), left, framebuffer.width());
        int bottom = Math.clamp((int) Math.ceil(rectangle[1] + rectangle[3]), top, framebuffer.height());
        if (right == left || bottom == top) return false;
        byte[] pixels = vorga.phazeclient.testsupport.ClientGpu.readRgba(framebuffer);
        int width = framebuffer.width();
        int height = framebuffer.height();
        for (int y = top; y < bottom; y++) {
            int glY = height - 1 - y;
            for (int x = left; x < right; x++) {
                if (pixels[(glY * width + x) * 4 + 3] != 0) return true;
            }
        }
        return false;
    }

    private record Frozen(HudEditorProbe.Counts counts, HudCachedTransform transform, PhazeOffscreen child, long crc) {
        static Frozen capture() {
            check(HudEditorClientTest.transform() != null && editedBuffer().hasContent(), "selected capture publishes pixels with their transform");
            parkBatch();
            return new Frozen(HudEditorProbe.counts(), HudEditorClientTest.transform(), HudEditorProbe.childFramebuffer,
                    HudEditorClientTest.crc(HudEditorProbe.childFramebuffer));
        }

        void assertUnchanged() {
            check(counts.equals(HudEditorProbe.counts()), "mouse/display frames do not recapture content, items, entity models or blur masks");
            check(transform == HudEditorClientTest.transform(), "live input never overwrites a cached image's published transform");
            check(child == HudEditorProbe.childFramebuffer && crc == HudEditorClientTest.crc(child), "drag/resize keeps the same FBO and pixels");
        }
    }

    private record Target(RectHudModule module) {
        static Target content(RectHudModule module) {
            check(module instanceof HudContent, module.getName() + " supplies panel content");
            return new Target(module);
        }
        boolean model() { return module instanceof PaperDoll; }
        String label() { return module.getVisibleName(); }
        float scale() { return module.getHudScale(); }
        boolean interaction(boolean resize) {
            return resize ? HudStateProbe.resizing(module) : HudStateProbe.dragging(module);
        }
    }

    private record SavedState(JsonObject config, String language, Screen screen, int width, int height, int guiScale,
                              int viewDistance, boolean hidden, boolean pause, Consumer<Setting> settings, Consumer<Module> modules) {
        @SuppressWarnings("unchecked")
        static SavedState capture(Minecraft client) {
            return new SavedState(((JsonObject) invoke(ConfigManager.getInstance(), "buildCurrentConfigJson", new Class<?>[0])).deepCopy(),
                    Theme.getInstance().language.getSelected(), client.gui.screen(), client.getWindow().getWidth(), client.getWindow().getHeight(),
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
                HudNativeTestAccess.setHudHidden(client, hidden);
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
