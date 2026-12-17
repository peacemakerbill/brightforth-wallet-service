package com.brightforth.wallet.security;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Ended sessions, fetched from the auth service every few seconds. If auth cannot be reached, the last list is kept. */
public final class Revoked {
    private static volatile Set<String> ids = Set.of();
    private static boolean started;

    private Revoked() {}

    public static boolean is(String sessionId) {
        return sessionId != null && ids.contains(sessionId);
    }

    public static synchronized void start(String internalKey) {
        if (started) return;
        started = true;
        String base = System.getenv().getOrDefault("AUTH_SERVICE_URL", "http://localhost:9101").replaceAll("/+$", "");
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/internal/revocations"))
                .timeout(Duration.ofSeconds(5)).header("X-Internal-Api-Key", internalKey).GET().build();
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "revoked-sessions");
            t.setDaemon(true);
            return t;
        }).scheduleWithFixedDelay(() -> {
            try {
                HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() == 200) ids = Set.copyOf(res.body().lines().filter(l -> !l.isBlank()).toList());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                // Auth is restarting or unreachable. Try again on the next run.
            }
        }, 2, 5, TimeUnit.SECONDS);
    }
}
