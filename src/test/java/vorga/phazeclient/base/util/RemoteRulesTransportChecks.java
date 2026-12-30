package vorga.phazeclient.base.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class RemoteRulesTransportChecks {
    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        AtomicInteger polls = new AtomicInteger();
        var replies = new ConcurrentLinkedQueue<Integer>();
        var uploads = new ConcurrentLinkedQueue<JsonObject>();
        server.createContext("/api/module-rules", exchange -> {
            try (exchange) {
                var headers = exchange.getRequestHeaders();
                if (!"GET".equals(exchange.getRequestMethod())
                        || !"host=test%3A42&clientId=id&username=A%2BB&fresh=1".equals(exchange.getRequestURI().getRawQuery())
                        || !"gzip".equals(headers.getFirst("Accept-Encoding"))
                        || !"no-cache".equals(headers.getFirst("Pragma"))) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                if (polls.incrementAndGet() == 1) {
                    exchange.sendResponseHeaders(503, -1);
                    return;
                }
                var bytes = new ByteArrayOutputStream();
                try (var gzip = new GZIPOutputStream(bytes)) {
                    gzip.write("{\"online\":7,\"allowed\":[\"demo\"]}".getBytes(StandardCharsets.UTF_8));
                }
                exchange.getResponseHeaders().set("Content-Encoding", "gzip");
                exchange.sendResponseHeaders(200, bytes.size());
                bytes.writeTo(exchange.getResponseBody());
            }
        });
        server.createContext("/api/manifest", exchange -> {
            try (exchange) {
                if (!"POST".equals(exchange.getRequestMethod())) {
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }
                String json = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                uploads.add(JsonParser.parseString(json).getAsJsonObject());
                Integer status = replies.poll();
                exchange.sendResponseHeaders(status == null ? 409 : status, -1);
            }
        });
        server.start();
        try {
            var rules = RemoteRulesHttp.fetch(base, "id", "A+B", "test:42", true);
            check(polls.get() == 2 && rules.get("online").getAsInt() == 7
                    && rules.getAsJsonArray("allowed").size() == 1, "rules retry and gzip");
            byte[] manifest = "{ \"modules\": [] }\n".getBytes(StandardCharsets.UTF_8);
            replies.add(503);
            replies.add(204);
            RemoteRulesHttp.uploadManifest(base, "id", manifest, "signature");
            verify(uploads.remove(), manifest, true);
            verify(uploads.remove(), manifest, true);
            for (int status : new int[]{400, 403, 415}) {
                replies.add(status);
                replies.add(200);
                RemoteRulesHttp.uploadManifest(base, "id", manifest, "signature");
                verify(uploads.remove(), manifest, true);
                verify(uploads.remove(), manifest, false);
            }
            replies.add(403);
            replies.add(403);
            try {
                RemoteRulesHttp.uploadManifest(base, "id", manifest, "signature");
                throw new AssertionError("rejected signature accepted");
            } catch (IOException expected) {
                check(expected.getMessage().contains("403"), "signature rejection");
            }
            check(uploads.size() == 2 && replies.isEmpty(), "legacy retry limit");
            System.out.println("Remote rules transport checks passed: retry, gzip, signed payload, legacy fallback and rejection");
        } finally {
            server.stop(0);
            PhazeHttpTransport.shutdown();
        }
    }

    private static void verify(JsonObject body, byte[] manifest, boolean compressed) throws IOException {
        check("id".equals(body.get("clientId").getAsString()), "client identity");
        check("signature".equals(body.get("signature").getAsString()), "original signature");
        byte[] bytes = Base64.getDecoder().decode(body.get("payload").getAsString());
        if (compressed) {
            check("gzip".equals(body.get("payloadEncoding").getAsString()), "gzip marker");
            try (var gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                bytes = gzip.readAllBytes();
            }
        } else {
            check(!body.has("payloadEncoding"), "legacy format");
        }
        check(Arrays.equals(manifest, bytes), "original signed bytes");
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
