package vorga.phazeclient.implement.menu;

import net.fabricmc.loader.api.FabricLoader;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.cache.ClientAssetCache;

import vorga.phazeclient.mixins.NativeImageGetColorInvoker;
import vorga.phazeclient.mixins.NativeImageSetColorInvoker;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.HttpURLConnection;
import java.nio.file.Files;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Runtime registry for built-in + user-supplied panorama zip packs.
 *
 * <p>User panoramas live in {@code <gameDir>/Phaze/Panoramas}
 * and follow the same simple archive shape as panorama mods:
 * {@code panorama_0.png .. panorama_5.png} plus optional
 * {@code icon.png} for the preview card.</p>
 */
public final class MenuPanoramaRegistry {
    private static final String ROOT_DIR = "Phaze";
    private static final String PANORAMAS_DIR = "Panoramas";
    private static final long RESCAN_INTERVAL_MS = 1000L;

    private static final Map<String, CustomPanoramaDescriptor> CUSTOM_PANORAMAS = new LinkedHashMap<>();
    private static final Map<String, RemotePanoramaDescriptor> REMOTE_PANORAMAS = new LinkedHashMap<>();
    // Blocking TLS sockets avoid the JDK async SSL reader spinning on stalled responses.
    private static final ExecutorService PREVIEWS = Executors.newFixedThreadPool(2,
            Thread.ofPlatform().daemon().name("Phaze Panorama Preview ", 1).factory());
    private static final ExecutorService ARCHIVES = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("Phaze Panorama Archive").factory());

    private static HttpURLConnection openDownload(URI uri) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(10000);
        connection.setInstanceFollowRedirects(true);
        connection.setUseCaches(false);
        try {
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + status);
            return connection;
        } catch (IOException | RuntimeException error) {
            connection.disconnect();
            throw error;
        }
    }
    private static final ExecutorService FACE_DECODERS = Executors.newFixedThreadPool(
            Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors())), action -> {
                Thread thread = new Thread(action, "Phaze Panorama Decoder");
                thread.setDaemon(true);
                return thread;
            });

    private static volatile int remoteStateEpoch;
    private static volatile boolean loaded = false;
    private static volatile long lastFolderSignature = Long.MIN_VALUE;
    private static volatile long lastRefreshCheckMs = 0L;
    private static volatile boolean stopped;

    static boolean isStopped() { return stopped; }

    private MenuPanoramaRegistry() {
    }

    static {
        registerRemote(new RemotePanoramaDescriptor(
                "remote:chateau",
                "Chateau",
                "chateau.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v1/chateau.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v1/chateau-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:castle",
                "Castle",
                "castle.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v1/castle.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v1/castle-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:post_soviet_night",
                "Post-Soviet Night",
                "post-soviet-night.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v1/post-soviet-night.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v1/post-soviet-night-preview.png"
        ));

        // --- Minecraft version panoramas ---------------------------
        // Mirrored from Modrinth under their original licenses; see
        // THIRD_PARTY_LICENSES.md for authors and terms. Ordered
        // oldest-first so the picker reads as a timeline.
        registerRemote(new RemotePanoramaDescriptor(
                "remote:legacy",
                "Legacy",
                "legacy-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/legacy-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/legacy-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:classic",
                "Classic",
                "classic-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/classic-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/classic-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_13",
                "1.13",
                "1-13-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-13-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-13-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_15",
                "1.15",
                "1-15-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-15-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-15-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_16",
                "1.16",
                "1-16-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-16-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-16-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_17",
                "1.17",
                "1-17-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-17-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-17-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_18",
                "1.18",
                "1-18-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-18-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-18-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_19",
                "1.19",
                "1-19-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-19-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-19-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_19_night",
                "1.19 Night",
                "1-19-night-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-19-night-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-19-night-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_20",
                "1.20 Trails & Tales",
                "1-20-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-20-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-20-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_20_night",
                "1.20 Night",
                "1-20-night-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-20-night-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-20-night-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_21",
                "1.21",
                "1-21-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-21-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-21-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_21_5",
                "1.21.5 Spring to Life",
                "1-21-5-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-21-5-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-21-5-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_21_6",
                "1.21.6 Chase the Skies",
                "1-21-6-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-21-6-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-21-6-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_21_9",
                "1.21.9",
                "1-21-9-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-21-9-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-21-9-panorama-preview.png"
        ));
        registerRemote(new RemotePanoramaDescriptor(
                "remote:mc_1_21_11",
                "1.21.11 Mounts of Mayhem",
                "1-21-11-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-21-11-panorama.zip",
                "https://github.com/Nomadvorga/phaze-client/releases/download/panorama-assets-v2/1-21-11-panorama-preview.png"
        ));
    }

    public static synchronized void ensureDirectoryExists() {
        try {
            Files.createDirectories(getPanoramasDirectory());
        } catch (IOException e) {
            System.err.println("[Phaze] failed to create panoramas directory: " + e);
        }
    }

    public static Path getPanoramasDirectory() {
        return FabricLoader.getInstance().getGameDir().resolve(ROOT_DIR).resolve(PANORAMAS_DIR);
    }

    public static List<MenuUiSettings.PanoramaDescriptor> getAllPresets() {
        maybeRefresh();
        List<MenuUiSettings.PanoramaDescriptor> presets = new ArrayList<>();
        presets.addAll(Arrays.asList(MenuUiSettings.PanoramaPreset.values()));
        for (RemotePanoramaDescriptor remote : REMOTE_PANORAMAS.values()) {
            if (!remote.isDownloaded()) {
                presets.add(remote);
            }
        }
        presets.addAll(CUSTOM_PANORAMAS.values());
        return presets;
    }

    public static synchronized MenuUiSettings.PanoramaDescriptor findById(String id) {
        maybeRefresh();
        if (id != null) {
            for (MenuUiSettings.PanoramaPreset preset : MenuUiSettings.PanoramaPreset.values()) {
                if (preset.getId().equalsIgnoreCase(id)) {
                    return preset;
                }
            }
            CustomPanoramaDescriptor custom = CUSTOM_PANORAMAS.get(id.toLowerCase(Locale.ROOT));
            if (custom != null) {
                return custom;
            }
            RemotePanoramaDescriptor remote = REMOTE_PANORAMAS.get(id.toLowerCase(Locale.ROOT));
            if (remote != null) {
                return remote;
            }
        }
        return MenuUiSettings.PanoramaPreset.VANILLA;
    }

    static synchronized boolean prepareDynamicCubeMap(Minecraft client, Identifier cubeMapBase) {
        CustomPanoramaDescriptor descriptor = findByCubeMapBase(cubeMapBase);
        if (descriptor == null || stopped) return false;
        descriptor.ensureFaceTexturesLoaded(client);
        // These ZIP textures are not ReloadableTexture instances. TextureManager keeps
        // them through resource-pack reloads; only a changed/removed archive disposes them.
        return descriptor.facesLoaded && descriptor.cubeMapTexture != null
                && !descriptor.cubeMapTexture.getTexture().isClosed();
    }

    private static CustomPanoramaDescriptor findByCubeMapBase(Identifier cubeMapBase) {
        if (cubeMapBase == null) {
            return null;
        }
        for (CustomPanoramaDescriptor descriptor : CUSTOM_PANORAMAS.values()) {
            if (cubeMapBase.equals(descriptor.cubeMapBase)) {
                return descriptor;
            }
        }
        return null;
    }

    public static boolean isRemotePanorama(String id) {
        return id != null && REMOTE_PANORAMAS.containsKey(id.toLowerCase(Locale.ROOT));
    }

    public static void activateRemotePanorama(String id) {
        if (id == null) return;
        RemotePanoramaDescriptor remote = REMOTE_PANORAMAS.get(id.toLowerCase(Locale.ROOT));
        if (remote != null) remote.activate();
    }

    private static void registerRemote(RemotePanoramaDescriptor panorama) {
        REMOTE_PANORAMAS.put(panorama.getId().toLowerCase(Locale.ROOT), panorama);
    }

    public static synchronized List<MenuUiSettings.PanoramaDescriptor> importArchives(List<Path> paths) {
        ensureDirectoryExists();
        List<String> importedIds = new ArrayList<>();
        for (Path path : paths) {
            if (path == null || !Files.isRegularFile(path)) continue;
            String fileName = path.getFileName().toString();
            if (!fileName.toLowerCase(Locale.ROOT).endsWith(".zip")) continue;

            try {
                Path target = resolveImportTarget(path);
                Path sourceAbsolute = path.toAbsolutePath().normalize();
                Path targetAbsolute = target.toAbsolutePath().normalize();
                if (!sourceAbsolute.equals(targetAbsolute)) {
                    Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING);
                }
                importedIds.add(customIdForArchiveName(target.getFileName().toString()));
            } catch (Throwable t) {
                System.err.println("[Phaze] failed to import panorama archive " + path + ": " + t);
            }
        }

        if (importedIds.isEmpty()) {
            return List.of();
        }

        reload();
        List<MenuUiSettings.PanoramaDescriptor> imported = new ArrayList<>();
        for (String id : importedIds) {
            imported.add(findById(id));
        }
        return imported;
    }

    public static synchronized void reload() {
        if (stopped) return;
        remoteStateEpoch++;
        ensureDirectoryExists();
        Minecraft client = Minecraft.getInstance();
        List<Path> archives = listArchives();
        Map<String, CustomPanoramaDescriptor> next = new LinkedHashMap<>();

        for (Path archive : archives) {
            String fileName = archive.getFileName().toString();
            String id = customIdForArchiveName(fileName).toLowerCase(Locale.ROOT);
            CustomPanoramaDescriptor existing = CUSTOM_PANORAMAS.get(id);
            long stamp = archiveStamp(archive);

            if (existing != null && existing.archiveStamp == stamp) {
                next.put(id, existing);
                continue;
            }
            if (existing != null) {
                existing.close(client);
            }
            try {
                CustomPanoramaDescriptor panorama = CustomPanoramaDescriptor.load(archive, client);
                panorama.archiveStamp = stamp;
                next.put(panorama.getId().toLowerCase(Locale.ROOT), panorama);
            } catch (Throwable t) {
                System.err.println("[Phaze] skipped invalid panorama archive " + fileName + ": " + t.getMessage());
            }
        }

        for (Map.Entry<String, CustomPanoramaDescriptor> entry : CUSTOM_PANORAMAS.entrySet()) {
            if (!next.containsKey(entry.getKey())) {
                entry.getValue().close(client);
            }
        }
        CUSTOM_PANORAMAS.clear();
        CUSTOM_PANORAMAS.putAll(next);

        loaded = true;
        lastFolderSignature = computeFolderSignature(archives);
        lastRefreshCheckMs = System.currentTimeMillis();
    }

    private static long archiveStamp(Path archive) {
        try {
            return mix(Files.size(archive), Files.getLastModifiedTime(archive).toMillis());
        } catch (IOException e) {
            return Long.MIN_VALUE;
        }
    }

    public static synchronized boolean deleteCustomPanorama(String id) {
        maybeRefresh();
        if (id == null) {
            return false;
        }

        String normalizedId = id.toLowerCase(Locale.ROOT);
        CustomPanoramaDescriptor panorama = CUSTOM_PANORAMAS.get(normalizedId);
        if (panorama == null) {
            return false;
        }

        Minecraft client = Minecraft.getInstance();
        try {
            boolean deleted = Files.deleteIfExists(panorama.archivePath);
            if (!deleted) return false;
            CUSTOM_PANORAMAS.remove(normalizedId);
            remoteStateEpoch++;
            panorama.close(client);
            List<Path> archives = listArchives();
            lastFolderSignature = computeFolderSignature(archives);
            lastRefreshCheckMs = System.currentTimeMillis();
            loaded = true;
            return true;
        } catch (IOException e) {
            System.err.println("[Phaze] failed to delete panorama archive " + panorama.archivePath.getFileName() + ": " + e);
            return false;
        }
    }

    public static synchronized void onResourcesReloaded() {
        // ZIP textures survive pack reloads. Only replace archives that actually changed.
        if (loaded && !stopped) reload();
    }

    public static synchronized void close(Minecraft client) {
        if (stopped) return;
        stopped = true;
        FACE_DECODERS.shutdown();
        PREVIEWS.shutdownNow();
        ARCHIVES.shutdownNow();
        MenuPanoramaRenderer.takeFrameCubeMap();
        for (CustomPanoramaDescriptor panorama : CUSTOM_PANORAMAS.values()) {
            panorama.close(client);
        }
        CUSTOM_PANORAMAS.clear();
        for (RemotePanoramaDescriptor remote : REMOTE_PANORAMAS.values()) remote.close(client);
    }

    /** Local assets only: startup never waits for a panorama download or a network preview. */
    public static synchronized List<Runnable> startupTextureTasks() {
        if (stopped) return List.of();
        maybeRefresh();
        Minecraft client = Minecraft.getInstance();
        List<Runnable> tasks = new ArrayList<>();
        for (MenuUiSettings.PanoramaPreset preset : MenuUiSettings.PanoramaPreset.values()) {
            tasks.add(() -> preset.getRenderer().prepareTextures(client));
        }
        for (CustomPanoramaDescriptor panorama : CUSTOM_PANORAMAS.values()) {
            tasks.add(() -> {
                // Registry discovery can run before TextureManager exists during bootstrap.
                if (panorama.closed || stopped) return;
                if (panorama.previewTexture == null) panorama.loadPreviewTexture(client);
                panorama.getRenderer().prepareTextures(client);
            });
        }
        for (RemotePanoramaDescriptor remote : REMOTE_PANORAMAS.values()) {
            tasks.add(() -> remote.loadCachedPreview(client));
        }
        return tasks;
    }

    private static synchronized void maybeRefresh() {
        if (stopped) return;
        long now = System.currentTimeMillis();
        if (!loaded) {
            reload();
            return;
        }
        if (now - lastRefreshCheckMs < RESCAN_INTERVAL_MS) {
            return;
        }

        List<Path> archives = listArchives();
        long signature = computeFolderSignature(archives);
        lastRefreshCheckMs = now;
        if (signature != lastFolderSignature) {
            reload();
        }
    }

    private static Path resolveImportTarget(Path source) throws IOException {
        Path directory = getPanoramasDirectory();
        Path sourceAbsolute = source.toAbsolutePath().normalize();
        if (sourceAbsolute.getParent() != null && sourceAbsolute.getParent().equals(directory.toAbsolutePath().normalize())) {
            return sourceAbsolute;
        }

        String originalName = sanitizeArchiveFileName(source.getFileName().toString());
        String baseName = originalName;
        String extension = ".zip";
        int dot = originalName.toLowerCase(Locale.ROOT).lastIndexOf(".zip");
        if (dot >= 0) {
            baseName = originalName.substring(0, dot);
        }

        Path candidate = directory.resolve(originalName);
        int index = 2;
        while (Files.exists(candidate)) {
            candidate = directory.resolve(baseName + " (" + index++ + ")" + extension);
        }
        return candidate;
    }

    private static String sanitizeArchiveFileName(String fileName) {
        String safe = fileName == null ? "panorama.zip" : fileName.trim();
        if (safe.isEmpty()) safe = "panorama.zip";
        safe = safe.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (!safe.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            safe = safe + ".zip";
        }
        return safe;
    }

    private static List<Path> listArchives() {
        ensureDirectoryExists();
        List<Path> archives = new ArrayList<>();
        try (var stream = Files.list(getPanoramasDirectory())) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .forEach(archives::add);
        } catch (IOException e) {
            System.err.println("[Phaze] failed to list panoramas: " + e);
        }
        return archives;
    }

    private static long computeFolderSignature(List<Path> archives) {
        long signature = 1469598103934665603L;
        for (Path archive : archives) {
            try {
                FileTime modified = Files.getLastModifiedTime(archive);
                signature = mix(signature, archive.getFileName().toString().toLowerCase(Locale.ROOT).hashCode());
                signature = mix(signature, Files.size(archive));
                signature = mix(signature, modified.toMillis());
            } catch (IOException e) {
                signature = mix(signature, archive.getFileName().toString().hashCode());
            }
        }
        return signature;
    }

    private static long mix(long current, long value) {
        return (current ^ value) * 1099511628211L;
    }

    private static String customIdForArchiveName(String archiveName) {
        return "custom:" + archiveName.toLowerCase(Locale.ROOT);
    }

    private static String sanitizeTextureToken(String text) {
        String safe = text == null ? "panorama" : text.toLowerCase(Locale.ROOT);
        safe = safe.replaceAll("[^a-z0-9._-]", "_");
        while (safe.contains("__")) {
            safe = safe.replace("__", "_");
        }
        if (safe.isEmpty()) {
            safe = "panorama";
        }
        return safe;
    }

    private static String stripZipExtension(String name) {
        if (name == null) return "";
        return name.toLowerCase(Locale.ROOT).endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
    }

    private static ZipEntry findEntryIgnoreCase(ZipFile zip, String entryName) {
        String target = entryName.toLowerCase(Locale.ROOT);
        return zip.stream()
                .filter(entry -> !entry.isDirectory())
                .filter(entry -> entry.getName().toLowerCase(Locale.ROOT).equals(target))
                .findFirst()
                .orElse(null);
    }

    private static final int PREVIEW_CACHE_SIZE = 256;
    private static Path previewCacheDirectory() {
        return ClientAssetCache.get().directory().resolve("panoramas");
    }

    private static Path previewCacheFile(String token, long stamp) {
        return previewCacheDirectory().resolve(token + "_" + ClientAssetCache.get().build()
                + "_" + Long.toHexString(stamp) + ".png");
    }

    private static NativeImage readCachedPreview(Path cacheFile) {
        if (!Files.isRegularFile(cacheFile)) {
            return null;
        }
        try (InputStream input = Files.newInputStream(cacheFile)) {
            return NativeImage.read(input);
        } catch (Throwable t) {
            try { Files.deleteIfExists(cacheFile); } catch (IOException ignored) { }
            return null;
        }
    }

    private static void writeCachedPreview(Path cacheFile, NativeImage image, String token) {
        Path temporary = null;
        try {
            Files.createDirectories(cacheFile.getParent());
            temporary = Files.createTempFile(cacheFile.getParent(), "preview-", ".tmp");
            image.writeToFile(temporary);
            try {
                Files.move(temporary, cacheFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, cacheFile, StandardCopyOption.REPLACE_EXISTING);
            }
            try (var stream = Files.list(cacheFile.getParent())) {
                stream.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().startsWith(token + "_"))
                        .filter(path -> !path.equals(cacheFile))
                        .forEach(path -> {
                            try { Files.deleteIfExists(path); } catch (IOException ignored) { }
                        });
            }
            ClientAssetCache.get().trim();
        } catch (Throwable t) {
            System.err.println("[Phaze] could not cache panorama preview " + cacheFile.getFileName() + ": " + t);
        } finally {
            if (temporary != null) try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
        }
    }

    private static NativeImage downscaleSquare(NativeImage source, int target) {
        int size = Math.min(source.getWidth(), source.getHeight());
        if (size <= target) {
            return source;
        }
        NativeImage out = null;
        try {
            out = new NativeImage(target, target, false);
            NativeImageSetColorInvoker writer = (NativeImageSetColorInvoker) (Object) out;
            NativeImageGetColorInvoker reader = (NativeImageGetColorInvoker) (Object) source;
            int block = size / target;
            int blockPixels = block * block;

            for (int y = 0; y < target; y++) {
                for (int x = 0; x < target; x++) {
                    long a = 0L, b = 0L, g = 0L, r = 0L;
                    int baseX = x * block;
                    int baseY = y * block;
                    for (int dy = 0; dy < block; dy++) {
                        for (int dx = 0; dx < block; dx++) {
                            int color = reader.phaze$invokeGetColor(baseX + dx, baseY + dy);
                            a += (color >>> 24) & 0xFF;
                            b += (color >>> 16) & 0xFF;
                            g += (color >>> 8) & 0xFF;
                            r += color & 0xFF;
                        }
                    }
                    writer.phaze$invokeSetColor(x, y, (int) ((a / blockPixels) << 24
                            | (b / blockPixels) << 16
                            | (g / blockPixels) << 8
                            | (r / blockPixels)));
                }
            }
            source.close();
            return out;
        } catch (Throwable failure) {
            source.close();
            if (out != null) out.close();
            throw failure;
        }
    }

    private static NativeImage cropToSquare(NativeImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        int size = Math.max(1, Math.min(width, height));
        if (width == size && height == size) {
            return image;
        }
        int offsetX = Math.max(0, (width - size) / 2);
        int offsetY = Math.max(0, (height - size) / 2);
        try (image) {
            NativeImage square = new NativeImage(size, size, false);
            try {
                image.copyRect(square, offsetX, offsetY, 0, 0, size, size, false, false);
                return square;
            } catch (Throwable failure) {
                square.close();
                throw failure;
            }
        }
    }

    /** GPU-only preview or cubemap. No pixels retained across resource reloads. */
    static final class PanoramaTexture extends AbstractTexture {
        private static final int[] LAYER_FACES = {1, 3, 5, 4, 0, 2};

        private PanoramaTexture() { }

        static PanoramaTexture upload(Identifier id, NativeImage image) {
            PanoramaTexture preview = null;
            try (image) {
                RenderSystem.assertOnRenderThread();
                preview = new PanoramaTexture();
                var device = RenderSystem.getDevice();
                preview.texture = device.createTexture(id::toString,
                        GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                        GpuFormat.RGBA8_UNORM, image.getWidth(), image.getHeight(), 1, 1);
                preview.textureView = device.createTextureView(preview.texture);
                preview.sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST);
                device.createCommandEncoder().writeToTexture(preview.texture, image);
                return preview;
            } catch (Throwable failure) {
                if (preview != null) preview.close();
                throw failure;
            }
        }

        private PanoramaTexture(Identifier id, NativeImage[] faces) {
            int size = Integer.MAX_VALUE;
            for (NativeImage face : faces) size = Math.min(size, Math.min(face.getWidth(), face.getHeight()));
            var device = RenderSystem.getDevice();
            try (NativeImage square = new NativeImage(size, size, false)) {
                texture = device.createTexture(id::toString, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING
                        | GpuTexture.USAGE_CUBEMAP_COMPATIBLE, GpuFormat.RGBA8_UNORM, size, size, 6, 1);
                textureView = device.createTextureView(texture);
                sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
                var encoder = device.createCommandEncoder();
                for (int layer = 0; layer < 6; layer++) {
                    copyLayer(faces, layer, square);
                    var staging = encoder.transientMemory().uploadStaging(square.getPixelBytes(), 1L, GpuBuffer.USAGE_COPY_SRC);
                    encoder.copyBufferToTexture(staging, 0, 0, size, size, texture, 0, 0, size, size, 0, layer);
                }
            } catch (Throwable failure) {
                close();
                throw failure;
            }
        }

        static void copyLayer(NativeImage[] faces, int layer, NativeImage square) {
            NativeImage face = faces[LAYER_FACES[layer]];
            int size = square.getWidth();
            face.copyRect(square, (face.getWidth() - size) / 2, (face.getHeight() - size) / 2,
                    0, 0, size, size, false, true);
        }
    }

    private static final class CustomPanoramaDescriptor implements MenuUiSettings.PanoramaDescriptor {
        private final String id;
        private final String displayName;
        private final Path archivePath;
        private final Identifier cubeMapBase;
        private final Identifier previewTextureId;

        private MenuPanoramaRenderer renderer;
        private PanoramaTexture previewTexture;
        private PanoramaTexture cubeMapTexture;
        private int previewTextureSize;
        private boolean facesLoaded;
        private boolean faceLoadAttempted;
        private boolean closed;
        private long archiveStamp = Long.MIN_VALUE;

        private CustomPanoramaDescriptor(String id,
                                         String displayName,
                                         Path archivePath,
                                         Identifier cubeMapBase,
                                         Identifier previewTextureId) {
            this.id = id;
            this.displayName = displayName;
            this.archivePath = archivePath;
            this.cubeMapBase = cubeMapBase;
            this.previewTextureId = previewTextureId;
        }

        static CustomPanoramaDescriptor load(Path archivePath, Minecraft client) throws IOException {
            String archiveName = archivePath.getFileName().toString();
            String displayName = stripZipExtension(archiveName);
            String textureToken = sanitizeTextureToken(displayName) + "_" + Integer.toHexString(archiveName.toLowerCase(Locale.ROOT).hashCode());
            Identifier cubeMapBase = Identifier.fromNamespaceAndPath("phaze", "dynamic/panoramas/" + textureToken + "/panorama");
            Identifier previewTextureId = Identifier.fromNamespaceAndPath("phaze", "dynamic/panoramas/" + textureToken + "/preview");
            CustomPanoramaDescriptor descriptor = new CustomPanoramaDescriptor(
                    customIdForArchiveName(archiveName),
                    displayName,
                    archivePath,
                    cubeMapBase,
                    previewTextureId
            );
            descriptor.archiveStamp = archiveStamp(archivePath);
            descriptor.validateArchive();
            descriptor.loadPreviewTexture(client);
            return descriptor;
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public String displayName() {
            return displayName;
        }

        @Override
        public Identifier previewTexture() {
            return previewTextureId;
        }

        @Override
        public int previewTextureSize() {
            return previewTextureSize;
        }

        @Override
        public int previewCropInset() {
            return 0;
        }

        @Override
        public int previewCropSize() {
            return previewTextureSize;
        }

        @Override
        public MenuPanoramaRenderer getRenderer() {
            if (closed || stopped) return MenuUiSettings.PanoramaPreset.VANILLA.getRenderer();
            ensureFaceTexturesLoaded(Minecraft.getInstance());
            if (renderer == null) {
                renderer = new MenuPanoramaRenderer(cubeMapBase, false);
            }
            return renderer;
        }

        @Override
        public boolean isCustom() {
            return true;
        }

        @Override
        public boolean hasPreviewTexture() {
            return previewTexture != null;
        }

        void close(Minecraft client) {
            if (closed) return;
            closed = true;
            TextureManager textureManager = client != null ? client.getTextureManager() : null;
            if (textureManager != null) {
                textureManager.release(cubeMapBase);
                textureManager.release(previewTextureId);
            }
            if (previewTexture != null) {
                previewTexture.close();
                previewTexture = null;
            }
            if (cubeMapTexture != null) {
                cubeMapTexture.close();
                cubeMapTexture = null;
            }
            renderer = null;
            facesLoaded = false;
        }

        private void validateArchive() throws IOException {
            try (ZipFile zip = new ZipFile(archivePath.toFile())) {
                for (int i = 0; i < 6; i++) {
                    if (findEntryIgnoreCase(zip, "panorama_" + i + ".png") == null) {
                        throw new IOException("missing panorama_" + i + ".png");
                    }
                }
            }
        }

        private void loadPreviewTexture(Minecraft client) {
            if (closed || stopped || previewTexture != null) return;
            if (client == null || client.getTextureManager() == null) {
                previewTextureSize = 256;
                return;
            }

            String token = sanitizeTextureToken(stripZipExtension(archivePath.getFileName().toString()))
                    + "_" + Integer.toHexString(id.hashCode());
            Path cacheFile = previewCacheFile(token, archiveStamp);
            NativeImage cached = readCachedPreview(cacheFile);
            if (cached != null) {
                previewTextureSize = Math.max(1, cached.getWidth());
                registerPreview(client, cached);
                return;
            }

            try (ZipFile zip = new ZipFile(archivePath.toFile())) {
                ZipEntry previewEntry = findEntryIgnoreCase(zip, "icon.png");
                boolean usePanoramaFace = previewEntry == null;
                if (!usePanoramaFace) {
                    try (InputStream input = zip.getInputStream(previewEntry)) {
                        NativeImage icon = NativeImage.read(input);
                        usePanoramaFace = icon.getWidth() <= 1 || icon.getHeight() <= 1;
                        icon.close();
                    }
                }
                if (usePanoramaFace) previewEntry = findEntryIgnoreCase(zip, "panorama_0.png");
                if (previewEntry == null) {
                    throw new IOException("missing icon.png and panorama_0.png");
                }

                try (InputStream input = zip.getInputStream(previewEntry)) {
                    NativeImage preview = downscaleSquare(
                            cropToSquare(NativeImage.read(input)), PREVIEW_CACHE_SIZE);
                    writeCachedPreview(cacheFile, preview, token);
                    previewTextureSize = Math.max(1, preview.getWidth());

                    registerPreview(client, preview);
                }
            } catch (Throwable t) {
                previewTextureSize = 256;
                System.err.println("[Phaze] failed to load panorama preview " + archivePath.getFileName() + ": " + t);
            }
        }

        private void registerPreview(Minecraft client, NativeImage image) {
            PanoramaTexture texture = PanoramaTexture.upload(previewTextureId, image);
            try {
                client.getTextureManager().register(previewTextureId, texture);
                previewTexture = texture;
            } catch (Throwable failure) {
                texture.close();
                throw failure;
            }
        }

        private void ensureFaceTexturesLoaded(Minecraft client) {
            if (closed || stopped || faceLoadAttempted || client == null || client.getTextureManager() == null) {
                return;
            }

            RenderSystem.assertOnRenderThread();
            faceLoadAttempted = true;
            List<CompletableFuture<NativeImage>> decoded = new ArrayList<>(6);
            NativeImage[] images = new NativeImage[6];
            try {
                Throwable decodeFailure = null;
                try {
                    for (int index = 0; index < 6; index++) {
                        int face = index;
                        decoded.add(CompletableFuture.supplyAsync(() -> decodeFace(face), FACE_DECODERS));
                    }
                } catch (Throwable failure) {
                    decodeFailure = failure;
                }
                // Join every submitted worker even on submission/decode failure.
                for (int index = 0; index < decoded.size(); index++) {
                    try {
                        images[index] = decoded.get(index).join();
                    } catch (CompletionException failure) {
                        if (decodeFailure == null) decodeFailure = failure.getCause();
                    }
                }
                if (decodeFailure != null) throw new CompletionException(decodeFailure);
                // Upload directly into the native cubemap, avoiding six unused 2D GPU
                // textures and their retained NativeImages. The finally block releases
                // original pixels only after all six synchronous layer uploads finish.
                cubeMapTexture = new PanoramaTexture(cubeMapBase, images);
                client.getTextureManager().register(cubeMapBase, cubeMapTexture);
                facesLoaded = true;
            } catch (Throwable t) {
                if (cubeMapTexture != null) {
                    client.getTextureManager().release(cubeMapBase);
                    cubeMapTexture.close();
                    cubeMapTexture = null;
                }
                System.err.println("[Phaze] failed to load panorama faces " + archivePath.getFileName() + ": " + t);
            } finally {
                for (NativeImage image : images) {
                    if (image != null) image.close();
                }
            }
        }

        private NativeImage decodeFace(int index) {
            try (ZipFile zip = new ZipFile(archivePath.toFile())) {
                ZipEntry entry = findEntryIgnoreCase(zip, "panorama_" + index + ".png");
                if (entry == null) throw new IOException("missing panorama_" + index + ".png");
                try (InputStream input = zip.getInputStream(entry)) {
                    return NativeImage.read(input);
                }
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        }
    }

    private static final class RemotePanoramaDescriptor implements MenuUiSettings.PanoramaDescriptor {
        private final String id;
        private final String displayName;
        private final String archiveName;
        private final URI downloadUri;
        private final URI previewUri;
        private final Identifier previewTextureId;
        private final AtomicBoolean downloading = new AtomicBoolean(false);
        private final AtomicBoolean previewLoading = new AtomicBoolean(false);
        private volatile long retryPreviewAtMs;
        private final AtomicLong downloadedBytes = new AtomicLong();
        private volatile long totalBytes = -1L;
        private volatile PanoramaTexture previewTexture;
        private NativeImage pendingPreview;
        /** The archive's presence on disk as of {@link #downloadedCheckedMs}: the theme list asks every frame. */
        private boolean downloaded;
        private long downloadedCheckedMs;
        private int downloadedEpoch = -1;

        private RemotePanoramaDescriptor(String id, String displayName, String archiveName, String downloadUrl, String previewUrl) {
            this.id = id;
            this.displayName = displayName;
            this.archiveName = archiveName;
            this.downloadUri = URI.create(downloadUrl);
            this.previewUri = URI.create(previewUrl);
            this.previewTextureId = Identifier.fromNamespaceAndPath("phaze", "dynamic/remote-panoramas/" + sanitizeTextureToken(id) + "/preview");
        }

        @Override public String getId() { return id; }
        @Override public String displayName() { return displayName; }
        @Override public Identifier previewTexture() { ensurePreview(); return previewTextureId; }
        @Override public int previewTextureSize() { return 1; }
        @Override public int previewCropInset() { return 0; }
        @Override public int previewCropSize() { return 1; }
        @Override public MenuPanoramaRenderer getRenderer() { return MenuUiSettings.PanoramaPreset.VANILLA.getRenderer(); }
        @Override public boolean isRemote() { return true; }
        @Override public boolean isDownloading() { return downloading.get(); }
        @Override public boolean hasPreviewTexture() { return previewTexture != null; }
        @Override public float downloadProgress() {
            long total = totalBytes;
            return total > 0L ? Math.min(1.0F, downloadedBytes.get() / (float) total) : 0.0F;
        }

        private boolean isDownloaded() {
            long now = System.currentTimeMillis();
            if (downloadedEpoch != remoteStateEpoch || now - downloadedCheckedMs >= RESCAN_INTERVAL_MS) {
                downloadedEpoch = remoteStateEpoch;
                downloadedCheckedMs = now;
                downloaded = Files.isRegularFile(getPanoramasDirectory().resolve(archiveName));
            }
            return downloaded;
        }

        private void ensurePreview() {
            if (stopped || previewTexture != null || System.currentTimeMillis() < retryPreviewAtMs) return;
            Minecraft client = Minecraft.getInstance();
            if (client == null || !previewLoading.compareAndSet(false, true)) return;
            Path cacheFile = previewCacheFile(sanitizeTextureToken(id), 0L);
            PREVIEWS.execute(() -> {
                if (stopped) return;
                try {
                    NativeImage image = readCachedPreview(cacheFile);
                    if (image == null) {
                        HttpURLConnection connection = openDownload(previewUri);
                        try (InputStream input = connection.getInputStream()) {
                            image = downscaleSquare(cropToSquare(NativeImage.read(input)), PREVIEW_CACHE_SIZE);
                        } finally {
                            connection.disconnect();
                        }
                        writeCachedPreview(cacheFile, image, sanitizeTextureToken(id));
                    }
                    installPreview(client, image);
                } catch (IOException | RuntimeException error) {
                    // The grid requests missing textures every frame, including while offline.
                    retryPreviewAtMs = System.currentTimeMillis() + 60_000L;
                    previewLoading.set(false);
                    if (!stopped) System.err.println("[Phaze] preview " + id + " failed: " + error);
                }
            });
        }

        private void loadCachedPreview(Minecraft client) {
            if (stopped || previewTexture != null || client == null || client.getTextureManager() == null) return;
            NativeImage image = readCachedPreview(previewCacheFile(sanitizeTextureToken(id), 0L));
            if (image != null) installPreview(client, image);
        }

        private synchronized void installPreview(Minecraft client, NativeImage image) {
            if (stopped || previewTexture != null || pendingPreview != null) {
                image.close();
                previewLoading.set(false);
                return;
            }
            pendingPreview = image;
            try {
                // The queued action captures the descriptor, not the NativeImage. Shutdown
                // can close and clear pending pixels even if Minecraft never runs this task.
                client.execute(() -> uploadPendingPreview(client));
            } catch (Throwable error) {
                if (pendingPreview != null) pendingPreview.close();
                pendingPreview = null;
                previewLoading.set(false);
                System.err.println("[Phaze] remote panorama preview scheduling failed: " + error);
            }
        }

        private synchronized void uploadPendingPreview(Minecraft client) {
            NativeImage image = pendingPreview;
            pendingPreview = null;
            if (image == null) return;
            PanoramaTexture texture = null;
            try {
                if (stopped || previewTexture != null || client.getTextureManager() == null) {
                    image.close();
                    return;
                }
                texture = PanoramaTexture.upload(previewTextureId, image);
                client.getTextureManager().register(previewTextureId, texture);
                previewTexture = texture;
            } catch (Throwable error) {
                if (texture != null) texture.close();
                System.err.println("[Phaze] remote panorama preview registration failed: " + error);
            } finally {
                previewLoading.set(false);
            }
        }

        private synchronized void close(Minecraft client) {
            if (pendingPreview != null) {
                pendingPreview.close();
                pendingPreview = null;
            }
            TextureManager textureManager = client != null ? client.getTextureManager() : null;
            if (textureManager != null) textureManager.release(previewTextureId);
            if (previewTexture != null) {
                previewTexture.close();
                previewTexture = null;
            }
            previewLoading.set(false);
        }

        private void activate() {
            if (stopped) return;
            Path target = getPanoramasDirectory().resolve(archiveName);
            if (Files.isRegularFile(target)) {
                selectDownloaded();
                return;
            }
            if (!downloading.compareAndSet(false, true)) return;
            ensureDirectoryExists();
            downloadedBytes.set(0L);
            totalBytes = -1L;

            Path temporary = target.resolveSibling(archiveName + ".part");
            ARCHIVES.execute(() -> {
                HttpURLConnection connection = null;
                try {
                    if (stopped) return;
                    connection = openDownload(downloadUri);
                    totalBytes = connection.getContentLengthLong();
                    try (InputStream input = connection.getInputStream();
                         OutputStream output = Files.newOutputStream(temporary)) {
                        byte[] buffer = new byte[64 * 1024];
                        int read;
                        while ((read = input.read(buffer)) >= 0) {
                            if (stopped) throw new IOException("client stopped");
                            output.write(buffer, 0, read);
                            downloadedBytes.addAndGet(read);
                        }
                    }
                    try (ZipFile ignored = new ZipFile(temporary.toFile())) {
                        // Validate the central directory before publishing the archive.
                    }
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    selectDownloaded();
                } catch (IOException | RuntimeException error) {
                    try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
                    if (!stopped) System.err.println("[Phaze] remote panorama download failed: " + error);
                } finally {
                    if (connection != null) connection.disconnect();
                    downloading.set(false);
                }
            });
        }

        private void selectDownloaded() {
            Minecraft client = Minecraft.getInstance();
            if (client == null) return;
            client.execute(() -> {
                if (stopped) return;
                reload();
                MenuUiSettings.getInstance().setSelectedPanoramaPreset(customIdForArchiveName(archiveName));
            });
        }
    }
}
