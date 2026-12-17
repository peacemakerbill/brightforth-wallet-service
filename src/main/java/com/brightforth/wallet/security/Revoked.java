package com.brightforth.wallet.security;

import com.brightforth.wallet.clients.HttpClients;
import com.brightforth.wallet.clients.RevocationClient;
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

    public static synchronized void start(String authUrl, String internalKey) {
        if (started) return;
        started = true;
        RevocationClient auth = HttpClients.internal(RevocationClient.class, authUrl, internalKey, Duration.ofSeconds(5));
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "revoked-sessions");
            t.setDaemon(true);
            return t;
        }).scheduleWithFixedDelay(() -> {
            try {
                String body = auth.revocations();
                ids = body == null ? Set.of() : Set.copyOf(body.lines().filter(l -> !l.isBlank()).toList());
            } catch (RuntimeException e) {
                // Auth is restarting or unreachable. Try again on the next run.
            }
        }, 2, 5, TimeUnit.SECONDS);
    }
}
