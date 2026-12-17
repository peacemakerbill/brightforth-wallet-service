package com.brightforth.wallet;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the integration tests share: a throwaway signing key, tokens signed with it, a stand-in for the auth service, and a
 * small HTTP client. Nothing here touches the real services.
 */
final class TestSupport {
    static final String INTERNAL_KEY = "integration-test-internal-api-key-for-brightforth";

    record Reply(int status, String body) {}

    private final PrivateKey privateKey;
    private final HttpServer auth;
    private final Map<String, String> users = new ConcurrentHashMap<>();
    final String publicKey;

    TestSupport() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair pair = g.generateKeyPair();
            privateKey = pair.getPrivate();
            publicKey = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
            auth = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        auth.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String type = "application/json";
            String body = "{}";
            if (path.equals("/internal/revocations")) {
                type = "text/plain";
                body = "";
            } else if (path.matches("/internal/users/[^/]+/contact")) {
                String id = path.split("/")[3];
                body = "{\"id\":\"" + id + "\",\"email\":\"" + id + "@example.invalid\",\"status\":\"ACTIVE\"}";
            } else if (path.matches("/internal/users/[^/]+")) {
                body = users.getOrDefault(path.substring("/internal/users/".length()), "{}");
            }
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", type);
            exchange.sendResponseHeaders(200, out.length == 0 ? -1 : out.length);
            if (out.length > 0) {
                try (OutputStream o = exchange.getResponseBody()) {
                    o.write(out);
                }
            }
            exchange.close();
        });
        auth.start();
    }

    String authUrl() {
        return "http://127.0.0.1:" + auth.getAddress().getPort();
    }

    /** What the auth service will say about this person when asked. */
    void user(String id, String role, String kycStatus, String sponsorStatus) {
        users.put(id, "{\"id\":\"" + id + "\",\"name\":\"Test " + id + "\",\"role\":\"" + role + "\",\"kycStatus\":\""
                + kycStatus + "\",\"sponsorStatus\":\"" + sponsorStatus + "\"}");
    }

    String token(String subject, String role) {
        return token(subject, role, "");
    }

    /** A token the way the auth service signs them. {@code more} is extra claims, for example {@code ,"unactivated":true}. */
    String token(String subject, String role, String more) {
        try {
            Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
            String head = b64.encodeToString("{\"alg\":\"RS256\"}".getBytes(StandardCharsets.UTF_8));
            String claims = "{\"sub\":\"" + subject + "\",\"role\":\"" + role + "\",\"sid\":\"sid-" + subject + "\",\"exp\":"
                    + (System.currentTimeMillis() / 1000 + 900) + more + "}";
            String signed = head + "." + b64.encodeToString(claims.getBytes(StandardCharsets.UTF_8));
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initSign(privateKey);
            s.update(signed.getBytes(StandardCharsets.UTF_8));
            return signed + "." + b64.encodeToString(s.sign());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The same database server as the other tests, under a name of its own. */
    static String databaseUri(String suffix) {
        String uri = System.getenv("BRIGHTFORTH_TEST_MONGODB_URI");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(mongodb(?:\\+srv)?://[^/]+)(?:/([^?]*))?(\\?.*)?$").matcher(uri);
        if (!m.matches()) throw new IllegalStateException("BRIGHTFORTH_TEST_MONGODB_URI is not a MongoDB address");
        String name = m.group(2) == null || m.group(2).isBlank() ? "brightforth_test" : m.group(2);
        return m.group(1) + "/" + name + suffix + (m.group(3) == null ? "" : m.group(3));
    }

    Reply call(int port, String method, String path, String token, String body, String... headers) throws IOException, InterruptedException {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) b.header("Authorization", "Bearer " + token);
        for (int i = 0; i + 1 < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        HttpResponse<String> r = HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Reply(r.statusCode(), r.body());
    }
}
