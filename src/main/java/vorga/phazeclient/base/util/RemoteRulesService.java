package vorga.phazeclient.base.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPOutputStream;
import net.minecraft.client.Minecraft;

/**
 * Polls the phaze-rules-api for the current per-server module-disable
 * rule set and exposes a fast {@link #isModuleBlocked(String)} probe
 * for the rest of the client to consult.
 *
 * <h3>Lifecycle</h3>
 * Singleton; {@link #start()} is called once from {@link
 * vorga.phazeclient.core.Main#onInitialize()}. From there:
 * <ul>
 *   <li>An <strong>immediate</strong> fetch fires at startup so the
 *       first set of remote rules is applied as soon as the player
 *       lands on the main menu (or directly into a world, when the
 *       game was launched via {@code --server}).</li>
 *   <li>Then a daemon scheduler runs every {@value #HEARTBEAT_SECONDS}
 *       seconds and refreshes if the snapshot is stale.</li>
 *   <li>Server-change responsiveness is handled out-of-band by
 *       {@link vorga.phazeclient.mixins.ClientPlayerEntityMixin}: when
 *       it observes the host change it calls {@link #requestRefresh()},
 *       so locks for the new server take effect within one tick instead
 *       of waiting for the next 10-minute heartbeat.</li>
 * </ul>
 *
 * <h3>Outage handling</h3>
 * We keep the last valid remote blocklist and only switch to a
 * strict lockdown after a long API outage. This avoids the simplest
 * bypass where a player just cuts network access to make the client
 * instantly forget the server rules.
 *
 * <h3>Configuration</h3>
 * The base URL defaults to the production Cloudflare deployment.
 * Override with the JVM system property {@code -Dphaze.rules.api=...}
 * to point at a local dev backend, or set it to an empty string to
 * disable the service entirely (useful for offline development).
 */
public final class RemoteRulesService {

    private static final Logger LOG = LoggerFactory.getLogger("PhazeRules");
    private static final Set<String> OFFLINE_FALLBACK_HIDDEN_MODULES = Set.of(
            "auc_helper",
            "auto_respawn",
            "auto_eat",
            "autonear",
            "autopotion",
            "autoreissue",
            "autoswap",
            "binds",
            "elytrautility",
            "fast_swap",
            "shifttap"
    );

    /**
     * Default base URL - the standalone Worker on workers.dev rather
     * than the Pages domain. Both serve the exact same Hono app off
     * the same D1 database, but TSPU/DPI in RU has been spotted
     * blocking {@code *.pages.dev} TLS handshakes while letting
     * {@code *.workers.dev} through. The admin dashboard still lives
     * on pages.dev (the browser handles its own TLS quirks); this is
     * just the polling endpoint for the mod.
     *
     * <p>For local backend development, override with
     * {@code -Dphaze.rules.api=http://127.0.0.1:3001} on the JVM
     * command line.
     */
    private static final String DEFAULT_API_BASE = "https://phazeclient.ru";

    /**
     * Period for the staleness-refresh loop. With the heartbeat and the
     * minimum-refresh-interval unified into a single value, the
     * scheduler does exactly one network call per cycle whenever the
     * cached snapshot exists and the host is non-empty; admin edits
     * propagate within ~one period without the player reconnecting.
     *
     * <p>Server-change responsiveness is NOT handled here - the
     * heartbeat would observe it on its next tick (up to 10 minutes of lag).
     * Instead, {@link vorga.phazeclient.mixins.ClientPlayerEntityMixin}
     * watches the host string on every client tick and calls
     * {@link #requestRefresh()} the moment it changes, which forces an
     * immediate out-of-band fetch independently of this period.
     */
    private static final long HEARTBEAT_SECONDS = 600L;

    /** Min interval between actual HTTP refreshes when the host hasn't changed. */
    private static final long REFRESH_INTERVAL_SECONDS = 600L;
    private static final long LOCKDOWN_AFTER_MS = 20L * 60L * 1000L;
    private static final long STARTUP_GRACE_MS = 45_000L;

    /** Failed polls retry on this backoff instead of waiting a whole heartbeat period. */
    private static final long RETRY_MIN_MS = 3_000L;
    private static final long RETRY_MAX_MS = 60_000L;

    private static final long MANIFEST_RETRY_MIN_MS = 15_000L;
    private static final long MANIFEST_RETRY_MAX_MS = 15L * 60L * 1_000L;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;

    static {
        // Best-effort hint - this property only takes effect if
        // networking hasn't been initialized yet by the JVM. In the
        // Minecraft process Mojang's authlib already opened a few
        // sockets long before our class loads, so this often does
        // nothing. The real IPv4 enforcement happens in fetch() below
        // by manually resolving the hostname and picking the first
        // Inet4Address ourselves.
        System.setProperty("java.net.preferIPv4Stack", "true");
        System.setProperty("java.net.preferIPv6Addresses", "false");
    }

    /**
     * Lazy-init holder. Decouples the singleton from the enclosing
     * class's {@code <clinit>} so the constructor only fires when
     * something actually calls {@link #getInstance()}. This dodges the
     * forward-reference foot-gun where a static {@code INSTANCE} field
     * declared above the {@code Duration} constants would observe them
     * as {@code null} during {@code <clinit>}, and as a bonus keeps the
     * service's HTTP client / executor out of the address space until
     * the mod actually wants them.
     */
    private static final class Holder {
        static final RemoteRulesService INSTANCE = new RemoteRulesService();
    }

    public static RemoteRulesService getInstance() {
        return Holder.INSTANCE;
    }

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "phaze-rules-poll");
                t.setDaemon(true);
                return t;
            });

    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean refreshInFlight = new AtomicBoolean(false);
    private final AtomicBoolean retryScheduled = new AtomicBoolean(false);
    private volatile long retryDelayMs = RETRY_MIN_MS;

    private final AtomicBoolean manifestUploaded = new AtomicBoolean(false);
    private final AtomicBoolean manifestRetryScheduled = new AtomicBoolean(false);
    private volatile long manifestRetryAtMs;
    private volatile long manifestRetryDelayMs = MANIFEST_RETRY_MIN_MS;

    private final String apiBase;
    private final boolean enabled;
    private final String clientId;

    private volatile Set<String> blocked = Collections.emptySet();

    /**
     * Modules the API has explicitly marked allowed for the current
     * host. Distinct from "not in {@link #blocked}": an entry here is
     * a positive statement from the operator, and it outranks the
     * hard-coded server whitelists compiled into the client - see
     * {@link vorga.phazeclient.api.feature.module.Module#isServerLocked()}.
     *
     * <p>The API has always returned this list; until now the client
     * parsed only {@code blocked}, so the panel could add a lock but
     * never lift one.
     */
    private volatile Set<String> allowed = Collections.emptySet();
    private volatile String lastHost = null;          // null = "never refreshed yet"
    private volatile long lastRefreshMs = 0L;
    private volatile long lastSuccessfulFetchMs = 0L;
    private final long serviceStartMs = System.currentTimeMillis();

    /**
     * Last known online-client count from the most recent successful
     * /api/module-rules response. Negative values signal "unknown yet"
     * (no successful poll since startup) and the UI surfaces those as
     * a placeholder rather than as zero.
     */
    private volatile int onlineCount = -1;

    private RemoteRulesService() {
        String configured = System.getProperty("phaze.rules.api", DEFAULT_API_BASE);
        // Trim trailing slashes so we can append /api/... cleanly.
        while (configured.endsWith("/")) {
            configured = configured.substring(0, configured.length() - 1);
        }
        this.apiBase = configured;
        this.enabled = !configured.isEmpty();
        this.clientId = loadOrCreateClientId();
    }

    /**
     * Returns the most recently observed count of distinct mod
     * clients that have polled the API in the last few minutes, or a
     * negative number if we haven't received any successful poll
     * since the mod started. The {@link
     * vorga.phazeclient.mixins.TitleScreenOnlineCounterMixin TitleScreen mixin}
     * uses this to decide whether to render a real number or a
     * placeholder.
     */
    public int getOnlineCount() {
        return onlineCount;
    }

    public boolean isKnownClientUser(String username) {
        return PhazePlayerPresence.getInstance().isKnownUser(username);
    }

    /** Stable random identity for this install. See {@link #loadOrCreateClientId()}. */
    public String getClientId() {
        return clientId;
    }

    /**
     * Base URL of the rules backend, trailing slashes stripped. Empty
     * when the service is disabled via {@code -Dphaze.rules.api=}.
     * Shared with {@link PhazeEventService} and the cloud-config
     * client so the whole mod talks to one host.
     */
    public String getApiBase() {
        return apiBase;
    }

    /**
     * True when the API has explicitly allowed this module on the
     * current server. Callers use it to override a local whitelist -
     * an explicit allow from the operator is newer and more specific
     * than a list compiled into the jar months ago.
     */
    public boolean isModuleExplicitlyAllowed(String moduleId) {
        if (moduleId == null || moduleId.isEmpty()) {
            return false;
        }
        // An outage must not let a stale allow linger: without a fresh
        // answer we fall back to whatever the client ships with.
        if (isRulesApiUnavailableNow()) {
            return false;
        }
        return allowed.contains(moduleId.toLowerCase());
    }

    /**
     * Current launcher username, if the client session is available.
     * This is sent alongside the heartbeat so the dashboard can show
     * a real nick and avatar instead of just the opaque client id.
     */
    private String getCurrentUsername() {
        try {
            Minecraft client = Minecraft.getInstance();
            if (client == null || client.getUser() == null) return null;
            String username = client.getUser().getName();
            return username == null || username.isBlank() ? null : username;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Reads the persisted client UUID from
     * {@code <minecraft>/Phaze/files/client_id}, or generates and
     * writes a fresh one on first run. The file deliberately lives
     * next to the existing config plumbing so a player who wipes
     * their {@code Phaze/} directory also resets their identity -
     * useful for testing the online counter without coordinating
     * across machines.
     *
     * <p>Privacy: the value is a vanilla UUIDv4, not derived from
     * Mojang username, IP, or hardware. The server only ever uses
     * it as a primary key into the heartbeat table; nothing about
     * the player gets sent.
     */
    private String loadOrCreateClientId() {
        try {
            Minecraft client = Minecraft.getInstance();
            Path runDir = client != null
                    ? client.gameDirectory.toPath()
                    : Path.of(".");
            Path file = runDir.resolve("Phaze").resolve("files").resolve("client_id");

            if (Files.exists(file)) {
                String existing = Files.readString(file, StandardCharsets.UTF_8).trim();
                // Validate so a hand-edited / corrupt file gets
                // replaced instead of silently producing a 400 from
                // the worker every minute.
                try {
                    UUID parsed = UUID.fromString(existing);
                    return parsed.toString();
                } catch (IllegalArgumentException badShape) {
                    // fall through to regeneration
                }
            }

            String fresh = UUID.randomUUID().toString();
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, fresh, StandardCharsets.UTF_8);
            } catch (IOException writeFailed) {
                // Non-fatal: we'll just regenerate next launch. The
                // player still appears in the count for the duration
                // of this session.
                LOG.warn("could not persist client id: {}", writeFailed.toString());
            }
            return fresh;
        } catch (Throwable t) {
            // Last-ditch fallback so the rest of the service can still
            // function. A volatile in-memory id means this user counts
            // as a fresh client every restart, but rules still resolve.
            LOG.warn("client id init failed, using ephemeral id: {}", t.toString());
            return UUID.randomUUID().toString();
        }
    }

    /**
     * Idempotent. Safe to call from the mod initializer; subsequent
     * calls are no-ops.
     */
    /** Final client shutdown only; the service is not restarted after this boundary. */
    public void stop() {
        scheduler.shutdownNow();
    }

    public void start() {
        if (!enabled) {
            return;
        }
        if (!started.compareAndSet(false, true)) {
            return;
        }
        // Immediate first fetch (initialDelay=0) so the very first
        // ruleset is applied the moment the mod finishes initialising
        // - the player should not see a 10-minute window where the
        // server-disable list is empty. Subsequent runs fire on the
        // 10-minute heartbeat. Server-change responsiveness is added
        // on top by ClientPlayerEntityMixin via requestRefresh().
        scheduler.scheduleWithFixedDelay(
                this::heartbeat,
                /* initialDelay */ 0L,
                /* period       */ HEARTBEAT_SECONDS,
                TimeUnit.SECONDS
        );

        // The event stream carries rule changes in seconds and kicks
        // immediately; the heartbeat above stays as the fallback for
        // when the stream is down and as the presence ping.
        PhazeEventService.getInstance().start();
    }

    /**
     * Hot-path probe used by {@link vorga.phazeclient.api.feature.module.Module#isServerLocked()}.
     * Returns true iff the API has told us this module id is blocked
     * on the player's current server. Falls back to {@code false}
     * (i.e. don't block) on any error or empty cache.
     */
    public boolean isModuleBlocked(String moduleId) {
        if (moduleId == null || moduleId.isEmpty()) {
            return false;
        }
        if (shouldUseOfflineModuleFallback()) {
            String normalized = moduleId.toLowerCase();
            if (ServerUtil.hasMirroredModuleRule(normalized)) {
                return !ServerUtil.isModuleAllowedByMirroredRules(normalized);
            }
            return OFFLINE_FALLBACK_HIDDEN_MODULES.contains(normalized);
        }
        if (!enabled) {
            return false;
        }
        return blocked.contains(moduleId.toLowerCase());
    }

    /**
     * True when the rules backend is effectively unavailable for the
     * current session and we should fall back to the local hide-list
     * instead of the live remote blocklist. Singleplayer is exempt so
     * the user always keeps the full module list in their own world.
     */
    public boolean shouldUseOfflineModuleFallback() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.isLocalServer()) {
            return false;
        }
        return isRulesApiUnavailableNow();
    }

    /**
     * GUI-facing probe: when the rules backend is down we still want a
     * sane menu instead of hiding every server-controlled module. The
     * caller can use this to hide only the small curated fallback set.
     */
    public boolean shouldHideModuleWhenOffline(String moduleId) {
        if (moduleId == null || moduleId.isEmpty()) {
            return false;
        }
        if (!shouldUseOfflineModuleFallback()) {
            return false;
        }
        String normalized = moduleId.toLowerCase();
        if (ServerUtil.hasMirroredModuleRule(normalized)) {
            return false;
        }
        return OFFLINE_FALLBACK_HIDDEN_MODULES.contains(normalized);
    }

    private boolean isStrictLockdownNow() {
        String host = ServerUtil.getCurrentServerHost();
        if (host == null || host.isEmpty()) return false;

        return isRulesApiUnavailableNow();
    }

    private boolean isRulesApiUnavailableNow() {
        if (!enabled) {
            return true;
        }
        long now = System.currentTimeMillis();
        if (now - serviceStartMs < STARTUP_GRACE_MS) return false;
        if (lastSuccessfulFetchMs <= 0L) return true;
        return (now - lastSuccessfulFetchMs) > LOCKDOWN_AFTER_MS;
    }

    /**
     * Snapshot of the currently blocked module ids. Returned set is
     * unmodifiable and safe to iterate without locking.
     */
    public Set<String> getBlockedModuleIds() {
        return blocked;
    }

    /**
     * Force an immediate refresh from the background thread. Useful
     * after explicit "I just connected to a new server" signals; the
     * heartbeat would notice the host change anyway, but this skips
     * the up-to-{@value #HEARTBEAT_SECONDS}-second wait.
     */
    public void requestRefresh() {
        if (!enabled || !started.get()) {
            return;
        }
        scheduler.execute(this::heartbeat);
    }

    /** Reads a string array from the payload into a lower-cased set. */
    private static Set<String> readModuleIds(JsonObject obj, String field) {
        Set<String> out = new HashSet<>();
        if (obj.has(field) && obj.get(field).isJsonArray()) {
            JsonArray arr = obj.getAsJsonArray(field);
            for (JsonElement el : arr) {
                if (el.isJsonPrimitive()) {
                    out.add(el.getAsString().toLowerCase());
                }
            }
        }
        return out;
    }

    private void heartbeat() {
        try {
            String host = ServerUtil.getCurrentServerHost();
            // Defensive: ServerUtil contracts a non-null result.
            if (host == null) host = "";

            boolean hostChanged = !host.equals(lastHost);
            long now = System.currentTimeMillis();
            boolean stale = (now - lastRefreshMs) >= REFRESH_INTERVAL_SECONDS * 1000L;

            if (hostChanged) {
                // Keep the previous snapshot until we get a fresh one
                // for the new host. Clearing instantly makes outages
                // an easy bypass vector for remote blocks.
                lastHost = host;
                // Always fetch on host change, including when the host
                // is empty (singleplayer / main menu). An empty-host
                // poll still serves two purposes in one request: it
                // refreshes the global online counter via the clientId
                // heartbeat, and it confirms the empty ruleset for the
                // current (non-)server. That's the "single request on
                // game launch covers both rules and online users"
                // behaviour the UI relies on - previously we'd skip
                // the call on an empty host and the title-screen
                // counter stayed stuck on "connecting..." forever.
                fetchAsync(host, true);
            } else if (stale) {
                // Same reasoning as above: keep refreshing the online
                // count even when the host is empty, so the counter
                // stays alive while the player sits on the menu.
                fetchAsync(host, false);
            }
        } catch (Throwable t) {
            LOG.warn("heartbeat failed", t);
            // Swallow — heartbeat must never throw out of the scheduler
            // or it stops repeating.
        }
    }

    private void fetchAsync(String host, boolean bypassCache) {
        if (!refreshInFlight.compareAndSet(false, true)) {
            return; // Another fetch is in flight; the heartbeat will try again later.
        }
        scheduler.execute(() -> {
            try {
                fetch(host, bypassCache);
            } catch (Throwable t) {
                LOG.warn("rules fetch from {} failed (minecraft server='{}'): {}", apiBase, host, t.toString());
                lastRefreshMs = 0L;
                scheduleRetry();
            } finally {
                refreshInFlight.set(false);
            }
        });
    }

    private void scheduleRetry() {
        if (!retryScheduled.compareAndSet(false, true)) {
            return;
        }
        long delay = retryDelayMs;
        retryDelayMs = Math.min(RETRY_MAX_MS, delay * 2L);
        try {
            scheduler.schedule(() -> {
                retryScheduled.set(false);
                heartbeat();
            }, delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException shutDown) {
            retryScheduled.set(false);
        }
    }

    static JsonObject requestRules(String apiBase, String clientId, String username, String host,
                                   boolean bypassCache) throws IOException, InterruptedException {
        String encodedHost = URLEncoder.encode(host == null ? "" : host, StandardCharsets.UTF_8);
        String encodedClient = URLEncoder.encode(clientId, StandardCharsets.UTF_8);
        String encodedUsername = URLEncoder.encode(username == null ? "" : username, StandardCharsets.UTF_8);
        String encodedFresh = bypassCache ? "&fresh=1" : "";
        URI uri = URI.create(
                apiBase
                        + "/api/module-rules?host="
                        + encodedHost
                        + "&clientId="
                        + encodedClient
                        + "&username="
                        + encodedUsername
                        + encodedFresh);
        var request = PhazeHttpTransport.request(uri, "GET", null, READ_TIMEOUT_MS)
                .setHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                        + "AppleWebKit/537.36 (KHTML, like Gecko) "
                        + "Chrome/126.0.0.0 Safari/537.36");
        if (bypassCache) {
            request.header("Cache-Control", "no-cache, no-store, max-age=0")
                    .header("Pragma", "no-cache");
        }
        HttpResponse<byte[]> response = PhazeHttpTransport.sendRetrying(request.build());
        int status = response.statusCode();
        if (status != 200) throw new IOException("HTTP " + status);
        String body = PhazeHttpTransport.body(response);
        JsonElement parsed = JsonParser.parseString(body);
        if (!parsed.isJsonObject()) throw new IOException("Invalid rules response");
        return parsed.getAsJsonObject();
    }

    private void fetch(String host, boolean bypassCache) throws IOException, InterruptedException {
        JsonObject obj = requestRules(apiBase, clientId, getCurrentUsername(), host, bypassCache);
        retryDelayMs = RETRY_MIN_MS;

        Set<String> next = readModuleIds(obj, "blocked");
        Set<String> nextAllowed = readModuleIds(obj, "allowed");

        if (obj.has("online") && obj.get("online").isJsonPrimitive()) {
            try {
                onlineCount = obj.get("online").getAsInt();
            } catch (Exception ignored) {
                // Keep the previous value if the payload is malformed.
            }
        }

        // Announcements ride the rules response as well as the event
        // stream, so a client that launched after one was created
        // still sees it. Duplicates are filtered by id.
        PhazeAnnouncements.acceptAll(obj.get("announcements"));

        PhazePlayerPresence.getInstance().refreshFromRulesPayload(
                obj,
                apiBase,
                CONNECT_TIMEOUT_MS,
                READ_TIMEOUT_MS
        );

        // This request doubles as the heartbeat, so the online count
        // tracks real client activity rather than a shared snapshot.

        // Only apply if the host hasn't changed under us mid-request -
        // otherwise we'd briefly stamp an old server's ruleset onto a
        // new server. heartbeat() will pick up the new host on its next
        // tick and re-fetch.
        if (host == null ? lastHost == null : host.equals(lastHost)) {
            blocked = Collections.unmodifiableSet(next);
            allowed = Collections.unmodifiableSet(nextAllowed);
            lastRefreshMs = System.currentTimeMillis();
            lastSuccessfulFetchMs = lastRefreshMs;
        }

        uploadManifestIfDue();
    }

    private void uploadManifestIfDue() {
        if (System.currentTimeMillis() < manifestRetryAtMs || !manifestUploaded.compareAndSet(false, true)) return;
        try {
            pushManifest();
            manifestRetryAtMs = 0L;
            manifestRetryDelayMs = MANIFEST_RETRY_MIN_MS;
        } catch (ManifestRejectedException rejected) {
            // A stable 4xx (for example, a bad signature) cannot be fixed by
            // retrying. Keep it marked as handled for this client session.
            LOG.warn("manifest upload rejected: {}", rejected.getMessage());
        } catch (Throwable failure) {
            manifestUploaded.set(false);
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            LOG.warn("manifest upload failed: {}", failure.toString());
            scheduleManifestRetry();
        }
    }

    private void scheduleManifestRetry() {
        long delay = manifestRetryDelayMs;
        manifestRetryDelayMs = Math.min(MANIFEST_RETRY_MAX_MS, delay * 2L);
        manifestRetryAtMs = System.currentTimeMillis() + delay;
        if (!manifestRetryScheduled.compareAndSet(false, true)) return;
        try {
            scheduler.schedule(() -> {
                manifestRetryScheduled.set(false);
                if (!started.get() || scheduler.isShutdown()) return;
                uploadManifestIfDue();
            }, delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException stopped) {
            manifestRetryScheduled.set(false);
        }
    }

    /**
     * Uploads the build-time Ed25519-signed catalog bundled in the JAR.
     * The private key never ships with the client. A modified client can
     * replay this exact catalog, but it cannot add invented module ids.
     */
    private void pushManifest() throws IOException, InterruptedException {
        byte[] manifestBytes;
        String signature;
        try (InputStream manifest = RemoteRulesService.class.getResourceAsStream(
                "/phaze/module-manifest.json");
             InputStream signatureStream = RemoteRulesService.class.getResourceAsStream(
                     "/phaze/module-manifest.sig")) {
            if (manifest == null || signatureStream == null) {
                throw new IOException("signed module manifest is missing from JAR");
            }
            manifestBytes = manifest.readAllBytes();
            signature = new String(signatureStream.readAllBytes(), StandardCharsets.US_ASCII).trim();
        }
        uploadManifest(apiBase, clientId, manifestBytes, signature);
    }

    static void uploadManifest(String apiBase, String clientId, byte[] manifestBytes, String signature)
            throws IOException, InterruptedException {
        if (manifestBytes.length == 0 || signature.isEmpty()) {
            throw new IOException("signed module manifest is empty");
        }
        JsonObject body = new JsonObject();
        body.addProperty("clientId", clientId);
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write(manifestBytes);
        }
        body.addProperty("payload", Base64.getEncoder().encodeToString(compressed.toByteArray()));
        body.addProperty("payloadEncoding", "gzip");
        body.addProperty("signature", signature);
        int status = sendManifest(apiBase, body);
        if (status == 400 || status == 415 || status == 403) {
            // Older servers ignore payloadEncoding and try to verify the gzip
            // bytes as the signed JSON. Retry once with their original format.
            body.remove("payloadEncoding");
            body.addProperty("payload", Base64.getEncoder().encodeToString(manifestBytes));
            status = sendManifest(apiBase, body);
        }
        if (status >= 400 && status < 500 && status != 408 && status != 429) {
            throw new ManifestRejectedException("manifest POST returned " + status);
        }
        if (status != 204 && status != 200) {
            throw new IOException("manifest POST returned " + status);
        }
    }

    private static int sendManifest(String apiBase, JsonObject body) throws IOException, InterruptedException {
        URI uri = URI.create(apiBase + "/api/manifest");
        var request = PhazeHttpTransport.request(uri, "POST", body.toString(), READ_TIMEOUT_MS)
                .setHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                        + "AppleWebKit/537.36 (KHTML, like Gecko) "
                        + "Chrome/126.0.0.0 Safari/537.36")
                .build();
        HttpResponse<byte[]> response = PhazeHttpTransport.sendRetrying(request);
        return response.statusCode();
    }
    private static final class ManifestRejectedException extends IOException {
        ManifestRejectedException(String message) {
            super(message);
        }
    }
}
