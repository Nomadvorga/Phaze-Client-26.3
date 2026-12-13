package vorga.phazeclient.implement.menu;

import com.mojang.renderpearl.api.textures.GpuTexture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.PackType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Difficulty;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.system.cache.ClientAssetCache;
import vorga.phazeclient.api.system.cache.StartupCache;
import vorga.phazeclient.implement.menu.loading.StartupPreloader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.lwjgl.opengl.GL11C.*;

/** Run in an isolated game-test directory; the panorama fixture is created and removed by this test. */
public final class StartupCacheClientTest implements FabricClientGameTest {
    private static int checks;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        if (Boolean.getBoolean("phaze.test.remotePreviews")) {
            verifyRemotePreviews(context);
            return;
        }
        var saved = context.computeOnClient(client -> client.gui.screen());
        var cache = ClientAssetCache.get();
        var menu = MenuScreen.INSTANCE;
        var categoriesToMeasure = List.of(ModuleCategory.HUD, ModuleCategory.UTILITIES, ModuleCategory.OTHER, ModuleCategory.ALL);
        long initialReads = cache.hits() + cache.misses();
        boolean customLoading = MenuUiSettings.isCustomLoadingScreenEnabled();
        context.runOnClient(client -> {
            System.out.printf("[startup] stages=%s categories=%s hits=%d misses=%d writes=%d%n",
                    StartupPreloader.timings(), StartupPreloader.warmedCategories(), cache.hits(), cache.misses(), cache.writes());
            verifyPreparation();
            check(cache.directory().endsWith(Path.of("Phaze", "cache")), "cache is inside the game folder");
            check(!cache.build().startsWith("unstamped-"), "deterministic build fingerprint is packaged");
            String expectWarm = System.getProperty("phaze.startupCache.expectWarm");
            if ("true".equalsIgnoreCase(expectWarm)) {
                check(cache.hits() >= 8, "repeat launch restores fonts, atlas pixels and module order");
                check(cache.writes() == 0, "unchanged launch does not rewrite cached assets");
            } else if ("false".equalsIgnoreCase(expectWarm)) {
                check(cache.writes() >= 8, "cold launch builds the compact asset cache");
            } else {
                // The ordinary regression task deliberately reuses its isolated game folder.
                // Accept either a complete cold load or validated warm/partial-cache reuse;
                // the explicit property above keeps both strict launch modes available.
                check(cache.hits() + cache.writes() >= 8,
                        "launch restores or builds fonts, atlas pixels and module order");
                check(cache.misses() == cache.writes(), "every missing startup entry is rebuilt");
            }
            glFinish();
            long start = System.nanoTime();
            menu.openGui();
            check(menu.animation.getOutputFloat() < 0.25F, "first opening starts after startup warmup");
            client.renderFrame(true);
            glFinish();
            System.out.println("[startup] open ms=" + (System.nanoTime() - start) / 1e6);
            check(glGetError() == GL_NO_ERROR, "prewarmed GUI renders without GL errors");
        });
        context.waitFor(client -> menu.animation.getOutputFloat() > 0.1F);
        context.runOnClient(client -> check(menu.animation.getOutputFloat() < 1.0F,
                "first opening has intermediate animation frames"));
        context.waitFor(client -> menu.animation.isDone());
        context.runOnClient(client -> {
            check(cache.hits() + cache.misses() == initialReads, "first GUI open needs no new asset preparation");
            glFinish();
            for (var category : categoriesToMeasure) {
                long start = System.nanoTime();
                menu.setCategory(category);
                client.renderFrame(true);
                glFinish();
                System.out.println("[startup] " + category + " ms=" + (System.nanoTime() - start) / 1e6);
                check(cache.hits() + cache.misses() == initialReads, "first category switch needs no parsing: " + category);
                check(glGetError() == GL_NO_ERROR, "first category switch renders cleanly: " + category);
            }
        });
        context.takeScreenshot("startup-prewarmed-first-gui");
        context.runOnClient(client -> {
            client.gui.setScreen(saved);
            MenuScreen.INSTANCE.openGui();
            check(MenuScreen.INSTANCE.animation.getOutputFloat() < 0.25F, "reopening starts a fresh animation too");
            client.gui.setScreen(saved);
        });

        boolean dashCompat = Boolean.getBoolean("phaze.startupCache.dashCompat");
        if (dashCompat) {
            context.waitFor(client -> dashCacheSaved());
            check(dashCacheSaved(), "DashLoader's vanilla completion hook finishes saving its metadata");
        }

        Path fixture = context.computeOnClient(client -> createPanoramaFixture());
        String panoramaId = "custom:" + fixture.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        try {
            context.runOnClient(client -> {
                MenuPanoramaRegistry.reload();
                // This fixture was added after startup; prepare its own textures explicitly.
                for (Runnable task : MenuPanoramaRegistry.startupTextureTasks()) task.run();
            });
            // DashLoader's real-reload hooks are covered below, without synthetic ReloadInstances.
            for (boolean custom : dashCompat ? new boolean[0] : new boolean[]{true, false}) {
                AtomicInteger callbacks = new AtomicInteger();
                int generation = StartupPreloader.generation();
                var timings = StartupPreloader.timings();
                var categories = StartupPreloader.warmedCategories();
                context.runOnClient(client -> {
                    MenuUiSettings.syncCustomLoadingScreenEnabled(custom);
                    check(StartupPreloader.isComplete() && StartupPreloader.generation() == generation,
                            "later loading screens retain the completed startup state");
                    ReloadInstance complete = new ReloadInstance() {
                        public CompletableFuture<?> done() { return CompletableFuture.completedFuture(null); }
                        public float getActualProgress() { return 1; }
                        public boolean isDone() { return true; }
                        public void checkExceptions() { }
                    };
                    var overlay = new LoadingOverlay(client, complete, failure -> {
                        check(failure.isEmpty(), "ordinary reload succeeds");
                        callbacks.incrementAndGet();
                    }, false);
                    check(!(Boolean) field(overlay, "phaze$startupOverlay"), "a later overlay cannot show startup phases");
                    client.gui.setOverlay(overlay);
                    overlay.tick();
                    check(callbacks.get() == 1, "vanilla tick completes a later reload without startup work");
                });
                context.waitFor(client -> client.gui.overlay() == null);
                context.runOnClient(client -> {
                    verifyPreparation();
                    check(StartupPreloader.generation() == generation && StartupPreloader.timings().equals(timings)
                                    && StartupPreloader.warmedCategories().equals(categories),
                            "later overlays do not rerun or re-time preparation with custom loading " + custom);
                    check(callbacks.get() == 1, "exactly one vanilla completion callback with custom loading " + custom);
                    var panorama = MenuPanoramaRegistry.findById(panoramaId);
                    check(panorama.isCustom() && panorama.hasPreviewTexture(), "local panorama preview is ready");
                    check((Boolean) field(panorama, "facesLoaded"), "fixture faces remain uploaded after ordinary reload");
                    client.gui.setScreen(saved);
                });
            }
            verifyWorldReloads(context, panoramaId);
        } finally {
            context.runOnClient(client -> {
                MenuUiSettings.syncCustomLoadingScreenEnabled(customLoading);
                client.gui.setOverlay(null);
                client.gui.setScreen(saved);
                MenuPanoramaRegistry.deleteCustomPanorama(panoramaId);
            });
        }
        try (var paths = Files.walk(cache.directory())) {
            long size = paths.filter(Files::isRegularFile).mapToLong(path -> {
                try { return Files.size(path); } catch (IOException error) { throw new RuntimeException(error); }
            }).sum();
            check(size <= StartupCache.DEFAULT_BUDGET, "complete disk cache stays bounded");
            System.out.println("[Phaze startup check] cache bytes=" + size);
        } catch (IOException error) { throw new AssertionError(error); }
        System.out.println("Startup cache client checks passed: " + checks);
    }

    private static void verifyRemotePreviews(ClientGameTestContext context) {
        var presets = context.computeOnClient(client -> MenuPanoramaRegistry.getAllPresets().stream()
                .filter(MenuUiSettings.PanoramaDescriptor::isRemote).toList());
        check(!presets.isEmpty(), "remote presets available");
        var os = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        for (int phase = 0; phase < 3; phase++) {
            long start = System.nanoTime(), cpu = os.getProcessCpuTime();
            int ready = context.computeOnClient(client -> (int) presets.stream().filter(MenuUiSettings.PanoramaDescriptor::hasPreviewTexture).count());
            System.out.println("[preview] phase=" + phase + " ready=" + ready + "/" + presets.size());
            if (phase == 1) {
                while (System.nanoTime() - start < 90_000_000_000L) {
                    if (context.computeOnClient(client -> {
                        presets.forEach(MenuUiSettings.PanoramaDescriptor::previewTexture);
                        return presets.stream().allMatch(MenuUiSettings.PanoramaDescriptor::hasPreviewTexture);
                    })) break;
                    context.waitTicks(1);
                }
            } else context.waitTicks(100);
            long elapsed = System.nanoTime() - start;
            System.out.printf("[preview] seconds=%.2f CPU=%.2f%% heapMiB=%d%n", elapsed / 1e9,
                    100.0 * (os.getProcessCpuTime() - cpu) / elapsed / os.getAvailableProcessors(),
                    java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() >> 20);
        }
        check(context.computeOnClient(client -> presets.stream().allMatch(MenuUiSettings.PanoramaDescriptor::hasPreviewTexture)),
                "all remote previews uploaded");
    }

    private static void verifyPreparation() {
        check(StartupPreloader.isComplete(), "preloading finishes before the main menu is released");
        check(StartupPreloader.generation() == 1, "preparation has run once for this process");
        check(StartupPreloader.failures() == 0, "all preparation stages succeeded");
        check(StartupPreloader.timings().keySet().containsAll(Set.of("Font Loading", "Icon Loading",
                "Module Loading", "Panorama Loading", "GUI Loading", "Cache Finalizing")), "real preparation phases ran");
        check(StartupPreloader.warmedCategories().containsAll(Set.of(ModuleCategory.ALL, ModuleCategory.HUD,
                ModuleCategory.UTILITIES, ModuleCategory.OTHER)), "all four categories rendered before first open");
    }

    private record PanoramaState(Identifier id, AbstractTexture texture, GpuTexture gpu) { }

    private static void verifyWorldReloads(ClientGameTestContext context, String panoramaId) {
        var cache = ClientAssetCache.get();
        boolean customLoading = MenuUiSettings.isCustomLoadingScreenEnabled();
        Path pack;
        try {
            pack = context.computeOnClient(client -> Files.createTempDirectory(
                    client.getResourcePackDirectory(), "phaze-reload-regression-"));
        } catch (IOException error) { throw new AssertionError("Cannot create resource-pack fixture", error); }
        String packId = "file/" + pack.getFileName();
        try (var world = context.worldBuilder().adjustSettings(creator -> {
            creator.setName("Phaze In-World Resource Reload");
            creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            creator.setDifficulty(Difficulty.PEACEFUL);
        }).create()) {
            context.waitFor(client -> client.level != null && client.player != null);
            context.waitTicks(20);
            Object originalWorld = context.computeOnClient(client -> client.level);
            var timings = StartupPreloader.timings();
            var categories = StartupPreloader.warmedCategories();
            int generation = StartupPreloader.generation();
            long reads = cache.hits() + cache.misses(), writes = cache.writes();
            Map<String, String> files = cachedFiles();
            List<PanoramaState> textures = context.computeOnClient(client -> panoramaTextures(panoramaId));
            context.runOnClient(client -> {
                var version = SharedConstants.getCurrentVersion().packVersion(PackType.CLIENT_RESOURCES);
                String format = "[" + version.major() + "," + version.minor() + "]";
                Files.writeString(pack.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":" + version.major()
                        + ",\"min_format\":" + format + ",\"max_format\":" + format
                        + ",\"description\":\"Phaze in-world reload regression\"}}");
                Path marker = pack.resolve("assets/phaze/reload-regression.txt");
                Files.createDirectories(marker.getParent());
                Files.writeString(marker, "resource-pack-active");
                Path stone = pack.resolve("assets/minecraft/textures/block/stone.png");
                Files.createDirectories(stone.getParent());
                try (NativeImage image = new NativeImage(16, 16, false)) {
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) image.setPixel(x, y, 0xFF448866);
                    image.writeToFile(stone);
                }
                client.getResourcePackRepository().reload();
            });
            for (int pass = 0; pass < 3; pass++) {
                int reloadPass = pass;
                AtomicBoolean sawOverlay = new AtomicBoolean();
                CompletableFuture<Void> reloaded = context.computeOnClient(client -> {
                    MenuUiSettings.syncCustomLoadingScreenEnabled(reloadPass != 1);
                    if (reloadPass == 0) client.getResourcePackRepository().addPack(packId);
                    if (reloadPass == 1) client.getResourcePackRepository().removePack(packId);
                    return client.reloadResourcePacks();
                });
                context.waitFor(client -> {
                    if (client.gui.overlay() instanceof LoadingOverlay overlay) {
                        sawOverlay.set(true);
                        check(!(Boolean) field(overlay, "phaze$startupOverlay"), "in-world reload uses ordinary loading artwork");
                    }
                    return reloaded.isDone() && client.gui.overlay() == null;
                });
                reloaded.join();
                if (Boolean.getBoolean("phaze.startupCache.dashCompat")) context.waitFor(client -> dashCacheSaved());
                context.waitTicks(10);
                context.runOnClient(client -> {
                    check(sawOverlay.get(), "in-world reload displayed its ordinary overlay");
                    check(client.level == originalWorld && client.player != null, "world survives resource reload " + reloadPass);
                    check(StartupPreloader.generation() == generation && StartupPreloader.isComplete(),
                            "in-world reload does not restart the startup queue");
                    check(StartupPreloader.timings().equals(timings) && StartupPreloader.warmedCategories().equals(categories),
                            "in-world reload does not rerender startup categories or panorama tasks");
                    check(cache.hits() + cache.misses() == reads && cache.writes() == writes,
                            "in-world reload does not read or rewrite the startup asset cache");
                    check(cachedFiles().equals(files), "in-world reload leaves cached files and timestamps unchanged");
                    check(client.getResourceManager().getResource(Identifier.fromNamespaceAndPath("phaze", "reload-regression.txt")).isPresent()
                                    == (reloadPass == 0), "resource-pack changes reach the active resource manager");
                    for (PanoramaState state : textures) {
                        check(client.getTextureManager().getTexture(state.id()) == state.texture()
                                        && state.texture().getTexture() == state.gpu() && !state.gpu().isClosed(),
                                "external panorama GPU texture is retained: " + state.id());
                    }
                    check(glGetError() == GL_NO_ERROR, "in-world resource reload leaves no GL errors");
                    MenuScreen.INSTANCE.openGui();
                });
                context.waitFor(client -> MenuScreen.INSTANCE.animation.isDone());
                context.runOnClient(client -> {
                    for (ModuleCategory category : new ModuleCategory[]{ModuleCategory.ALL, ModuleCategory.HUD,
                            ModuleCategory.UTILITIES, ModuleCategory.OTHER}) {
                        MenuScreen.INSTANCE.setCategory(category);
                        client.renderFrame(true);
                    }
                    glFinish();
                    check(glGetError() == GL_NO_ERROR, "all GUI categories remain renderable after pack reload");
                    client.gui.setScreen(null);
                });
            }
            context.takeScreenshot("startup-once-after-world-resource-reloads");
        } catch (Exception error) {
            throw new AssertionError("In-world resource reload regression failed", error);
        } finally {
            context.runOnClient(client -> {
                MenuUiSettings.syncCustomLoadingScreenEnabled(customLoading);
                client.getResourcePackRepository().removePack(packId);
            });
            try (var paths = Files.walk(pack)) {
                for (Path file : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            } catch (IOException error) { throw new AssertionError("Cannot remove resource-pack fixture", error); }
        }
    }

    private static List<PanoramaState> panoramaTextures(String panoramaId) {
        var panorama = MenuPanoramaRegistry.findById(panoramaId);
        var preview = (AbstractTexture) field(panorama, "previewTexture");
        var cube = (AbstractTexture) field(panorama, "cubeMapTexture");
        check(preview != null && cube != null, "fixture preview and native cubemap are prepared before resource reloads");
        return List.of(new PanoramaState(panorama.previewTexture(), preview, preview.getTexture()),
                new PanoramaState((Identifier) field(panorama, "cubeMapBase"), cube, cube.getTexture()));
    }

    private static Map<String, String> cachedFiles() {
        Path directory = ClientAssetCache.get().directory();
        Map<String, String> result = new LinkedHashMap<>();
        try (var paths = Files.walk(directory)) {
            for (Path file : paths.filter(Files::isRegularFile).sorted().toList()) {
                result.put(directory.relativize(file).toString(),
                        StartupCache.hash(Files.readAllBytes(file)) + ":" + Files.getLastModifiedTime(file).toMillis());
            }
        } catch (IOException error) { throw new AssertionError(error); }
        return result;
    }

    private static Object field(Object target, String name) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static Path createPanoramaFixture() {
        MenuPanoramaRegistry.ensureDirectoryExists();
        try {
            Path png = Files.createTempFile(MenuPanoramaRegistry.getPanoramasDirectory(), "startup-face-", ".png");
            try (NativeImage image = new NativeImage(16, 16, true)) {
                for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) image.setPixel(x, y, 0xFF4F9D76);
                image.writeToFile(png);
                byte[] pixels = Files.readAllBytes(png);
                Path archive = Files.createTempFile(MenuPanoramaRegistry.getPanoramasDirectory(), "startup-check-", ".zip");
                try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(archive))) {
                    for (int face = 0; face < 6; face++) {
                        output.putNextEntry(new ZipEntry("panorama_" + face + ".png"));
                        output.write(pixels);
                        output.closeEntry();
                    }
                }
                return archive;
            } finally { Files.deleteIfExists(png); }
        } catch (IOException error) { throw new AssertionError(error); }
    }

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
        checks++;
    }

    private static boolean dashCacheSaved() {
        try {
            Object cache = Class.forName("dev.notalpha.dashloader.client.DashLoaderClient").getField("CACHE").get(null);
            var directory = (Path) cache.getClass().getMethod("getDir").invoke(cache);
            Object status = cache.getClass().getMethod("getStatus").invoke(cache);
            return status.toString().equals("IDLE") && Files.isRegularFile(directory.resolve("metadata.bin"));
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
}
