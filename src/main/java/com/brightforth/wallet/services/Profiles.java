package com.brightforth.wallet.services;

import com.brightforth.wallet.clients.AuthClient;
import com.brightforth.wallet.clients.HttpClients;
import com.brightforth.wallet.models.WalletProfile;
import com.brightforth.wallet.utils.PhoneNumbers;
import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/**
 * Wallet owners. A profile is created the first time someone opens their wallet, from the auth service, and refreshed now and
 * then. Paybill payments are matched against these copies, so a payment never waits on another service.
 */
@Service
public class Profiles {
    private static final Logger log = LoggerFactory.getLogger(Profiles.class);
    private static final long FRESH_MILLIS = Duration.ofMinutes(10).toMillis();

    private final MongoTemplate mongo;
    private final AuthClient auth;

    public Profiles(MongoTemplate mongo,
                    @Value("${AUTH_SERVICE_URL:http://localhost:9101}") String authUrl,
                    @Value("${internal.api-key}") String internalKey) {
        this.mongo = mongo;
        this.auth = HttpClients.internal(AuthClient.class, authUrl, internalKey, Duration.ofSeconds(5));
    }

    /** The profile for a user, created or refreshed from the auth service when it is missing or old. Null when nothing is known. */
    public WalletProfile ensure(String userId) {
        WalletProfile p = mongo.findById(userId, WalletProfile.class);
        if (p != null && p.checkedAt != null && System.currentTimeMillis() - p.checkedAt.getTime() < FRESH_MILLIS) return p;
        try {
            Map<String, Object> c = auth.contact(userId);
            if (c == null) return p;
            Date now = new Date();
            WalletProfile fresh = p != null ? p : new WalletProfile();
            if (p == null) {
                fresh.userId = userId;
                fresh.createdAt = now;
            }
            Object name = c.get("name");
            fresh.name = name == null ? null : name.toString().trim();
            fresh.phone = PhoneNumbers.normalize(c.get("phone") == null ? null : c.get("phone").toString());
            String status = c.get("status") == null ? "" : c.get("status").toString();
            fresh.blocked = status.equals("SUSPENDED") || status.equals("BANNED");
            fresh.updatedAt = now;
            fresh.checkedAt = now;
            return mongo.save(fresh);
        } catch (RuntimeException e) {
            log.warn("Could not refresh the profile of a wallet owner: {}", e.getClass().getSimpleName());
            return p;
        }
    }

    public WalletProfile find(String userId) {
        return mongo.findById(userId, WalletProfile.class);
    }

    /** The one wallet with this account number. Null when none matches, or when more than one does. */
    public WalletProfile byPhone(String msisdn) {
        if (msisdn == null) return null;
        List<WalletProfile> found = mongo.find(Query.query(Criteria.where("phone").is(msisdn)).limit(2), WalletProfile.class);
        return found.size() == 1 ? found.get(0) : null;
    }

    public boolean frozen(String userId) {
        WalletProfile p = find(userId);
        return p != null && (p.frozen || p.blocked);
    }

    public void freeze(String userId, boolean frozen, String reason, String by) {
        WalletProfile p = mongo.findById(userId, WalletProfile.class);
        if (p == null) p = ensure(userId);
        if (p == null) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "No wallet for this user");
        p.frozen = frozen;
        p.frozenReason = frozen ? reason : null;
        p.frozenBy = frozen ? by : null;
        p.updatedAt = new Date();
        mongo.save(p);
    }
}
