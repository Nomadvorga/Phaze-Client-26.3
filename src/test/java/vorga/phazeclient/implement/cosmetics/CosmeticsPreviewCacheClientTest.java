package vorga.phazeclient.implement.cosmetics;

import com.google.gson.GsonBuilder;
import jdk.jfr.Configuration;
import jdk.jfr.Recording;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.DeltaTracker;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.Difficulty;
import vorga.phazeclient.base.util.input.KeyCodes;
import org.lwjgl.opengl.GL11C;
import vorga.phazeclient.api.system.animation.Direction;
import vorga.phazeclient.api.system.animation.FrameRepaint;
import vorga.phazeclient.api.system.shape.batched.GuiDrawStats;
import vorga.phazeclient.benchmark.world.WorldRenderFrameSampler;
import vorga.phazeclient.implement.features.modules.client.Theme;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.menu.MenuChar;
import vorga.phazeclient.implement.menu.MenuKey;
import vorga.phazeclient.implement.menu.MenuUiSettings;
import vorga.phazeclient.implement.menu.components.implement.category.CategoryComponent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import vorga.phazeclient.implement.menu.components.implement.other.CosmeticsViewComponent;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

public final class CosmeticsPreviewCacheClientTest implements FabricClientGameTest {
    public static volatile WorldRenderFrameSampler sampler;
    public static int specialPreparations;
    private static long testMenuTime = Long.MIN_VALUE;

    public static long menuTime() {
        return testMenuTime == Long.MIN_VALUE ? System.nanoTime() : testMenuTime;
    }

    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(client -> {
            try (var pass = new CosmeticWorldPass(client)) {
                for (boolean improved : new boolean[]{false, true}) {
                    var empty = new net.minecraft.client.renderer.SubmitNodeStorage();
                    empty.setUseImprovedTransparency(improved);
                    pass.draw(empty, null);
                    empty.order(3);
                    pass.draw(empty, null, true);
                }
            }
            System.out.println("Empty cosmetic passes skipped without a render target, with both transparency modes and outlines");
        });
        var world = context.worldBuilder().adjustSettings(creator -> {
            creator.setName("Phaze cosmetics preview cache checks");
            creator.setSeed("47450620261202");
            creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            creator.setDifficulty(Difficulty.PEACEFUL);
        }).create();
        CosmeticsState cosmetics = CosmeticsState.getInstance();
        try {
            world.getConnection().waitForChunksRender();
            if (Boolean.getBoolean("phaze.cosmetics.benchmark")) {
                benchmark(context);
                return;
            }
            context.runOnClient(client -> {
                CosmeticCatalogClientComparison.verifyLighting(client.gameDirectory.toPath());
                MenuScreen.INSTANCE.openGui();
                MenuScreen.INSTANCE.animation.setDirectionAndFinish(Direction.FORWARDS);
                MenuScreen.INSTANCE.openCosmeticsView();
                require(cosmetics.isAvailable(CosmeticsState.DEFAULT_WING), "Missing bundled wing fixture");
                set(get(view(), "ui"), "previewSelection", CosmeticsState.DEFAULT_WING);
            });
            context.waitFor(client -> {
                CosmeticPreviewFrame frame = frame(view());
                return frame != null && frame.rasters() > 0;
            });
            // Player selection does not scroll the localized catalog. Check a visible card
            // while still exercising the default wings on the player and the full catalog.
            String firstCard = context.computeOnClient(client -> {
                var items = catalogItems(view());
                require(!items.isEmpty(), "Missing cosmetic catalog");
                String id = (String) get(items.getFirst(), "id");
                require(cosmetics.isAvailable(id), "Missing first catalog fixture: " + id);
                return id;
            });
            // Uploading the first card does not finish asynchronous loading of the rest.
            var queue = (CosmeticPrewarmQueue<?, ?>) get(null, CosmeticsRenderer.class, "PREWARMED");
            context.waitFor(client -> {
                synchronized (queue) {
                    return ((Map<?, ?>) get(queue, "pending")).isEmpty()
                            && CosmeticGuiElementRenderer.hasCachedThumbnail(firstCard);
                }
            });
            context.waitTicks(40);
            context.runOnClient(client -> {
                CosmeticsViewComponent view = view();
                require(CosmeticGuiElementRenderer.hasCachedThumbnail(firstCard),
                        "Visible catalog thumbnail lost after warmup: " + firstCard);
                int rendererCount = (int) get(null, CosmeticGuiElementRenderer.class, "rendererCount");
                Map<?, ?> thumbnails = (Map<?, ?>) get(null, CosmeticGuiElementRenderer.class, "thumbnails");
                Map<?, ?> retained = new LinkedHashMap<>(thumbnails);
                var retainedBuffers = new ArrayList<com.mojang.renderpearl.api.buffers.GpuBuffer>();
                for (Object thumbnail : retained.values()) {
                    Object projection = get(thumbnail, net.minecraft.client.gui.render.pip.PictureInPictureRenderer.class, "projectionMatrixBuffer");
                    var buffer = (com.mojang.renderpearl.api.buffers.GpuBuffer) get(projection, "buffer");
                    require(!buffer.isClosed(), "Retained thumbnail owns a live native projection buffer");
                    retainedBuffers.add(buffer);
                }
                var pooled = new CosmeticGuiElementRenderer();
                require((int) get(null, CosmeticGuiElementRenderer.class, "rendererCount") == rendererCount + 1,
                        "A successfully constructed native renderer owns one shared cache lease");
                Object projection = get(pooled, net.minecraft.client.gui.render.pip.PictureInPictureRenderer.class, "projectionMatrixBuffer");
                var nativeBuffer = (com.mojang.renderpearl.api.buffers.GpuBuffer) get(projection, "buffer");
                require(!nativeBuffer.isClosed(), "Temporary renderer has a live native projection buffer");
                pooled.close();
                require(nativeBuffer.isClosed()
                                && (int) get(null, CosmeticGuiElementRenderer.class, "rendererCount") == rendererCount,
                        "First close releases its native projection buffer and its one shared cache lease");
                pooled.close();
                require(retainedBuffers.stream().noneMatch(com.mojang.renderpearl.api.buffers.GpuBuffer::isClosed)
                                && nativeBuffer.isClosed()
                                && (int) get(null, CosmeticGuiElementRenderer.class, "rendererCount") == rendererCount
                                && thumbnails.equals(retained)
                                && CosmeticGuiElementRenderer.hasCachedThumbnail(firstCard),
                        "Closing a temporary Fabric renderer discarded shared catalog thumbnails");
                waitForFrozenCatalog(client);
                CosmeticPreviewFrame frame = frame(view);
                require(frame != null, "Missing native preview session");
                long captures = frame.revision(), rasters = frame.rasters(), composites = frame.composites();
                int preparations = specialPreparations;
                Object warmRenderer = get(null, CosmeticPlayerPreviewRenderer.class, "active");
                Object warmTarget = get(warmRenderer, "cached");
                long catalogRasters = (long) get(null, CosmeticGuiElementRenderer.class, "rasterCount");
                checkMenuReplay(client);
                require(frame.revision() == captures && frame.rasters() == rasters,
                        "Idle menu replay captured/rasterised the unchanged entity");
                require(frame.composites() - composites == 259, "Preview was lost or duplicated between menu layers");
                require((long) get(null, CosmeticGuiElementRenderer.class, "rasterCount") == catalogRasters,
                        "Frozen catalog cards repeated their 3D raster, before=" + catalogRasters
                                + ", after=" + get(null, CosmeticGuiElementRenderer.class, "rasterCount"));
                require(specialPreparations == preparations,
                        "Idle menu replay repeated vanilla GUI entity preparation");

                float yaw = (float) get(get(view, "ui"), "previewYaw");
                set(get(view, "ui"), "previewYaw", yaw + 31);
                vorga.phazeclient.implement.cosmetics.CosmeticTestRender.renderFrame(client);
                require(frame.revision() > captures && frame.rasters() > rasters, "Rotation did not invalidate immediately");
                set(get(view, "ui"), "previewYaw", yaw);
                require(specialPreparations == preparations, "Rotation repeated vanilla GUI entity preparation");
                require(get(null, CosmeticPlayerPreviewRenderer.class, "active") == warmRenderer
                                && get(warmRenderer, "cached") == warmTarget,
                        "Rotation replaced the live native preview target instead of rerasterising its owned cache");
                Object cache = get(get(null, CosmeticPlayerPreviewRenderer.class, "active"), "cached");
                int rasterWidth = (int) get(cache, "width"), rasterHeight = (int) get(cache, "height");
                require(rasterWidth <= 768 && rasterHeight <= 768,
                        "Preview target exceeded its resolution budget");
                var rasterKey = (CosmeticPlayerPreviewRenderer.RasterKey) get(get(null,CosmeticPlayerPreviewRenderer.class,"active"), "renderedKey");
                int physicalWidth = rasterKey.width() * client.getWindow().getGuiScale();
                int physicalHeight = rasterKey.height() * client.getWindow().getGuiScale();
                require(Math.max(rasterWidth, rasterHeight) >= Math.min(768, Math.max(physicalWidth, physicalHeight)),
                        "Player preview is still magnifying a low-resolution target");

                ItemStack hand = client.player.getMainHandItem().copy();
                Pose pose = client.player.getPose();
                HumanoidArm arm = client.player.getMainArm();
                try {
                    long before = frame.revision();
                    client.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE));
                    vorga.phazeclient.implement.cosmetics.CosmeticTestRender.renderFrame(client);
                    require(frame.revision() > before, "Equipment did not invalidate");
                    before = frame.revision();
                    client.player.setMainArm(arm == HumanoidArm.LEFT ? HumanoidArm.RIGHT : HumanoidArm.LEFT);
                    vorga.phazeclient.implement.cosmetics.CosmeticTestRender.renderFrame(client);
                    require(frame.revision() > before, "Player appearance did not invalidate");
                    before = frame.revision();
                    client.player.setPose(Pose.CROUCHING);
                    vorga.phazeclient.implement.cosmetics.CosmeticTestRender.renderFrame(client);
                    require(frame.revision() > before && client.player.getPose() == Pose.CROUCHING,
                            "Pose did not invalidate or preview changed the actual player's pose");
                } finally {
                    client.player.setItemInHand(InteractionHand.MAIN_HAND, hand);
                    client.player.setPose(pose);
                    client.player.setMainArm(arm);
                }
                long beforeReload = frame.revision();
                require(specialPreparations == preparations, "Appearance changes repeated vanilla GUI entity preparation");
                CosmeticPreviewResources.invalidate();
                vorga.phazeclient.implement.cosmetics.CosmeticTestRender.renderFrame(client);
                require(frame.revision() > beforeReload, "Resource generation did not invalidate");

                MenuScreen.INSTANCE.closeCosmeticsView();
                require(!frame.isOpen() && frame(view) == null, "Page close retained its CPU session");
                require(get(null, CosmeticPlayerPreviewRenderer.class, "active") == null,
                        "Page close retained the native target/projection owner");
                verifyCategoryClicks(client);
                MenuScreen.INSTANCE.openCosmeticsView();
                vorga.phazeclient.implement.cosmetics.CosmeticTestRender.renderFrame(client);
                require(frame(view) != null && frame(view) != frame, "Page reopen reused a closed owner");
                verifySearch();
                System.out.println("Cosmetics preview client checks passed: 259 quads, 0 player captures, 0 rasters; immediate invalidation and close/reopen");
            });
            System.out.println("Cosmetics preview cache screenshot: " + context.takeScreenshot("cosmetics-preview-cache"));
            long[] animationBefore = context.computeOnClient(client -> new long[]{frame(view()).revision(), frame(view()).rasters()});
            context.waitTicks(4);
            context.runOnClient(client -> require(frame(view()).revision() > animationBefore[0]
                            && frame(view()).rasters() > animationBefore[1],
                    "Advancing game ticks did not animate the retained player preview"));
            long[] beforeWingChange = new long[2];
            context.runOnClient(client -> {
                require(cosmetics.isAvailable("angel_wings"), "Missing bundled Angel Wings fixture");
                CosmeticPreviewFrame frame = frame(view());
                beforeWingChange[0] = frame.revision();
                beforeWingChange[1] = frame.rasters();
                set(get(view(), "ui"), "previewSelection", "angel_wings");
            });
            context.waitFor(client -> frame(view()).revision() > beforeWingChange[0]
                    && frame(view()).rasters() > beforeWingChange[1]);
            context.waitTicks(20);
            System.out.println("Angel Wings preview screenshot: " + context.takeScreenshot("cosmetics-angel-wings"));
            context.getInput().resizeWindow(1920, 1080);
            context.runOnClient(client -> client.options.guiScale().set(2));
            context.waitTicks(10);
            System.out.println("1080p preview screenshot: " + context.takeScreenshot("cosmetics-preview-1080p"));
            CosmeticItemIconClientComparison.verify(context);
            CosmeticCatalogClientComparison.verify(context);
        } finally {
            context.runOnClient(client -> {
                MenuScreen.INSTANCE.closeCosmeticsView();
                client.gui.setScreen(null);
            });
            world.close();
        }
    }

    // 128 wall-clock frames could span multiple mandatory 250 ms refreshes on a slower machine.
    // Keep rendering actual frames but advance only the menu cache clock at known intervals.
    private static void checkMenuReplay(net.minecraft.client.Minecraft client) {
        long start = System.nanoTime();
        MenuReplayTrace trace = new MenuReplayTrace();
        try {
            testMenuTime = start;
            FrameRepaint.invalidate();
            trace.render(client, "initial");
            int replays = GuiDrawStats.menuReplays, captures = GuiDrawStats.menuCaptures;
            for (int i = 1; i <= 128; i++) {
                testMenuTime = start + i * 1_000_000L;
                trace.render(client, "1ms/" + i + "");
            }
            require(GuiDrawStats.menuReplays - replays == 128 && GuiDrawStats.menuCaptures == captures,
                    "Frozen catalog repainted within 128 ms, replays=" + (GuiDrawStats.menuReplays - replays));
            testMenuTime = start + 249_999_999L;
            trace.render(client, "before250ms");
            require(GuiDrawStats.menuReplays - replays == 129, "Menu expired before 250 ms");
            testMenuTime++;
            trace.render(client, "at250ms");
            require(GuiDrawStats.menuCaptures - captures == 1, "Menu did not refresh at 250 ms");

            replays = GuiDrawStats.menuReplays;
            captures = GuiDrawStats.menuCaptures;
            for (int i = 1; i <= 128; i++) {
                testMenuTime += 25_000_000L;
                trace.render(client, "40fps/" + i + "");
                require(GuiDrawStats.menuCaptures - captures == i / 10
                                && GuiDrawStats.menuReplays - replays == i - i / 10,
                        "Unexpected repaint at simulated 40 FPS, frame=" + i
                                + ", captures=" + (GuiDrawStats.menuCaptures - captures)
                                + ", replays=" + (GuiDrawStats.menuReplays - replays));
            }
            System.out.println("Cosmetics menu replay passed: 128/128 at 1 ms, 116/128 at 25 ms, 12 idle refreshes");
        } catch (AssertionError failure) {
            trace.failed(failure);
            throw failure;
        } finally {
            testMenuTime = Long.MIN_VALUE;
            FrameRepaint.invalidate();
        }
    }

    /** Failure-only observations: never call animation output or mutate a cache/service/clock. */
    private static final class MenuReplayTrace {
        private final java.util.ArrayDeque<Map<String, Object>> frames = new java.util.ArrayDeque<>();
        private final java.util.List<Map<String, Object>> captures = new ArrayList<>();
        private Map<String, Object> previous;

        void render(net.minecraft.client.Minecraft client, String step) {
            Map<String, Object> before = snapshot(client);
            CosmeticTestRender.renderFrame(client);
            Map<String, Object> after = snapshot(client);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("step", step);
            row.put("betweenFrames", delta(previous, before));
            row.put("duringRender", delta(before, after));
            row.put("before", before);
            row.put("after", after);
            frames.addLast(row);
            if (frames.size() > 12) frames.removeFirst();
            if (!java.util.Objects.equals(before.get("stats.captures"), after.get("stats.captures")))
                captures.add(row);
            previous = after;
        }

        void failed(AssertionError failure) {
            System.err.println("COSMETIC_MENU_REPLAY_DIAGNOSTIC " + new com.google.gson.Gson().toJson(
                    Map.of("failure", failure.getMessage(), "captureFrames", captures, "lastFrames", frames)));
        }

        private static Map<String, Object> delta(Map<String, Object> before, Map<String, Object> after) {
            Map<String, Object> changed = new LinkedHashMap<>();
            for (var entry : after.entrySet()) {
                Object old = before == null ? null : before.get(entry.getKey());
                if (!java.util.Objects.equals(old, entry.getValue()))
                    changed.put(entry.getKey(), String.valueOf(old) + " -> " + entry.getValue());
            }
            return changed;
        }

        private static Map<String, Object> snapshot(net.minecraft.client.Minecraft client) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("clock.menu", menuTime());
            row.put("clock.wallNanos", System.nanoTime());
            row.put("clock.wallMillis", System.currentTimeMillis());
            row.put("stats.captures", GuiDrawStats.menuCaptures);
            row.put("stats.replays", GuiDrawStats.menuReplays);
            row.put("repaint.version", FrameRepaint.version());
            row.put("repaint.deadline", FrameRepaint.deadline());
            try {
                MenuScreen menu = MenuScreen.INSTANCE;
                Object cache = get(menu, "frameCache"), state = get(cache, "state");
                fields(row, "cache.", cache, "resourceVersion", "cursorShape", "cursorPriority");
                fields(row, "state.", state, "key", "version", "epoch", "repaintAtNanos", "liveUntilNanos", "valid", "settling");
                row.put("generation.menu", ((java.util.concurrent.atomic.AtomicLong) get(null,
                        vorga.phazeclient.implement.menu.MenuFrameCache.class, "resources")).get());
                row.put("generation.preview", CosmeticPreviewResources.revision());
                Object target = get(cache, "target");
                row.put("target.identity", identity(target));
                if (target != null) {
                    for (String name : new String[]{"main", "color", "depth"})
                        row.put("target." + name, identity(get(target, name)));
                    fields(row, "target.", target, "width", "height", "scaledWidth", "scaledHeight", "guiScale");
                    row.put("target.matrix", String.valueOf(get(target, "matrix")));
                    row.put("target.clip", String.valueOf(get(target, "clip")));
                }
                for (String layer : new String[]{"under", "over"}) {
                    Object framebuffer = get(get(cache, layer), "target");
                    row.put("target." + layer, identity(framebuffer));
                    if (framebuffer instanceof com.mojang.blaze3d.pipeline.RenderTarget buffer) {
                        row.put("target." + layer + ".color", identity(buffer.getColorTextureView()));
                        row.put("target." + layer + ".depth", identity(buffer.getDepthTextureView()));
                    }
                }
                var nativeTarget = client.gameRenderer.mainRenderTarget();
                row.put("native.target", identity(nativeTarget));
                row.put("native.color", identity(nativeTarget.getColorTextureView()));
                row.put("native.depth", identity(nativeTarget.getDepthTextureView()));
                var window = client.getWindow();
                row.put("window.physical", window.getWidth() + "x" + window.getHeight());
                row.put("window.scaled", window.getGuiScaledWidth() + "x" + window.getGuiScaledHeight());
                row.put("window.guiScale", window.getGuiScale());
                row.put("key.rawMouseX", client.mouseHandler.xpos());
                row.put("key.rawMouseY", client.mouseHandler.ypos());
                row.put("key.nativeMouseX", (int) client.mouseHandler.getScaledXPos(window));
                row.put("key.nativeMouseY", (int) client.mouseHandler.getScaledYPos(window));
                fields(row, "key.", menu, "x", "y", "width", "height", "overlayRenderScale", "category", "menuDragging", "startupWarmup");
                row.put("key.guiScale", MenuUiSettings.getInstance().getGuiScale());
                row.put("key.activeTopTab", menu.activeTopTab().name());
                // Read the raw animation state; getOutputFloat() itself requests repaint.
                animation(row, "key.menuAnimation.", menu.animation);
                Object detail = get(menu, "moduleDetailComponent");
                row.put("key.module", identity(get(detail, "module")));
                animation(row, "key.detailAnimation.", (vorga.phazeclient.api.system.animation.Animation) get(detail, "openAnimation"));
                fields(row, "key.configs.", get(menu, "configsView"), "open");
                fields(row, "key.cosmetics.", get(view(), "ui"), "open");
                row.put("key.catalogAnimationFrame", view().catalogAnimationFrame());
                Object messengerView = get(menu, "messengerView");
                animation(row, "key.messengerAnimation.", (vorga.phazeclient.api.system.animation.Animation) get(messengerView, "pageAnimation"));
                row.put("key.messengerPaintOpen", get(get(messengerView, "paint"), "open"));
                // Re-evaluate the real production key only when its animation readers cannot
                // request repaint and its detail reader cannot close a locked module.
                var messengerAnimation = (vorga.phazeclient.api.system.animation.Animation) get(messengerView, "pageAnimation");
                if (menu.animation.isDone() && messengerAnimation.isDone() && get(detail, "module") == null) {
                    float zoom = MenuUiSettings.getInstance().getGuiScale();
                    float cx = menu.x + menu.width / 2.0F, cy = menu.y + menu.height / 2.0F;
                    int mx = (int) Math.round((double) (cx + (menu.toOverlayCoordinate((int) client.mouseHandler.getScaledXPos(window)) - cx) / zoom));
                    int my = (int) Math.round((double) (cy + (menu.toOverlayCoordinate((int) client.mouseHandler.getScaledYPos(window)) - cy) / zoom));
                    float scale = get(menu.animation, vorga.phazeclient.api.system.animation.Animation.class, "direction") == Direction.FORWARDS
                            ? ((Number) get(menu.animation, vorga.phazeclient.api.system.animation.Animation.class, "value")).floatValue() : 0.0F;
                    var method = MenuScreen.class.getDeclaredMethod("frameCacheKey", int.class, int.class, float.class, float.class, float.class);
                    method.setAccessible(true);
                    row.put("key.mouseX", mx);
                    row.put("key.mouseY", my);
                    row.put("key.scaleAnimation", scale);
                    row.put("key.alphaAnimation", scale * scale);
                    row.put("key.recomputed", method.invoke(menu, mx, my, zoom, scale, scale * scale));
                }
                var messenger = vorga.phazeclient.base.util.MessengerService.getInstance();
                row.put("key.messenger.messagesVersion", messenger.messagesVersion());
                row.put("key.messenger.statusChangedAt", messenger.getStatusChangedAt());
                row.put("key.messenger.status", messenger.getStatus());
                row.put("key.messenger.conversations", identity(messenger.getConversations()));
                row.put("key.messenger.groups", identity(messenger.getGroups()));
                row.put("key.messenger.requests", identity(messenger.getRequests()));
                row.put("key.messenger.outgoingRequests", identity(messenger.getOutgoingRequests()));
                row.put("key.messenger.groupInvites", identity(messenger.getGroupInvites()));
            } catch (ReflectiveOperationException | RuntimeException | AssertionError diagnosticFailure) {
                row.put("diagnostic.error", diagnosticFailure.toString());
            }
            row.put("repaint.deadlineAfterSnapshot", FrameRepaint.deadline());
            row.put("repaint.versionAfterSnapshot", FrameRepaint.version());
            return row;
        }

        private static void animation(Map<String, Object> row, String prefix,
                                      vorga.phazeclient.api.system.animation.Animation animation) {
            Class<?> type = vorga.phazeclient.api.system.animation.Animation.class;
            for (String name : new String[]{"ms", "value", "direction"})
                row.put(prefix + name, String.valueOf(get(animation, type, name)));
            row.put(prefix + "done", animation.isDone());
            row.put(prefix + "startMillis", get(get(animation, type, "counter"), "time"));
        }

        private static void fields(Map<String, Object> row, String prefix, Object object, String... names) {
            for (String name : names) row.put(prefix + name, String.valueOf(get(object, name)));
        }

        private static String identity(Object value) {
            return value == null ? "null" : value.getClass().getName() + "@" + Integer.toHexString(System.identityHashCode(value));
        }
    }

    private static void waitForFrozenCatalog(net.minecraft.client.Minecraft client) {
        // A tick can change more thumbnails than fit into three raster budgets.
        // Keep game time frozen until the pending work actually drains.
        long stableSince = System.nanoTime();
        long deadline = stableSince + 2_000_000_000L;
        long count = (long) get(null, CosmeticGuiElementRenderer.class, "rasterCount");
        int stableFrames = 0;
        do {
            // A cached menu may replay a previous per-card animation phase. Submit the
            // current frozen pose during warmup only, then test normal replay untouched.
            FrameRepaint.invalidate();
            vorga.phazeclient.implement.cosmetics.CosmeticTestRender.renderFrame(client);
            long current = (long) get(null, CosmeticGuiElementRenderer.class, "rasterCount");
            if (current != count) {
                count = current;
                stableSince = System.nanoTime();
                stableFrames = 0;
            } else if (++stableFrames >= 8 && System.nanoTime() - stableSince >= 3 * CosmeticCatalogAnimation.BUDGET_NANOS) {
                return;
            }
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Frozen catalog never finished rasterizing, count=" + count);
    }

    private static java.util.List<?> catalogItems(CosmeticsViewComponent view) {
        try {
            var ui = get(view, "ui");
            var catalog = ui.getClass().getDeclaredMethod("items");
            catalog.setAccessible(true);
            return (java.util.List<?>) catalog.invoke(ui);
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    private static void verifySearch() {
        MenuScreen menu = MenuScreen.INSTANCE;
        var view = view();
        try {
            var layout = CosmeticsViewComponent.class.getDeclaredMethod("layout");
            layout.setAccessible(true);
            Object search = get(layout.invoke(view), "search");
            Object filter = get(get(view, "ui"), "search");
            double scale = (float) get(menu, "overlayRenderScale");
            double zoom = MenuUiSettings.getInstance().getGuiScale();
            double cx = menu.x + menu.width * .5, cy = menu.y + menu.height * .5;
            double x = (float) get(search, "x") + (float) get(search, "width") * .5;
            double y = (float) get(search, "y") + (float) get(search, "height") * .5;
            var click = new MouseButtonEvent(scale * (cx + (x - cx) * zoom), scale * (cy + (y - cy) * zoom), new MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0));
            menu.mouseClicked(click, false);
            menu.mouseReleased(click);
            require((boolean) get(filter, "focused"), "MouseButtonEvent did not focus cosmetics search");
            for (char c : "Крылья".toCharArray()) menu.charTyped(new vorga.phazeclient.implement.menu.MenuChar(c, 0));
            require("Крылья".equals(get(filter, "query")), "Cyrillic input lost");
            var selectAll = new vorga.phazeclient.implement.menu.MenuKey(KeyCodes.KEY_A, 0, KeyCodes.MOD_CONTROL);
            var backspace = new vorga.phazeclient.implement.menu.MenuKey(KeyCodes.KEY_BACKSPACE, 0, 0);
            menu.keyPressed(selectAll);
            for (char c : "angel_wingsx".toCharArray()) menu.charTyped(new vorga.phazeclient.implement.menu.MenuChar(c, 0));
            require(catalogItems(view).isEmpty(), "Invalid query still matched");
            menu.keyPressed(backspace);
            var matches = catalogItems(view);
            require(matches.stream().anyMatch(item -> "angel_wings".equals(get(item, "id")))
                    && "angel_wings".equals(get(filter, "query")), "Backspace did not restore Angel Wings");
            menu.keyPressed(new vorga.phazeclient.implement.menu.MenuKey(KeyCodes.KEY_ESCAPE, 0, 0));
            require(!(boolean) get(filter, "focused") && view.isOpen(), "Escape did not release search focus");
            menu.keyPressed(new vorga.phazeclient.implement.menu.MenuKey(KeyCodes.KEY_F, 0, KeyCodes.MOD_CONTROL));
            menu.keyPressed(selectAll);
            menu.keyPressed(backspace);
            menu.keyPressed(new vorga.phazeclient.implement.menu.MenuKey(KeyCodes.KEY_ENTER, 0, 0));
            require("".equals(get(filter, "query")) && !(boolean) get(filter, "focused"), "Search did not clear");
            System.out.println("Cosmetics search passed: click, Cyrillic, selection, filtering, backspace, Escape, Ctrl+F, Enter");
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    private static void verifyCategoryClicks(net.minecraft.client.Minecraft client) {
        MenuScreen menu = MenuScreen.INSTANCE;
        var tabs = (java.util.List<?>) get(get(menu, "categoryContainerComponent"), "categoryComponents");
        require(tabs.size() == 4, "Expected All, HUD, Utilities and Other");
        var left = new MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0);
        for (int index : new int[]{2, 3, 1, 0}) {
            vorga.phazeclient.implement.cosmetics.CosmeticTestRender.renderFrame(client);
            var tab = (CategoryComponent) tabs.get(index);
            double scale = (float) get(menu, "overlayRenderScale");
            double zoom = MenuUiSettings.getInstance().getGuiScale();
            double cx = menu.x + menu.width * .5, cy = menu.y + menu.height * .5;
            double x = scale * (cx + (tab.x + tab.width * .5 - cx) * zoom);
            double y = scale * (cy + (tab.y + tab.height * .5 - cy) * zoom);
            int oldX = menu.x, oldY = menu.y;
            menu.mouseClicked(new MouseButtonEvent(x, y, left), false);
            require(!(boolean) get(menu, "menuDragging"), "Tab started menu drag: " + tab.getCategory());
            var moved = new MouseButtonEvent(x + 30, y + 15, left);
            menu.mouseDragged(moved, 30, 15);
            menu.mouseReleased(moved);
            require(menu.category == tab.getCategory() && menu.x == oldX && menu.y == oldY,
                    "Failed to select tab without moving menu: " + tab.getCategory());
        }
        System.out.println("Category clicks passed: Utilities, Other, HUD, All; no menu drag");
    }

    private static void benchmark(ClientGameTestContext context) {
        context.getInput().resizeWindow(1920, 1080);
        context.runOnClient(client -> {
            client.options.pauseOnLostFocus = false;
            client.options.enableVsync().set(false);
            client.options.framerateLimit().set(260);
            client.options.renderDistance().set(2);
            client.options.guiScale().set(2);
            client.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
            client.gui.toastManager().clear();
        });
        context.getInput().setCursorPos(8, 8);
        var results = new ArrayList<Map<String, Object>>();
        try (Recording recording = new Recording(Configuration.getConfiguration("profile"))) {
            recording.start();
            for (String scene : new String[]{"mods", "cosmetics-static", "cosmetics-animated", "mods", "cosmetics-animated"}) {
                context.runOnClient(client -> {
                    client.getFramerateLimitTracker().onInputReceived();
                    org.lwjgl.sdl.SDLVideo.SDL_RaiseWindow(client.getWindow().handle());
                    MenuScreen.INSTANCE.openGui();
                    MenuScreen.INSTANCE.animation.setDirectionAndFinish(Direction.FORWARDS);
                    MenuScreen.INSTANCE.closeCosmeticsView();
                    if (!scene.equals("mods")) {
                        MenuScreen.INSTANCE.openCosmeticsView();
                        set(get(view(), "ui"), "previewSelection", CosmeticsState.DEFAULT_WING);
                    }
                });
                WorldRenderFrameSampler sample = new WorldRenderFrameSampler(3, 6, .1, 200_000);
                context.runOnClient(client -> {
                    GuiDrawStats.reset();
                    specialPreparations = 0;
                    sampler = sample;
                });
                long sceneStarted = System.nanoTime();
                context.waitFor(client -> sample.complete(), 4000);
                Map<String, Object> result = context.computeOnClient(client -> {
                    sampler = null;
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("scene", scene);
                    row.put("statistics", WorldRenderFrameSampler.statistics(sample.rawNanos()));
                    row.put("rawFrameIntervalsNanos", sample.rawNanos());
                    row.put("menuCapturesIncludingWarmup", GuiDrawStats.menuCaptures);
                    row.put("menuReplaysIncludingWarmup", GuiDrawStats.menuReplays);
                    row.put("previewGuiPreparationsIncludingWarmup", specialPreparations);
                    var frame = frame(view());
                    row.put("previewCapturesIncludingWarmup", frame == null ? 0 : frame.revision());
                    row.put("previewRastersIncludingWarmup", frame == null ? 0 : frame.rasters());
                    row.put("previewCompositesIncludingWarmup", frame == null ? 0 : frame.composites());
                    Object renderer = get(null, CosmeticPlayerPreviewRenderer.class, "active");
                    if (renderer != null) {
                        Object cache = get(renderer, "cached");
                        row.put("previewRasterWidth", get(cache, "width"));
                        row.put("previewRasterHeight", get(cache, "height"));
                    }
                    row.put("blurRadius", Theme.getInstance().blurRadius.getValue());
                    row.put("gpu", GL11C.glGetString(GL11C.GL_RENDERER));
                    row.put("focused", client.isWindowActive());
                    row.put("fpsLimitReason", client.getFramerateLimitTracker().getThrottleReason().name());
                    row.put("elapsedSecondsIncludingWarmup", (System.nanoTime() - sceneStarted) / 1e9);
                    return row;
                });
                results.add(result);
                System.out.println("COSMETICS_NORMAL_LOOP " + scene + " " + result.get("statistics")
                        + " captures=" + result.get("menuCapturesIncludingWarmup")
                        + " replays=" + result.get("menuReplaysIncludingWarmup")
                        + " rasters=" + result.get("previewRastersIncludingWarmup"));
            }
            recording.stop();
            var directory = context.computeOnClient(client -> client.gameDirectory.toPath());
            recording.dump(directory.resolve("cosmetics-performance.jfr"));
            Files.writeString(directory.resolve("cosmetics-performance.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                            "measurement", "normal client render HEAD intervals; Fabric GameTest synchronization included",
                            "results", results)));
        } catch (Exception failure) {
            throw new AssertionError("Cosmetics benchmark failed", failure);
        } finally {
            sampler = null;
        }
    }

    private static CosmeticsViewComponent view() {
        return (CosmeticsViewComponent) get(MenuScreen.INSTANCE, "cosmeticsView");
    }
    private static CosmeticPreviewFrame frame(CosmeticsViewComponent view) {
        return (CosmeticPreviewFrame) get(get(get(view, "loadout"), "playerPreview"), "previewFrame");
    }
    private static Object get(Object target, String name) { return get(target, target.getClass(), name); }
    private static Object get(Object target, Class<?> type, String name) {
        try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(target); }
        catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
    private static void set(Object target, String name, Object value) {
        try { Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value); }
        catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
