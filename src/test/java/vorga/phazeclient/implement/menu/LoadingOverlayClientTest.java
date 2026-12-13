package vorga.phazeclient.implement.menu;

import com.mojang.blaze3d.platform.NativeImage;
import vorga.phazeclient.api.system.gfx.PhazeGfx;
import vorga.phazeclient.api.system.gfx.PhazeCommand;
import java.util.ArrayList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.util.Util;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.packs.resources.ReloadInstance;
import vorga.phazeclient.implement.menu.loading.BootstrapLoadingRenderer;
import vorga.phazeclient.implement.menu.loading.StartupPreloader;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;



/** Exercises the real mixin with an incomplete reload, not a completed preview screen. */
public final class LoadingOverlayClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        Screen saved = context.computeOnClient(client -> client.gui.screen());
        boolean customLoading = MenuUiSettings.isCustomLoadingScreenEnabled();
        try {
            context.runOnClient(client -> MenuUiSettings.syncCustomLoadingScreenEnabled(true));
            verifyStartup(context);
            verifyReloadOverlays(context);
            for (boolean custom : new boolean[]{true, false}) {
                for (boolean startup : new boolean[]{true, false}) verifyFailureAndReplacement(context, custom, startup);
            }
            System.out.println("Loading overlay startup/reload MSDF/rounded pixels/phase visibility/lifecycle checks PASSED");
        } finally {
            context.runOnClient(client -> {
                MenuUiSettings.syncCustomLoadingScreenEnabled(customLoading);
                client.gui.setOverlay(null);
                client.gui.setScreen(saved);
            });
        }
    }

    private static void verifyStartup(ClientGameTestContext context) {
        TestReload reload = new TestReload();
        AtomicInteger callbacks = new AtomicInteger();
        LoadingOverlay overlay = context.computeOnClient(client -> {
            verifyRenderState();
            // Reinitialize programs and atlases with progress ZERO and a reload
            // that cannot complete. No font/shader readiness threshold can pass.
            BootstrapLoadingRenderer.close();
            LoadingOverlay result = new LoadingOverlay(client, reload, failure -> {
                check(failure.isEmpty(), "successful reload callback");
                callbacks.incrementAndGet();
            }, false);
            check(!startupOverlay(result), "later overlays never own startup preparation");
            field(result, "phaze$startupOverlay", true);
            client.gui.setScreen(null);
            client.gui.setOverlay(result);
            return result;
        });
        verifyFrames(context, overlay, reload, callbacks, true, "loading");
    }

    private static void verifyReloadOverlays(ClientGameTestContext context) {
        int generation = StartupPreloader.generation();
        var timings = StartupPreloader.timings();
        for (boolean fadeIn : new boolean[]{true, false}) {
            TestReload reload = new TestReload();
            AtomicInteger callbacks = new AtomicInteger();
            LoadingOverlay overlay = context.computeOnClient(client -> {
                LoadingOverlay result = new LoadingOverlay(client, reload, failure -> {
                    check(failure.isEmpty(), "ordinary reload succeeds");
                    callbacks.incrementAndGet();
                }, fadeIn);
                check(!startupOverlay(result), "ordinary reload does not own startup");
                field(result, "fadeIn", !fadeIn);
                check(!startupOverlay(result), "startup ownership retains the constructor flag");
                client.gui.setOverlay(result);
                return result;
            });
            verifyFrames(context, overlay, reload, callbacks, false, "reload-" + fadeIn);
            check(StartupPreloader.isComplete() && StartupPreloader.generation() == generation
                    && StartupPreloader.timings().equals(timings), "ordinary reload preserves startup preparation");
        }
    }

    private static void verifyFrames(ClientGameTestContext context, LoadingOverlay overlay, TestReload reload,
                                     AtomicInteger callbacks, boolean startup, String prefix) {
        for (float progress : new float[]{0, 0.5F, 1}) {
            context.runOnClient(client -> {
                reload.progress = progress;
                field(overlay, "currentProgress", progress);
            });
            String phase = progress == 0 ? "zero" : progress == 1 ? "full" : "half";
            String suffix = startup ? (progress == 0 ? "first-frame-zero" : phase + "-rounded") : phase + "-wide-no-phase";
            screenshot(context, prefix + "-" + suffix, progress, startup);
            check(callbacks.get() == 0, "incomplete reload does not invoke its callback");
        }
        context.runOnClient(client -> reload.complete = true);
        context.waitFor(client -> callbacks.get() > 0);
        context.runOnClient(client -> field(overlay, "fadeOutStart", Util.getMillis() - 1000L));
        context.waitFor(client -> client.gui.overlay() == null);
        check(callbacks.get() == 1, "completion callback fires exactly once and overlay closes");
    }

    private static void screenshot(ClientGameTestContext context, String name, float progress, boolean startup) {
        // setOverlay/progress changes run between frames; don't inspect the previous menu frame.
        context.waitTicks(2);
        Path screenshot = context.takeScreenshot(name);
        try (var input = Files.newInputStream(screenshot); NativeImage pixels = NativeImage.read(input)) {
            int w = pixels.getWidth(), h = pixels.getHeight();
            for (int[] corner : new int[][]{{2, 2}, {w - 3, 2}, {2, h - 3}, {w - 3, h - 3}}) {
                near(pixels.getPixel(corner[0], corner[1]), 0x4F9D76, 2, "opaque green background");
            }
            int whiteLogo = 0, minX = w, maxX = 0;
            int upper = 0, lower = 0;
            for (int y = (int) (h * 0.2F); y < h * 0.7F; y++) {
                for (int x = 0; x < w; x++) {
                    if (white(pixels.getPixel(x, y))) {
                        whiteLogo++;
                        if (y < h * 0.48F) upper++; else lower++;
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                    }
                }
            }
            check(whiteLogo > 200 && upper > 100 && lower > 30, "PHAZE and CLIENT visible at progress " + progress);
            check(Math.abs((minX + maxX) / 2.0F - w / 2.0F) < 5, "MSDF logo horizontally centered");
            float barWidth = startup ? BootstrapLoadingRenderer.barWidth(w) : BootstrapLoadingRenderer.reloadBarWidth(w);
            check(Math.abs(barWidth - w * (startup ? 0.26F : 0.52F)) <= 1.0F, "reload bar is twice as wide");
            float barHeight = Math.min(h, Math.max(6, Math.min(12, h * 0.009F)) + 4.0F);
            float left = (w - barWidth) / 2;
            float top = Math.min(h - barHeight, h * 0.82F);
            int cy = (int) (top + barHeight / 2);
            int statusPixels = 0;
            for (int y = (int) (h * 0.72F); y < top - 3; y++) {
                for (int x = 0; x < w; x++) if (white(pixels.getPixel(x, y))) statusPixels++;
            }
            check(startup ? statusPixels > 40 : statusPixels == 0, "only startup shows a phase");
            check(!white(pixels.getPixel((int) left - 3, cy)) && !white(pixels.getPixel((int) (left + barWidth) + 3, cy)),
                    "progress stays inside the expected bar width");
            if (progress == 0) {
                check(!white(pixels.getPixel(w / 2, cy)), "empty progress has no fabricated fill");
            } else {
                int filledMiddle = (int) (left + barWidth * progress / 2);
                check(white(pixels.getPixel(filledMiddle, cy)), "white shader fill");
                int corner = pixels.getPixel((int) Math.ceil(left), (int) Math.ceil(top));
                int center = pixels.getPixel(filledMiddle, cy);
                check(((corner >>> 16) & 255) + 30 < ((center >>> 16) & 255), "rounded shader clips corner, not a rectangle");
                if (progress < 1) {
                    check(!white(pixels.getPixel((int) (left + barWidth * 0.75F), cy)), "half progress leaves unfilled track");
                } else {
                    check(white(pixels.getPixel((int) (left + barWidth * 0.95F), cy)), "full progress reaches the end");
                }
            }
            System.out.println("Loading overlay screenshot: " + screenshot);
        } catch (IOException e) {
            throw new RuntimeException("Cannot inspect loading screenshot", e);
        }
    }

    private static void verifyRenderState() {
        var commands = new ArrayList<PhazeCommand>();
        var outer = PhazeGfx.record(commands);
        float[] color = PhazeGfx.getShaderColor().clone();
        try {
            BootstrapLoadingRenderer.render(854, 480, 0, 1);
            check(!commands.isEmpty(), "first bootstrap draw submits commands");
            commands.clear();
            BootstrapLoadingRenderer.renderReload(854, 480, 0.5F, 1);
            check(!commands.isEmpty(), "reload draw submits commands");
            check(java.util.Arrays.equals(color, PhazeGfx.getShaderColor()), "loading preserves the shader tint");
        } finally {
            check(PhazeGfx.record(outer) == commands, "loading preserves the active command list");
        }
    }

    private static void verifyFailureAndReplacement(ClientGameTestContext context, boolean custom, boolean startup) {
        AtomicInteger errors = new AtomicInteger();
        context.runOnClient(client -> {
            MenuUiSettings.syncCustomLoadingScreenEnabled(custom);
            int generation = StartupPreloader.generation();
            var timings = StartupPreloader.timings();
            TestReload failed = new TestReload();
            failed.failure = new IllegalStateException("Expected loading regression failure");
            failed.complete = true;
            LoadingOverlay replacement = new LoadingOverlay(client, new TestReload(), ignored -> {}, true);

            LoadingOverlay original = new LoadingOverlay(client, failed, failure -> {
                check(failure.orElseThrow() == failed.failure, "reload exception delivered to recovery callback");
                errors.incrementAndGet();
                client.gui.setOverlay(replacement);
            }, false);
            if (startup) field(original, "phaze$startupOverlay", true);
            client.gui.setOverlay(original);
            var draw = new GuiGraphicsExtractor(client, new GuiRenderState(), 0, 0);
            var outer = PhazeGfx.record(new ArrayList<>());
            try {
                original.extractRenderState(draw, 0, 0, 0);
                check(errors.get() == 0, "extraction leaves failure delivery to vanilla tick");
                original.tick();
                check(client.gui.overlay() == replacement, "recovery overlay is installed");
                original.extractRenderState(draw, 0, 0, 0);
                field(original, "fadeOutStart", Util.getMillis() - 3000L);
                original.extractRenderState(draw, 0, 0, 0);
                original.tick();
            } finally {
                PhazeGfx.record(outer);
            }
            check(errors.get() == 1, "failure callback fires once");
            check(client.gui.overlay() == replacement, "stale overlay cannot close recovery");
            check(StartupPreloader.generation() == generation && StartupPreloader.timings().equals(timings),
                    "a resource failure does not run optional startup preparation");
            client.gui.setOverlay(null);
        });
    }

    private static boolean startupOverlay(LoadingOverlay overlay) {
        try {
            Field flag = LoadingOverlay.class.getDeclaredField("phaze$startupOverlay");
            flag.setAccessible(true);
            return flag.getBoolean(overlay);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static boolean white(int color) {
        return ((color >>> 16) & 255) > 240 && ((color >>> 8) & 255) > 240 && (color & 255) > 240;
    }

    private static void near(int color, int expected, int tolerance, String message) {
        for (int shift : new int[]{0, 8, 16}) {
            check(Math.abs(((color >>> shift) & 255) - ((expected >>> shift) & 255)) <= tolerance, message);
        }
    }

    private static void field(LoadingOverlay overlay, String name, Object value) {
        try {
            Field field = LoadingOverlay.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(overlay, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot inspect overlay lifecycle: " + name, e);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class TestReload implements ReloadInstance {
        private volatile float progress;
        private volatile boolean complete;
        private RuntimeException failure;
        @Override public CompletableFuture<?> done() { return new CompletableFuture<>(); }
        @Override public float getActualProgress() { return progress; }
        @Override public boolean isDone() { return complete; }
        @Override public void checkExceptions() { if (failure != null) throw failure; }
    }
}
