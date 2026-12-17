package com.brightforth.wallet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.brightforth.wallet.TestSupport.Reply;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.enums.Currency;
import com.brightforth.wallet.repositories.WalletRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Starts the whole wallet service against a real MongoDB, with a stand-in for the auth service. The database must be a
 * replica set, because the ledger writes in transactions. Skipped unless BRIGHTFORTH_TEST_MONGODB_URI is set, for example:
 * BRIGHTFORTH_TEST_MONGODB_URI="mongodb://localhost:27017/brightforth_test?replicaSet=rs0&directConnection=true" sh mvnw test -DskipTests=false
 */
@EnabledIfEnvironmentVariable(named = "BRIGHTFORTH_TEST_MONGODB_URI", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WalletIntegrationTest {
    private static final TestSupport S = new TestSupport();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.mongodb.uri", () -> TestSupport.databaseUri("_wallet"));
        r.add("jwt.public-key", () -> S.publicKey);
        r.add("internal.api-key", () -> TestSupport.INTERNAL_KEY);
        r.add("auth.service.url", S::authUrl);
        r.add("exchange-rate.base-url", S::authUrl);
        r.add("wallet.staff-cleanup.initial-delay-ms", () -> "3600000");
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    WalletRepository wallets;

    private Reply internal(String path, String body) throws Exception {
        return S.call(port, "POST", path, null, body, "X-Internal-Api-Key", TestSupport.INTERNAL_KEY);
    }

    private static String transfer(String key, String campaign, String user, long cents, String destination) {
        return "{\"key\":\"" + key + "\",\"campaignId\":\"" + campaign + "\""
                + (user == null ? "" : ",\"userId\":\"" + user + "\"") + ",\"amount\":" + cents
                + (destination == null ? "" : ",\"destination\":\"" + destination + "\"") + "}";
    }

    private void assertBalance(String user, String expected) {
        BigDecimal now = wallets.findByUserId(user).orElseThrow().getBalance();
        assertEquals(0, new BigDecimal(expected).compareTo(now), "balance is " + now);
    }

    @Test
    void healthIsPublic() throws Exception {
        assertEquals(200, S.call(port, "GET", "/health", null, null).status());
    }

    @Test
    void walletRoutesNeedAToken() throws Exception {
        assertEquals(401, S.call(port, "GET", "/api/v1/privacy/export", null, null).status());
        assertEquals(401, S.call(port, "GET", "/api/v1/admin/finance/reports/summary", null, null).status());
    }

    @Test
    void ordinaryUsersCannotUseStaffRoutes() throws Exception {
        String id = "user-" + UUID.randomUUID();
        assertEquals(403, S.call(port, "GET", "/api/v1/admin/finance/reports/summary", S.token(id, "USER"), null).status());
    }

    @Test
    void theLedgerRoutesNeedTheServiceKey() throws Exception {
        String body = transfer("contribution:" + UUID.randomUUID(), "c", "u", 100, null);
        int none = S.call(port, "POST", "/internal/ledger/contribute", null, body).status();
        assertTrue(none == 401 || none == 403, "got " + none);
        int wrong = S.call(port, "POST", "/internal/ledger/contribute", null, body, "X-Internal-Api-Key", "not-the-key").status();
        assertTrue(wrong == 401 || wrong == 403, "got " + wrong);
    }

    @Test
    void moneyMovesOnceThroughEscrowToTheCreditor() throws Exception {
        String run = UUID.randomUUID().toString();
        String user = "sponsor-" + run;
        String campaign = "campaign-" + run;
        String contribution = "contribution:" + run;

        Wallet w = new Wallet();
        w.setUserId(user);
        w.setAccountNumber(user + "@example.invalid");
        w.setBalance(new BigDecimal("10.00"));
        w.setCurrency(Currency.USD);
        wallets.save(w);

        assertEquals(200, internal("/internal/ledger/contribute", transfer(contribution, campaign, user, 400, null)).status());
        assertBalance(user, "6.00");

        assertEquals(200, internal("/internal/ledger/contribute", transfer(contribution, campaign, user, 400, null)).status(),
                "asking twice is fine");
        assertBalance(user, "6.00");
        assertEquals(409, internal("/internal/ledger/contribute", transfer(contribution, campaign, user, 500, null)).status(),
                "the same key cannot mean a different amount");

        Reply settled = internal("/internal/ledger/settle", "{\"key\":\"" + contribution + "\"}");
        assertEquals(200, settled.status());
        assertTrue(settled.body().contains("\"applied\":true"), settled.body());

        String never = "contribution:never-" + run;
        Reply cancelled = internal("/internal/ledger/settle", "{\"key\":\"" + never + "\"}");
        assertTrue(cancelled.body().contains("\"applied\":false"), cancelled.body());
        assertEquals(410, internal("/internal/ledger/contribute", transfer(never, campaign, user, 100, null)).status(),
                "a cancelled key can never be used");
        assertBalance(user, "6.00");

        assertEquals(422, internal("/internal/ledger/contribute",
                transfer("contribution:big-" + run, campaign, user, 1_000_000, null)).status(), "more than the wallet holds");

        assertEquals(200, internal("/internal/ledger/release",
                transfer("release:one-" + run, campaign, null, 300, "creditor:" + campaign)).status());
        assertEquals(422, internal("/internal/ledger/release",
                transfer("release:two-" + run, campaign, null, 200, "creditor:" + campaign)).status(), "escrow only holds 1.00 now");

        assertEquals(200, internal("/internal/ledger/refund", transfer("refund:one-" + run, campaign, user, 100, null)).status());
        assertBalance(user, "7.00");

        String finance = S.token("finance-" + run, "FINANCE");
        Reply paid = S.call(port, "POST", "/api/v1/admin/creditor-payouts/" + campaign, finance,
                "{\"reference\":\"first\",\"amount\":100}");
        assertEquals(200, paid.status(), paid.body());
        assertTrue(paid.body().contains("\"remaining\":200"), paid.body());
        assertEquals(422, S.call(port, "POST", "/api/v1/admin/creditor-payouts/" + campaign, finance,
                "{\"reference\":\"second\",\"amount\":500}").status(), "cannot pay more than is held");
        assertEquals(403, S.call(port, "POST", "/api/v1/admin/creditor-payouts/" + campaign, S.token("user-" + run, "USER"),
                "{\"reference\":\"third\",\"amount\":1}").status());
    }
}
