package vorga.phazeclient.base.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.GZIPOutputStream;

/** Wire operations shared by rules polling and signed-manifest publication. */
final class RemoteRulesHttp {
    private static final int READ_TIMEOUT_MS = 30_000;
    private RemoteRulesHttp() { }

    static JsonObject fetch(String apiBase, String clientId, String username, String host, boolean bypassCache) throws IOException, InterruptedException {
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
        JsonElement parsed = JsonParser.parseString(PhazeHttpTransport.body(response));
        if (!parsed.isJsonObject()) throw new IOException("Invalid rules response");
        return parsed.getAsJsonObject();
    }

    static void uploadManifest(String apiBase, String clientId, byte[] manifestBytes, String signature)
            throws IOException, InterruptedException {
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
    static final class ManifestRejectedException extends IOException {
        ManifestRejectedException(String message) { super(message); }
    }
}
