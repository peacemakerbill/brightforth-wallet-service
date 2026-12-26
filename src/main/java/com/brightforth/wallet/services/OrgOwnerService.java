package com.brightforth.wallet.services;

import com.brightforth.wallet.config.MpesaConfig;
import com.brightforth.wallet.models.dto.OrgOwnerResponse;
import com.brightforth.wallet.models.dto.QueryOrgInfoRequest;
import com.brightforth.wallet.models.dto.QueryOrgInfoResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * B2B Hakikisha for people: shows the business name M-Pesa has for a till or paybill number before the number is saved or
 * money is sent to it.
 *
 * It is limited the same way the phone name check is: a person may check a limited number of numbers an hour, every check
 * counts, and a found name is kept for a few minutes so a repeat does not ask Safaricom again. Nothing is kept when no name
 * was found, so a typo is never remembered.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrgOwnerService {

    private static final Duration WINDOW = Duration.ofHours(1);
    private static final int KEEP_LIMIT = 5_000;

    private record Kept(OrgOwnerResponse answer, Instant until) {
    }

    private final MpesaService mpesaService;
    private final MpesaConfig config;
    private final NameCheckStore nameChecks;
    private final Map<String, Deque<Instant>> recent = new ConcurrentHashMap<>();
    private final Map<String, Kept> kept = new ConcurrentHashMap<>();

    /** TILL or PAYBILL, whatever the case it was typed in. */
    public static String normalizeKind(String kind) {
        String k = kind == null ? "" : kind.trim().toUpperCase(Locale.ROOT);
        if (!k.equals("TILL") && !k.equals("PAYBILL")) {
            throw new IllegalArgumentException("Choose TILL or PAYBILL.");
        }
        return k;
    }

    /** The number without spaces, which must be 5 to 7 digits. */
    public static String cleanNumber(String number) {
        String n = number == null ? "" : number.replaceAll("\\s+", "");
        if (!n.matches("\\d{5,7}")) {
            throw new IllegalArgumentException("A till or paybill number has 5 to 7 digits.");
        }
        return n;
    }

    /** Safaricom's identifier type: 2 for a till, 4 for a paybill. */
    public static String identifierType(String kind) {
        return "TILL".equals(kind) ? "2" : "4";
    }

    public OrgOwnerResponse check(String userId, String kindText, String numberText) {
        String kind = normalizeKind(kindText);
        String number = cleanNumber(numberText);
        takeTurn(userId);

        String key = kind + ":" + number;
        Kept stored = kept.get(key);
        if (stored != null && stored.until().isAfter(Instant.now())) {
            log.info("B2B Hakikisha check by user={} found=true fromStore=true", userId);
            return stored.answer();
        }

        OrgOwnerResponse saved = nameChecks.fresh(kind, number, config.getB2cHakikisha().getKeepMinutes())
                .map(c -> new OrgOwnerResponse(true, kind, number, c.getDisplayName(), "Registered to " + c.getDisplayName()))
                .orElse(null);
        if (saved != null) {
            log.info("B2B Hakikisha check by user={} found=true fromStore=true", userId);
            return saved;
        }
        QueryOrgInfoRequest ask = new QueryOrgInfoRequest();
        ask.setIdentifierType(identifierType(kind));
        ask.setIdentifier(number);
        QueryOrgInfoResponse r = mpesaService.queryOrgInfo(ask);

        OrgOwnerResponse answer;
        if (r.isSuccess()) {
            answer = new OrgOwnerResponse(true, kind, number, r.getOrganizationName(),
                    "Registered to " + r.getOrganizationName());
            remember(key, answer);
            nameChecks.record(kind, number, r.getOrganizationName(), null, null, null, answer.getMessage(), userId);
        } else {
            String said = r.getResponseMessage() == null ? "" : r.getResponseMessage();
            boolean down = said.startsWith("Query Org Info failed");
            answer = new OrgOwnerResponse(false, kind, number, null, down
                    ? "The check could not be done right now. Try again in a moment."
                    : "No business is registered under this " + (kind.equals("TILL") ? "till" : "paybill")
                            + " number. Check it and try again.");
        }
        log.info("B2B Hakikisha check by user={} found={} fromStore=false", userId, answer.isFound());
        return answer;
    }

    /** Saves a business name a payment has just confirmed with M-Pesa, so staff can see it and it is not asked for again soon. */
    public void recordVerified(String kind, String number, String name, String checkedBy) {
        nameChecks.record(kind, number, name, null, null, null, "Registered to " + name, checkedBy);
    }

    private void remember(String key, OrgOwnerResponse answer) {
        int minutes = config.getB2cHakikisha().getKeepMinutes();
        if (minutes <= 0) {
            return;
        }
        if (kept.size() > KEEP_LIMIT) {
            Instant now = Instant.now();
            kept.values().removeIf(k -> !k.until().isAfter(now));
        }
        kept.put(key, new Kept(answer, Instant.now().plus(Duration.ofMinutes(minutes))));
    }

    private void takeTurn(String userId) {
        int limit = Math.max(1, config.getB2cHakikisha().getMaxChecksPerHour());
        Deque<Instant> mine = recent.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (mine) {
            Instant now = Instant.now();
            while (!mine.isEmpty() && mine.peekFirst().isBefore(now.minus(WINDOW))) {
                mine.pollFirst();
            }
            if (mine.size() >= limit) {
                long minutes = Math.max(1, Duration.between(now, mine.peekFirst().plus(WINDOW)).toMinutes());
                throw new PhoneOwnerService.TooManyChecksException("You have checked " + limit
                        + " numbers in the last hour. Try again in about " + minutes + (minutes == 1 ? " minute." : " minutes."));
            }
            mine.addLast(now);
        }
    }
}
