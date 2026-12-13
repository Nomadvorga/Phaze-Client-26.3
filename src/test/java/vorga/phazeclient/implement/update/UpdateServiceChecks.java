package vorga.phazeclient.implement.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** Offline metadata selection and the real download/staging path, using controlled HTTP responses. */
public final class UpdateServiceChecks {
    private static final String MC = "26.3";
    private static final String CDN = "https://cdn.modrinth.com/data/update.jar";
    private static final String GITHUB = "https://github.com/Nomadvorga/PhazeClient-26.3/releases/download/v1.12/";
    private static int checks;

    public static void main(String[] args) throws Exception {
        check(UpdateService.compareVersions("1.2", "1.12") < 0, "versions sort numerically");
        check(UpdateService.compareVersions("v1.12", "1.12.0") == 0, "v prefix and trailing zeroes are equivalent");
        check(UpdateService.compareVersions("26.3", "26.11") < 0, "Minecraft versions sort numerically");
        check(UpdateService.compareVersions("1.9999999999999999999999999", "1.12") > 0, "large remote components cannot overflow");
        metadata();
        urls();
        Path sandbox = Files.createTempDirectory("phaze-update-service-");
        try {
            jarValidation(sandbox);
            staging(sandbox);
        } finally {
            try (var paths = Files.walk(sandbox)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
        System.out.println("Update service checks passed: " + checks
                + " (metadata selection, Minecraft compatibility, checksums, redirects, size limits and staging cleanup)");
    }

    private static void metadata() {
        JsonArray versions = new JsonArray();
        versions.add(modrinth("1.4", MC, "fabric", "release"));
        versions.add(modrinth("1.12", MC, "fabric", "release"));
        versions.add(modrinth("99.0", "26.11", "fabric", "release"));
        versions.add(modrinth("90.0", MC, "forge", "release"));
        versions.add(modrinth("80.0", MC, "fabric", "beta"));
        versions.add(modrinth("70.0", MC, "fabric", "alpha"));
        versions.add(JsonParser.parseString("{\"files\":false,\"loaders\":null}"));
        versions.add("unexpected entry");
        UpdateCandidate selected = UpdateService.selectModrinth(versions, MC, "1.3");
        check(selected != null && selected.version().equals("1.12") && selected.minecraftVersion().equals(MC),
                "highest stable Fabric release for exactly 26.3 wins");
        check(selected.source() == UpdateCandidate.Source.MODRINTH, "Modrinth source is retained");
        check(UpdateService.selectModrinth(versions, MC, "1.12") == null, "same and older releases are not offered");
        JsonObject primary = modrinth("1.13", MC, "fabric", "release");
        JsonObject other = primary.getAsJsonArray("files").get(0).getAsJsonObject().deepCopy();
        other.addProperty("primary", false);
        other.addProperty("filename", "fallback.jar");
        primary.getAsJsonArray("files").add(other);
        primary.getAsJsonArray("files").get(0).getAsJsonObject().addProperty("filename", "primary.jar");
        versions.add(primary);
        check(UpdateService.selectModrinth(versions, MC, "1.3").fileName().equals("primary.jar"), "primary JAR is selected");
        JsonArray historical = new JsonArray();
        JsonObject oldLabel = modrinth("1.11", MC, "fabric", "release");
        oldLabel.addProperty("date_published", "2026-10-09T15:52:03Z");
        JsonObject latest = modrinth("1.2", MC, "fabric", "release");
        latest.addProperty("date_published", "2026-12-01T19:01:39Z");
        historical.add(latest); historical.add(oldLabel);
        check(UpdateService.selectModrinth(historical, MC, "1.3") == null, "historical 1.11 label cannot supersede installed 1.3 when latest publication is 1.2");
        check(UpdateService.selectModrinth(historical, MC, "1.1").version().equals("1.2"), "latest publication wins over older nonmonotonic labels");
        check(UpdateService.selectModrinth(historical, MC, "1.2") == null, "installed latest publication does not resurrect old 1.11");

        JsonArray releases = new JsonArray();
        releases.add(github("v1.4", "Phaze v1.4", MC));
        releases.add(github("v1.12", "Phaze v1.12", MC));
        releases.add(github("v99.0", "Phaze v99.0", "26.11"));
        JsonObject draft = github("v80.0", "draft", MC);
        draft.addProperty("draft", true);
        releases.add(draft);
        JsonObject prerelease = github("v70.0", "beta", MC);
        prerelease.addProperty("prerelease", true);
        releases.add(prerelease);
        releases.add(github("panorama-assets-v2", "Panorama assets", MC));
        releases.add(JsonParser.parseString("{\"assets\":true}"));
        selected = UpdateService.selectGitHub(releases, MC, "1.3");
        check(selected != null && selected.version().equals("1.12"), "GitHub ignores drafts, prereleases, panoramas and wrong Minecraft");
        check(UpdateService.selectGitHub(releases, MC, "1.12") == null, "GitHub does not offer installed versions");
        JsonArray historicalGitHub = new JsonArray();
        JsonObject oldGitHub = github("v1.11", "old", MC), latestGitHub = github("v1.2", "latest", MC);
        oldGitHub.addProperty("published_at", "2026-10-09T15:52:03Z");
        latestGitHub.addProperty("published_at", "2026-12-01T19:01:39Z");
        historicalGitHub.add(oldGitHub); historicalGitHub.add(latestGitHub);
        check(UpdateService.selectGitHub(historicalGitHub, MC, "1.3") == null, "GitHub also ignores older historical labels");
        check(UpdateService.selectGitHub(historicalGitHub, MC, "1.1").version().equals("1.2"), "latest stable GitHub publication wins");
        JsonArray named = new JsonArray();
        named.add(github("release-2026", "Phaze Client 26.3 v1.15", MC));
        check(UpdateService.selectGitHub(named, MC, "1.3").version().equals("1.15"), "client version is extracted from a release title");
        UpdateCandidate mr = candidate("1.12", null), gh = new UpdateCandidate("1.11", MC, "fallback.jar", GITHUB + "file.jar", null, UpdateCandidate.Source.GITHUB);
        check(UpdateService.choosePreferred(mr, gh, "1.3") == mr, "Modrinth has priority");
        check(UpdateService.choosePreferred(null, gh, "1.3") == gh, "GitHub is the fallback");
        check(UpdateService.choosePreferred(null, gh, "1.11") == null, "fallback cannot downgrade");

        check(UpdateService.matchesMinecraft(JsonParser.parseString("\"~26.3\""), MC), "Fabric version predicates are accepted");
        check(UpdateService.matchesMinecraft(JsonParser.parseString("[\"1.20.1\",\"26.3\"]"), MC), "dependency arrays use OR semantics");
        check(!UpdateService.matchesMinecraft(JsonParser.parseString("\"26.11\""), MC), "incompatible JAR requirement is rejected");
        check(!UpdateService.matchesMinecraft(JsonParser.parseString("{}"), MC), "invalid requirements fail closed");
    }

    private static void urls() {
        check(UpdateService.isGitHubAssetCandidate("PhazeClient-26.3-v1.12.jar", GITHUB + "file.jar", MC), "matching GitHub release asset is accepted");
        for (String name : List.of("PhazeClient-26.30-v1.12.jar", "PhazeClient-26.3.1.jar", "PhazeClient-26.11.jar",
                "PhazeClient.jar", "PhazeClient-26.3-v1.12-sources.jar", "PhazeClient-26.3-v1.12-dev.jar")) {
            check(!UpdateService.isGitHubAssetCandidate(name, GITHUB + "file.jar", MC), "wrong or development asset is rejected: " + name);
        }
        for (String url : List.of("http://cdn.modrinth.com/a.jar", "https://cdn.modrinth.com.evil.example/a.jar",
                "https://evil.example/a.jar", "file:///C:/update.jar", "https://user@cdn.modrinth.com/a.jar", "https://cdn.modrinth.com:8443/a.jar")) {
            check(!UpdateService.isAllowedDownloadUrl(url, UpdateCandidate.Source.MODRINTH), "untrusted URL rejected: " + url);
        }
        check(!UpdateService.isAllowedDownloadUrl(null, UpdateCandidate.Source.GITHUB), "missing URL rejected");
        check(UpdateService.isAllowedDownloadUrl("https://release-assets.githubusercontent.com/file.jar", UpdateCandidate.Source.GITHUB), "GitHub CDN redirect allowed");
    }

    private static void jarValidation(Path sandbox) throws Exception {
        Path valid = jar(sandbox.resolve("valid.jar"), "phaze", "1.12", "~26.3");
        UpdateService.verifyJar(valid, candidate("1.12", sha512(Files.readAllBytes(valid))));
        check(true, "correct mod, version, Minecraft and checksum pass validation");
        reject(() -> UpdateService.verifyJar(valid, candidate("1.12", "bad")), "bad SHA-512 rejected");
        reject(() -> UpdateService.verifyJar(valid, candidate("1.13", null)), "different client version rejected");
        Path wrongMod = jar(sandbox.resolve("wrong-mod.jar"), "another_mod", "1.12", MC);
        reject(() -> UpdateService.verifyJar(wrongMod, candidate("1.12", null)), "different mod rejected");
        Path wrongGame = jar(sandbox.resolve("wrong-game.jar"), "phaze", "1.12", "26.11");
        reject(() -> UpdateService.verifyJar(wrongGame, candidate("1.12", null)), "different Minecraft JAR rejected");
        Path corrupt = sandbox.resolve("corrupt.jar");
        Files.write(corrupt, new byte[1024]);
        reject(() -> UpdateService.verifyJar(corrupt, candidate("1.12", null)), "corrupt ZIP rejected");
        Path empty = Files.createFile(sandbox.resolve("empty.jar"));
        reject(() -> UpdateService.verifyJar(empty, candidate("1.12", null)), "empty JAR rejected");
        Path missing = sandbox.resolve("missing-metadata.jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(missing))) {
            output.putNextEntry(new JarEntry("unrelated.txt"));
            output.write(new byte[256]);
        }
        reject(() -> UpdateService.verifyJar(missing, candidate("1.12", null)), "missing fabric.mod.json rejected");
    }

    private static void staging(Path sandbox) throws Exception {
        Path target = jar(sandbox.resolve("installed.jar"), "phaze", "1.3", MC);
        byte[] before = Files.readAllBytes(target);
        byte[] payload = Files.readAllBytes(sandbox.resolve("valid.jar"));
        List<Response> opened = new ArrayList<>();
        UpdateService.ConnectionFactory ok = url -> {
            Response response = new Response(url, 200, payload, payload.length, null);
            opened.add(response);
            return response;
        };
        Path staged = UpdateService.stage(candidate("1.12", sha512(payload)), target, ok);
        check(Files.isRegularFile(staged) && staged.getParent().getFileName().toString().equals(".phaze-update"), "validated update is staged beside the loaded mod");
        check(java.util.Arrays.equals(Files.readAllBytes(target), before), "staging leaves the installed JAR untouched");
        check(opened.getFirst().disconnected, "successful connection is closed");
        Files.delete(staged);
        reject(() -> UpdateService.stage(candidate("1.12", "incorrect hash"), target, ok), "checksum failure aborts staging");
        emptyStaging(target);
        reject(() -> UpdateService.stage(candidate("1.12", null), target, url -> new Response(url, 404, payload, payload.length, null)), "HTTP failure aborts staging");
        emptyStaging(target);
        Response tooLarge = new Response(CDN, 200, payload, 128L * 1024 * 1024 + 1, null);
        reject(() -> UpdateService.stage(candidate("1.12", null), target, url -> tooLarge), "oversize Content-Length rejected before reading");
        check(!tooLarge.read && tooLarge.disconnected, "oversize response is disconnected without downloading");
        emptyStaging(target);
        reject(() -> UpdateService.stage(candidate("1.12", null), target, url -> new Response(url, 200, payload, payload.length + 20L, null)), "truncated download rejected");
        emptyStaging(target);
        reject(() -> UpdateService.stage(candidate("1.12", null), target, url -> new Response(url, 200, new byte[1024], 1024, null)), "corrupt download rejected");
        emptyStaging(target);
        int[] redirects = {0};
        Path redirected = UpdateService.stage(candidate("1.12", null), target, url -> {
            redirects[0]++;
            return url.equals(CDN) ? new Response(url, 302, new byte[0], 0, "/redirected.jar")
                    : new Response(url, 200, payload, payload.length, null);
        });
        check(redirects[0] == 2, "relative redirect to trusted CDN followed");
        Files.delete(redirected);
        redirects[0] = 0;
        reject(() -> UpdateService.stage(candidate("1.12", null), target, url -> {
            redirects[0]++;
            return new Response(url, 302, new byte[0], 0, "https://evil.example/file.jar");
        }), "redirect to untrusted host rejected");
        check(redirects[0] == 1, "untrusted redirect is rejected before opening the next connection");
        emptyStaging(target);
        reject(() -> UpdateService.stage(candidate("1.12", null), target, url -> new Response(url, 302, new byte[0], 0, CDN)), "redirect loop is bounded");
        emptyStaging(target);
        Path streamDestination = sandbox.resolve("stream.part");
        Response streamTooLarge = new Response(CDN, 200, new byte[0], -1, null) {
            @Override public InputStream getInputStream() {
                return new InputStream() {
                    long remaining = 128L * 1024 * 1024 + 1;
                    @Override public int read() { if (remaining-- <= 0) return -1; return 0; }
                    @Override public int read(byte[] bytes, int offset, int length) {
                        if (remaining <= 0) return -1;
                        int count = (int) Math.min(remaining, length);
                        remaining -= count;
                        return count;
                    }
                };
            }
        };
        reject(() -> UpdateService.download(CDN, streamDestination, UpdateCandidate.Source.MODRINTH, url -> streamTooLarge), "stream size limit also applies without Content-Length");
        check(streamTooLarge.disconnected, "oversize stream is disconnected");
        Files.deleteIfExists(streamDestination);
        check(java.util.Arrays.equals(Files.readAllBytes(target), before), "all failures preserve the installed version");
    }

    private static void emptyStaging(Path target) throws Exception {
        try (var paths = Files.list(target.getParent().resolve(".phaze-update"))) {
            check(paths.findAny().isEmpty(), "failed staging removes temporary files");
        }
    }

    static Path jar(Path path, String id, String version, String minecraft) throws IOException {
        JsonObject metadata = new JsonObject();
        metadata.addProperty("id", id);
        metadata.addProperty("version", version);
        JsonObject depends = new JsonObject();
        depends.addProperty("minecraft", minecraft);
        metadata.add("depends", depends);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(path))) {
            output.putNextEntry(new JarEntry("fabric.mod.json"));
            output.write(metadata.toString().getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
            output.putNextEntry(new JarEntry("payload.txt"));
            output.write("Phaze update fixture".getBytes(StandardCharsets.UTF_8));
        }
        return path;
    }

    private static JsonObject modrinth(String version, String mc, String loader, String type) {
        JsonObject result = new JsonObject();
        result.addProperty("version_number", version);
        result.addProperty("version_type", type);
        JsonArray games = new JsonArray(), loaders = new JsonArray(), files = new JsonArray();
        games.add(mc); loaders.add(loader);
        JsonObject file = new JsonObject();
        file.addProperty("filename", "PhazeClient-" + mc + "-v" + version + ".jar");
        file.addProperty("url", CDN);
        file.addProperty("primary", true);
        files.add(file);
        result.add("game_versions", games); result.add("loaders", loaders); result.add("files", files);
        return result;
    }

    private static JsonObject github(String tag, String name, String mc) {
        JsonObject result = new JsonObject(), asset = new JsonObject();
        result.addProperty("tag_name", tag); result.addProperty("name", name);
        asset.addProperty("name", "PhazeClient-" + mc + "-v1.12.jar");
        asset.addProperty("browser_download_url", GITHUB + "file.jar");
        JsonArray assets = new JsonArray(); assets.add(asset); result.add("assets", assets);
        return result;
    }

    private static UpdateCandidate candidate(String version, String sha) {
        return new UpdateCandidate(version, MC, "PhazeClient.jar", CDN, sha, UpdateCandidate.Source.MODRINTH);
    }

    private static String sha512(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(bytes));
    }

    private static class Response extends HttpURLConnection {
        private final int status;
        private final byte[] payload;
        private final long length;
        private final String location;
        boolean disconnected, read;
        Response(String url, int status, byte[] payload, long length, String location) throws IOException {
            super(URI.create(url).toURL());
            this.status = status; this.payload = payload; this.length = length; this.location = location;
        }
        @Override public int getResponseCode() { return status; }
        @Override public long getContentLengthLong() { return length; }
        @Override public String getHeaderField(String key) { return key.equals("Location") ? location : null; }
        @Override public InputStream getInputStream() { read = true; return new ByteArrayInputStream(payload); }
        @Override public void disconnect() { disconnected = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }

    @FunctionalInterface private interface Checked { void run() throws Exception; }
    private static void reject(Checked action, String message) throws Exception {
        try { action.run(); } catch (Exception expected) { checks++; return; }
        throw new AssertionError(message);
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
