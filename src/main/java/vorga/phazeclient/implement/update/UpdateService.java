package vorga.phazeclient.implement.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.minecraft.SharedConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vorga.phazeclient.implement.messenger.MessengerToasts;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.jar.JarFile;

/** Checks and stages Phaze updates without blocking the client thread. */
public final class UpdateService {
    private static final Logger LOG = LoggerFactory.getLogger("PhazeUpdates");
    private static final String MODRINTH_PROJECT = "phazeclient";
    private static final String GITHUB_REPOSITORY = "Nomadvorga/PhazeClient-26.3";
    private static final String USER_AGENT = "PhazeClient-Updater/1";
    private static final int MAX_JSON_BYTES = 2 * 1024 * 1024;
    private static final long MAX_JAR_BYTES = 128L * 1024L * 1024L;
    private static final Pattern VERSION_WITH_V = Pattern.compile("(?i)(?:^|[-_ ])v(\\d+(?:\\.\\d+){1,3})(?:[-_ .]|$)");
    private static final Pattern VERSION = Pattern.compile("(?:^|[-_ ])(\\d+(?:\\.\\d+){1,3})(?:[-_ .]|$)");
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    private static final UpdateService INSTANCE = new UpdateService();

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "Phaze Update Service");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean checkStarted;
    private volatile boolean installing;
    private volatile boolean readyToRestart;
    private volatile boolean noticeDismissed;
    private volatile int failedAttempts;
    private volatile UpdateCandidate available;

    private UpdateService() { }

    public static UpdateService getInstance() { return INSTANCE; }

    public static UpdateCandidate available() {
        return INSTANCE.installing || INSTANCE.readyToRestart ? null : INSTANCE.available;
    }

    public static void checkAsync() { INSTANCE.startCheck(); }

    public static void installAvailable() { INSTANCE.startInstall(INSTANCE.available); }

    public static int failedAttempts() { return INSTANCE.failedAttempts; }

    public static void ignore(String version) {
        if (version != null && !version.isBlank()) UpdatePreferences.get().ignore(version);
    }

    public static boolean isIgnored(String version) { return UpdatePreferences.get().isIgnored(version); }

    /** Applies to every main-menu instance for the rest of this client process. */
    public static void dismissNoticeUntilRestart() { INSTANCE.noticeDismissed = true; }

    public static boolean shouldShowNotice(String version) {
        // An explicitly requested install can be retried even when the checkbox was selected.
        return version != null && !INSTANCE.noticeDismissed
                && (INSTANCE.failedAttempts > 0 || !isIgnored(version));
    }

    /** Numeric comparison used for client versions such as 1.2 and 1.12. */
    public static int compareVersions(String left, String right) {
        List<BigInteger> a = numericParts(left), b = numericParts(right);
        for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
            BigInteger av = i < a.size() ? a.get(i) : BigInteger.ZERO;
            BigInteger bv = i < b.size() ? b.get(i) : BigInteger.ZERO;
            int order = av.compareTo(bv);
            if (order != 0) return order;
        }
        return 0;
    }

    private void startCheck() {
        synchronized (this) {
            if (checkStarted) return;
            checkStarted = true;
        }
        executor.execute(() -> {
            try {
                String minecraftVersion = SharedConstants.getCurrentVersion().name();
                String currentVersion = currentVersion();
                UpdateCandidate candidate;
                try {
                    candidate = findModrinth(minecraftVersion, currentVersion);
                } catch (Exception unavailable) {
                    LOG.debug("Modrinth update metadata unavailable; trying GitHub", unavailable);
                    candidate = null;
                }
                if (candidate == null) candidate = findGitHub(minecraftVersion, currentVersion);
                available = candidate;
                if (candidate != null) LOG.info("Phaze update available: {} for Minecraft {} via {}",
                        candidate.version(), candidate.minecraftVersion(), candidate.source());
            } catch (Exception error) {
                LOG.debug("Phaze update check failed", error);
            }
        });
    }

    private void startInstall(UpdateCandidate candidate) {
        if (candidate == null) return;
        synchronized (this) {
            if (installing || readyToRestart) return;
            installing = true;
        }
        executor.execute(() -> {
            try {
                try {
                    stageAndSchedule(candidate);
                } catch (Exception primaryFailure) {
                    if (candidate.source() != UpdateCandidate.Source.MODRINTH) throw primaryFailure;
                    UpdateCandidate fallback = findGitHub(SharedConstants.getCurrentVersion().name(), currentVersion());
                    if (fallback == null) throw primaryFailure;
                    LOG.info("Modrinth update unavailable; trying GitHub release {}", fallback.version());
                    stageAndSchedule(fallback);
                }
                failedAttempts = 0;
                readyToRestart = true;
                MessengerToasts.showRestartRequired();
            } catch (Exception error) {
                LOG.warn("Phaze update could not be installed", error);
                noticeDismissed = false;
                failedAttempts++;
                MessengerToasts.showUpdateFailed();
            } finally {
                installing = false;
            }
        });
    }

    static String currentVersion() {
        return FabricLoader.getInstance().getModContainer("phaze")
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("0");
    }

    private static UpdateCandidate findModrinth(String minecraftVersion, String currentVersion) throws IOException {
        return selectModrinth(JsonParser.parseString(getText("https://api.modrinth.com/v2/project/"
                + MODRINTH_PROJECT + "/version")).getAsJsonArray(), minecraftVersion, currentVersion);
    }

    static UpdateCandidate selectModrinth(JsonArray versions, String minecraftVersion, String currentVersion) {
        List<PublishedCandidate> candidates = new ArrayList<>();
        for (JsonElement element : versions) {
            if (!element.isJsonObject()) continue;
            JsonObject version = element.getAsJsonObject();
            if (!isModrinthCompatible(version, minecraftVersion)) continue;
            String number = string(version, "version_number");
            if (number == null) continue;
            JsonObject file = firstJar(array(version, "files"));
            if (file == null) continue;
            String url = string(file, "url"), name = string(file, "filename");
            if (name == null || !isAllowedDownloadUrl(url, UpdateCandidate.Source.MODRINTH)) continue;
            JsonObject hashes = object(file, "hashes");
            String sha512 = string(hashes, "sha512");
            candidates.add(new PublishedCandidate(new UpdateCandidate(number, minecraftVersion, safeFileName(name), url, sha512,
                    UpdateCandidate.Source.MODRINTH), publicationTime(version, "date_published")));
        }
        return newest(candidates, currentVersion);
    }

    private static UpdateCandidate findGitHub(String minecraftVersion, String currentVersion) throws IOException {
        return selectGitHub(JsonParser.parseString(getText("https://api.github.com/repos/" + GITHUB_REPOSITORY
                + "/releases?per_page=100")).getAsJsonArray(), minecraftVersion, currentVersion);
    }

    static UpdateCandidate selectGitHub(JsonArray releases, String minecraftVersion, String currentVersion) {
        List<PublishedCandidate> candidates = new ArrayList<>();
        for (JsonElement element : releases) {
            if (!element.isJsonObject()) continue;
            JsonObject release = element.getAsJsonObject();
            if (bool(release, "draft") || bool(release, "prerelease")) continue;
            String version = extractClientVersion(string(release, "tag_name"), string(release, "name"));
            if (version == null) continue;
            for (JsonElement assetElement : array(release, "assets")) {
                if (!assetElement.isJsonObject()) continue;
                JsonObject asset = assetElement.getAsJsonObject();
                String name = string(asset, "name"), url = string(asset, "browser_download_url");
                if (!isGitHubAssetCandidate(name, url, minecraftVersion)) continue;
                candidates.add(new PublishedCandidate(new UpdateCandidate(version, minecraftVersion, safeFileName(name), url, null,
                        UpdateCandidate.Source.GITHUB), publicationTime(release, "published_at")));
            }
        }
        return newest(candidates, currentVersion);
    }

    private record PublishedCandidate(UpdateCandidate candidate, Instant published) { }

    private static UpdateCandidate newest(List<PublishedCandidate> candidates, String currentVersion) {
        // Historic release labels were not monotonic (1.11 preceded 1.2). Only the latest
        // stable publication may be offered; filtering by version first resurrects old builds.
        UpdateCandidate latest = candidates.stream().max(Comparator.comparing(PublishedCandidate::published)
                        .thenComparing(entry -> entry.candidate().version(), UpdateService::compareVersions))
                .map(PublishedCandidate::candidate).orElse(null);
        return latest != null && compareVersions(latest.version(), currentVersion) > 0 ? latest : null;
    }

    private static Instant publicationTime(JsonObject release, String key) {
        try { return Instant.parse(string(release, key)); }
        catch (RuntimeException missingOrInvalid) { return Instant.MIN; }
    }

    private static void stageAndSchedule(UpdateCandidate candidate) throws Exception {
        Path target = installedJar();
        Path staged = stage(candidate, target, UpdateService::open);
        try {
            Process installer = startInstaller(staged, target, ProcessHandle.current().pid());
            if (installer.waitFor(250, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                throw new IOException("The update installer exited before the game stopped (code " + installer.exitValue() + ")");
            }
        } catch (Exception error) {
            Files.deleteIfExists(staged);
            throw error;
        }
    }

    static Path stage(UpdateCandidate candidate, Path currentJar, ConnectionFactory connections) throws Exception {
        if (!isInstallableJar(currentJar)) throw new IOException("The current Phaze JAR location is not a regular file");
        Path directory = currentJar.toAbsolutePath().getParent().resolve(".phaze-update");
        Files.createDirectories(directory);
        // Remote filenames are display metadata; staging names never come from a release path.
        Path partial = directory.resolve(UUID.randomUUID() + ".part");
        Path staged = directory.resolve(UUID.randomUUID() + ".jar");
        try {
            download(candidate.downloadUrl(), partial, candidate.source(), connections);
            verifyJar(partial, candidate);
            try {
                Files.move(partial, staged, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(partial, staged);
            }
            return staged;
        } catch (Exception error) {
            Files.deleteIfExists(partial);
            Files.deleteIfExists(staged);
            throw error;
        }
    }

    private static Path installedJar() {
        return FabricLoader.getInstance().getModContainer("phaze").map(UpdateService::originJar).orElse(null);
    }

    private static Path originJar(ModContainer container) {
        try {
            ModOrigin origin = container.getOrigin();
            if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return null;
            Path path = origin.getPaths().getFirst().toAbsolutePath().normalize();
            return isInstallableJar(path) ? path : null;
        } catch (RuntimeException error) {
            return null;
        }
    }

    /** The helper replaces only the loaded mod, and only after the game process exits. */
    static Process startInstaller(Path staged, Path target, long parentPid) throws IOException {
        Path directory = staged.toAbsolutePath().getParent();
        if (directory == null || target == null || parentPid <= 0) throw new IOException("Invalid update installation paths");
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        Path script = directory.resolve("install-update-" + UUID.randomUUID() + (windows ? ".ps1" : ".sh"));
        Path backup = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + ".phaze-backup");
        String scriptText;
        ProcessBuilder builder;
        if (windows) {
            scriptText = "$ErrorActionPreference = 'Stop'\n"
                    + "$gamePid = " + parentPid + "\n"
                    + "while (Get-Process -Id $gamePid -ErrorAction SilentlyContinue) { Start-Sleep -Milliseconds 500 }\n"
                    + "$staged = '" + powershellLiteral(staged) + "'\n$target = '" + powershellLiteral(target)
                    + "'\n$backup = '" + powershellLiteral(backup) + "'\n"
                    + "if (-not (Test-Path -LiteralPath $staged -PathType Leaf)) { exit 2 }\n"
                    + "$moved = $false\n"
                    + "try { if (Test-Path -LiteralPath $target) { Move-Item -LiteralPath $target -Destination $backup; $moved = $true }\n"
                    + "  Move-Item -LiteralPath $staged -Destination $target\n"
                    + "} catch { if ($moved) { Move-Item -LiteralPath $backup -Destination $target -Force }; exit 3 }\n"
                    + "try { if ($moved) { Remove-Item -LiteralPath $backup -Force }; Remove-Item -LiteralPath $PSCommandPath -Force; Remove-Item -LiteralPath $PSScriptRoot -ErrorAction SilentlyContinue } catch {}\n";
            Files.writeString(script, "\uFEFF" + scriptText, StandardCharsets.UTF_8);
            builder = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", script.toString());
        } else {
            scriptText = "#!/bin/sh\nwhile kill -0 " + parentPid + " 2>/dev/null; do sleep 0.5; done\n"
                    + "staged='" + shellLiteral(staged) + "'\ntarget='" + shellLiteral(target)
                    + "'\nbackup='" + shellLiteral(backup) + "'\n"
                    + "[ -f \"$staged\" ] || exit 2\nmoved=0\n"
                    + "if [ -e \"$target\" ]; then mv -f -- \"$target\" \"$backup\" || exit 3; moved=1; fi\n"
                    + "if ! mv -f -- \"$staged\" \"$target\"; then [ \"$moved\" = 0 ] || mv -f -- \"$backup\" \"$target\"; exit 3; fi\n"
                    + "rm -f -- \"$backup\" \"$0\"\nrmdir -- '" + shellLiteral(directory) + "' 2>/dev/null || true\n";
            Files.writeString(script, scriptText, StandardCharsets.UTF_8);
            builder = new ProcessBuilder("/bin/sh", script.toString());
        }
        try {
            return builder.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException error) {
            Files.deleteIfExists(script);
            throw error;
        }
    }

    private static String powershellLiteral(Path path) { return path.toAbsolutePath().toString().replace("'", "''"); }
    private static String shellLiteral(Path path) { return path.toAbsolutePath().toString().replace("'", "'\\''"); }

    @FunctionalInterface
    interface ConnectionFactory { HttpURLConnection open(String url) throws IOException; }

    static void download(String url, Path destination, UpdateCandidate.Source source, ConnectionFactory connections) throws IOException {
        for (int redirects = 0; redirects <= 5; redirects++) {
            if (!isAllowedDownloadUrl(url, source)) throw new IOException("Untrusted update download URL");
            HttpURLConnection connection = connections.open(url);
            connection.setInstanceFollowRedirects(false);
            try {
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("Update redirect is missing its location");
                    url = URI.create(url).resolve(location).toString();
                    continue;
                }
                if (status != 200) throw new IOException("Update download returned HTTP " + status);
                long length = connection.getContentLengthLong();
                if (length > MAX_JAR_BYTES) throw new IOException("Update is too large");
                try (InputStream input = new BufferedInputStream(connection.getInputStream());
                     var output = new BufferedOutputStream(Files.newOutputStream(destination))) {
                    byte[] buffer = new byte[64 * 1024];
                    long total = 0;
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        total += count;
                        if (total > MAX_JAR_BYTES) throw new IOException("Update is too large");
                        output.write(buffer, 0, count);
                    }
                    if (length >= 0 && length != total) throw new IOException("Update download was interrupted");
                }
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many update redirects");
    }

    static void verifyJar(Path file, UpdateCandidate candidate) throws Exception {
        if (!Files.isRegularFile(file) || Files.size(file) < 128) throw new IOException("Downloaded update is empty");
        if (candidate.sha512() != null && !candidate.sha512().isBlank()
                && !candidate.sha512().equalsIgnoreCase(digest(file))) {
            throw new IOException("Downloaded update checksum does not match the release metadata");
        }
        try (JarFile jar = new JarFile(file.toFile())) {
            var entry = jar.getJarEntry("fabric.mod.json");
            if (entry == null) throw new IOException("Downloaded file is not a Fabric mod");
            JsonObject metadata;
            try (InputStream input = jar.getInputStream(entry)) {
                byte[] data = input.readNBytes(MAX_JSON_BYTES + 1);
                if (data.length > MAX_JSON_BYTES) throw new IOException("Downloaded mod metadata is too large");
                metadata = JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject();
            }
            if (!"phaze".equals(string(metadata, "id")) || !candidate.version().equals(string(metadata, "version"))) {
                throw new IOException("Downloaded JAR is not the selected Phaze version");
            }
            JsonObject dependencies = object(metadata, "depends");
            if (dependencies == null || !dependencies.has("minecraft")
                    || !matchesMinecraft(dependencies.get("minecraft"), candidate.minecraftVersion())) {
                throw new IOException("Downloaded JAR is not compatible with Minecraft " + candidate.minecraftVersion());
            }
        }
    }

    private static String digest(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-512");
        try (InputStream input = new BufferedInputStream(Files.newInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(30_000);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setRequestProperty("Accept", "application/json");
        return connection;
    }

    static boolean isModrinthCompatible(JsonObject version, String minecraftVersion) {
        return contains(version, "game_versions", minecraftVersion) && contains(version, "loaders", "fabric")
                && "release".equals(string(version, "version_type"));
    }

    static boolean matchesMinecraft(JsonElement requirement, String minecraftVersion) {
        try {
            if (requirement.isJsonArray()) {
                for (JsonElement item : requirement.getAsJsonArray()) if (matchesMinecraft(item, minecraftVersion)) return true;
                return false;
            }
            return VersionPredicate.parse(requirement.getAsString()).test(Version.parse(minecraftVersion));
        } catch (Exception invalid) {
            return false;
        }
    }

    static boolean isGitHubAssetCandidate(String name, String url, String minecraftVersion) {
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".jar")
                || name.toLowerCase(Locale.ROOT).matches(".*(?:-sources|-dev|-javadoc)\\.jar$")) return false;
        return Pattern.compile("(?<![\\d.])" + Pattern.quote(minecraftVersion) + "(?!\\d|\\.\\d)").matcher(name).find()
                && isAllowedDownloadUrl(url, UpdateCandidate.Source.GITHUB);
    }

    static boolean isInstallableJar(Path path) {
        return path != null && Files.isRegularFile(path)
                && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    static UpdateCandidate choosePreferred(UpdateCandidate modrinth, UpdateCandidate github, String currentVersion) {
        if (modrinth != null && compareVersions(modrinth.version(), currentVersion) > 0) return modrinth;
        if (github != null && compareVersions(github.version(), currentVersion) > 0) return github;
        return null;
    }

    static boolean isAllowedDownloadUrl(String url, UpdateCandidate.Source source) {
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getHost() == null) return false;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            return source == UpdateCandidate.Source.MODRINTH ? host.equals("cdn.modrinth.com")
                    : source == UpdateCandidate.Source.GITHUB && (host.equals("github.com")
                    || host.endsWith(".github.com") || host.endsWith(".githubusercontent.com"));
        } catch (IllegalArgumentException | NullPointerException invalid) {
            return false;
        }
    }

    private static String getText(String url) throws IOException {
        HttpURLConnection connection = open(url);
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new IOException("Update metadata returned HTTP " + status);
            try (InputStream input = new BufferedInputStream(connection.getInputStream())) {
                byte[] data = input.readNBytes(MAX_JSON_BYTES + 1);
                if (data.length > MAX_JSON_BYTES) throw new IOException("Update metadata is too large");
                return new String(data, StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static List<BigInteger> numericParts(String value) {
        List<BigInteger> result = new ArrayList<>();
        if (value == null) return result;
        for (String piece : value.strip().replaceFirst("(?i)^v", "").split("[.-]")) {
            Matcher matcher = NUMBER.matcher(piece);
            result.add(matcher.find() ? new BigInteger(matcher.group()) : BigInteger.ZERO);
        }
        return result;
    }

    private static String extractClientVersion(String tag, String name) {
        String result = find(VERSION_WITH_V, tag);
        if (result != null) return result;
        result = find(VERSION_WITH_V, name);
        return result != null ? result : find(VERSION, tag);
    }

    private static String find(Pattern pattern, String value) {
        if (value == null) return null;
        Matcher matcher = pattern.matcher(value);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static JsonObject firstJar(JsonArray files) {
        JsonObject fallback = null;
        for (JsonElement element : files) {
            if (!element.isJsonObject()) continue;
            JsonObject file = element.getAsJsonObject();
            String name = string(file, "filename");
            if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".jar")) continue;
            if (bool(file, "primary")) return file;
            if (fallback == null) fallback = file;
        }
        return fallback;
    }

    private static boolean contains(JsonObject object, String key, String value) {
        for (JsonElement element : array(object, key)) if (element.isJsonPrimitive() && value.equals(element.getAsString())) return true;
        return false;
    }

    private static JsonArray array(JsonObject object, String key) {
        return object != null && object.has(key) && object.get(key).isJsonArray() ? object.getAsJsonArray(key) : new JsonArray();
    }

    private static JsonObject object(JsonObject object, String key) {
        return object != null && object.has(key) && object.get(key).isJsonObject() ? object.getAsJsonObject(key) : null;
    }

    private static String string(JsonObject object, String key) {
        return object != null && object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : null;
    }

    private static boolean bool(JsonObject object, String key) { return Boolean.parseBoolean(string(object, key)); }

    private static String safeFileName(String fileName) {
        String cleaned = fileName.replace('\\', '/');
        return cleaned.substring(cleaned.lastIndexOf('/') + 1);
    }
}
