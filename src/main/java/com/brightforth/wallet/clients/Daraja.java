package com.brightforth.wallet.clients;

import com.brightforth.wallet.config.Mpesa;
import com.brightforth.wallet.utils.Json;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Safaricom's Daraja API. Nothing here retries a request that moves money. Every answer says whether Safaricom clearly
 * refused, clearly accepted, or did not answer, because only the last case needs a person to look.
 */
@Component
public class Daraja {
    /** The answer to a request that is completed later. {@code definite} is false when it is not known whether it was received. */
    public record Ack(boolean accepted, boolean definite, String conversationId, String originatorId, String message) {}

    public record Registered(boolean ok, boolean duplicate, String message) {}

    public record Owner(boolean found, String first, String middle, String last, String message) {}

    public record Pulled(boolean ok, String message, List<Map<String, Object>> rows) {}

    private record Reply(int status, Map<String, Object> body) {}

    private static final class Unreachable extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Unreachable(Throwable cause) {
            super("Safaricom did not answer", cause);
        }
    }

    private final Mpesa cfg;
    private final RestClient http;
    private volatile String token;
    private volatile Instant tokenExpires = Instant.EPOCH;

    public Daraja(Mpesa cfg) {
        this.cfg = cfg;
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(25));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    // ---------------------------------------------------------------- plumbing

    private Reply send(HttpMethod method, String url, String authorization, Object body) {
        try {
            RestClient.RequestBodySpec spec = http.method(method).uri(url).header("Authorization", authorization)
                    .contentType(MediaType.APPLICATION_JSON);
            if (body != null) spec = spec.body(body);
            return spec.exchange((request, response) -> {
                int status = response.getStatusCode().value();
                String raw = new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
                return new Reply(status, Json.object(raw));
            });
        } catch (ResourceAccessException e) {
            throw new Unreachable(e);
        }
    }

    private String token() {
        if (!cfg.apiConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "M-Pesa is not configured. Fill in the MPESA values in .env");
        }
        String t = token;
        if (t != null && Instant.now().isBefore(tokenExpires)) return t;
        synchronized (this) {
            if (token != null && Instant.now().isBefore(tokenExpires)) return token;
            String basic = Base64.getEncoder().encodeToString((cfg.consumerKey + ":" + cfg.consumerSecret).getBytes(StandardCharsets.UTF_8));
            Reply r;
            try {
                r = send(HttpMethod.GET, cfg.baseUrl + "/oauth/v1/generate?grant_type=client_credentials", "Basic " + basic, null);
            } catch (Unreachable e) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Safaricom could not be reached");
            }
            Object access = r.body() == null ? null : r.body().get("access_token");
            if (r.status() != 200 || access == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Safaricom did not give a token. Check the consumer key and secret");
            }
            long ttl = 3599;
            try {
                ttl = Long.parseLong(String.valueOf(r.body().get("expires_in")).trim());
            } catch (NumberFormatException ignored) {
                // Keep the usual lifetime.
            }
            token = access.toString();
            tokenExpires = Instant.now().plusSeconds(Math.max(ttl - 120, 30));
            return token;
        }
    }

    /** Throws 502 when Safaricom cannot be reached. For requests that do not move money. */
    private Reply post(String path, Object body) {
        String bearer = "Bearer " + token();
        try {
            return send(HttpMethod.POST, cfg.baseUrl + path, bearer, body);
        } catch (Unreachable e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Safaricom did not answer");
        }
    }

    private static String stamp() {
        return ZonedDateTime.now(ZoneId.of("Africa/Nairobi")).format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
    }

    private static String str(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    // --------------------------------------------------------------- STK push

    private Map<String, Object> signed() {
        String ts = stamp();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("BusinessShortCode", cfg.shortcode);
        m.put("Password", Base64.getEncoder().encodeToString((cfg.shortcode + cfg.passkey + ts).getBytes(StandardCharsets.UTF_8)));
        m.put("Timestamp", ts);
        return m;
    }

    /** Returns the CheckoutRequestID. */
    public String stkPush(String phone, long shillings) {
        if (!cfg.stkConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "M-Pesa is not configured. Fill in the MPESA values in .env");
        }
        Map<String, Object> b = signed();
        b.put("TransactionType", "CustomerPayBillOnline");
        b.put("Amount", shillings);
        b.put("PartyA", phone);
        b.put("PartyB", cfg.shortcode);
        b.put("PhoneNumber", phone);
        b.put("CallBackURL", cfg.stkUrl());
        b.put("AccountReference", "Brightforth");
        b.put("TransactionDesc", "Wallet deposit");
        Reply r = post("/mpesa/stkpush/v1/processrequest", b);
        if (r.status() != 200 || r.body() == null || !"0".equals(str(r.body(), "ResponseCode")) || str(r.body(), "CheckoutRequestID").isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Safaricom did not accept the STK push");
        }
        return str(r.body(), "CheckoutRequestID");
    }

    /** Safaricom's ResultCode, or null while it is still processing or cannot be asked. Null never means failed. */
    public String query(String checkoutId) {
        try {
            Map<String, Object> b = signed();
            b.put("CheckoutRequestID", checkoutId);
            Reply r = post("/mpesa/stkpushquery/v1/query", b);
            return r.body() == null || r.body().get("ResultCode") == null ? null : r.body().get("ResultCode").toString();
        } catch (RestClientException | ResponseStatusException e) {
            return null;
        }
    }

    // --------------------------------------------------------------- paybill

    /** Tells Safaricom where to send paybill validations and confirmations. Safaricom allows this once per shortcode. */
    public Registered registerC2b(String responseType) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("ShortCode", cfg.paybill);
        b.put("ResponseType", responseType);
        b.put("ConfirmationURL", cfg.c2bConfirmationUrl());
        b.put("ValidationURL", cfg.c2bValidationUrl());
        Reply r = null;
        for (int attempt = 1; attempt <= 3 && r == null; attempt++) {
            try {
                r = post("/mpesa/c2b/v2/registerurl", b);
            } catch (ResponseStatusException e) {
                if (attempt == 3 || e.getStatusCode().value() != 502) throw e;
            }
        }
        Map<String, Object> body = r.body();
        String code = str(body, "errorCode");
        if ("500.003.1001".equals(code)) {
            return new Registered(false, true, "These addresses are already registered for this paybill. Safaricom does not allow them to be replaced. "
                    + "On production, ask Safaricom to delete them first. On the sandbox, register again after changing the shortcode.");
        }
        String responseCode = str(body, "ResponseCode");
        String description = str(body, "ResponseDescription");
        boolean ok = r.status() == 200 && (responseCode.matches("0+") || description.toLowerCase().contains("success"));
        if (ok) return new Registered(true, false, "Registered. Safaricom will call " + cfg.c2bValidationUrl().replace(cfg.callbackSecret, "***")
                + " and " + cfg.c2bConfirmationUrl().replace(cfg.callbackSecret, "***"));
        String why = !str(body, "errorMessage").isEmpty() ? str(body, "errorMessage") : (description.isEmpty() ? "Safaricom refused the registration" : description);
        return new Registered(false, false, why + (code.isEmpty() ? "" : " (" + code + ")"));
    }

    /** Sandbox only: makes Safaricom pretend a customer paid the paybill. */
    public String simulateC2b(long shillings, String msisdn, String billRef) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("ShortCode", cfg.paybill);
        b.put("CommandID", "CustomerPayBillOnline");
        b.put("Amount", shillings);
        b.put("Msisdn", msisdn);
        b.put("BillRefNumber", billRef);
        Reply r = post("/mpesa/c2b/v2/simulate", b);
        String message = !str(r.body(), "ResponseDescription").isEmpty() ? str(r.body(), "ResponseDescription") : str(r.body(), "errorMessage");
        return r.status() == 200 ? (message.isEmpty() ? "Accepted" : message) : (message.isEmpty() ? "Safaricom refused the simulation" : message);
    }

    // --------------------------------------------------- requests answered later

    private Ack classify(Reply r, String originatorId) {
        Map<String, Object> b = r.body();
        if (b == null) return new Ack(false, false, null, originatorId, "Safaricom sent no readable answer");
        String code = str(b, "ResponseCode");
        String conv = str(b, "ConversationID");
        String orig = str(b, "OriginatorConversationID");
        String desc = !str(b, "ResponseDescription").isEmpty() ? str(b, "ResponseDescription") : str(b, "errorMessage");
        if (r.status() == 200 && code.equals("0")) {
            return new Ack(true, true, conv.isEmpty() ? null : conv, orig.isEmpty() ? originatorId : orig, desc);
        }
        // A client error or a non zero code means Safaricom looked at the request and refused it. A server error, no body, or a
        // body we cannot read means we do not know.
        if (r.status() < 500 && (!str(b, "errorCode").isEmpty() || (!code.isEmpty() && !code.equals("0")))) {
            String shown = desc.isEmpty() ? "Safaricom refused the request" : desc;
            return new Ack(false, true, null, originatorId, shown);
        }
        return new Ack(false, false, null, originatorId, "Safaricom sent an answer we could not understand");
    }

    private Ack ask(String path, Map<String, Object> body, String originatorId) {
        String bearer = "Bearer " + token();
        try {
            return classify(send(HttpMethod.POST, cfg.baseUrl + path, bearer, body), originatorId);
        } catch (Unreachable e) {
            return new Ack(false, false, null, originatorId, "Safaricom did not answer");
        }
    }

    private Map<String, Object> initiated(String initiatorKey, String command) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put(initiatorKey, cfg.initiatorName);
        b.put("SecurityCredential", credential());
        b.put("CommandID", command);
        return b;
    }

    private String credential() {
        if (!cfg.initiatorConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "M-Pesa payouts and queries are not set up. Fill in MPESA_INITIATOR_NAME, MPESA_INITIATOR_PASSWORD, MPESA_CERTIFICATE and MPESA_CALLBACK_SECRET");
        }
        try {
            return SecurityCredentials.encrypt(cfg.initiatorPassword, cfg.certificate);
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        }
    }

    /** Pays a customer. The same {@code originatorId} is returned with the result, and is how the result finds the withdrawal. */
    public Ack b2c(String originatorId, String phone, long shillings, String remarks) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("OriginatorConversationID", originatorId);
        b.putAll(initiated("InitiatorName", "BusinessPayment"));
        b.put("Amount", shillings);
        b.put("PartyA", cfg.paybill);
        b.put("PartyB", phone);
        b.put("Remarks", remarks);
        b.put("QueueTimeOutURL", cfg.b2cTimeoutUrl());
        b.put("ResultURL", cfg.b2cResultUrl());
        b.put("Occassion", "Wallet withdrawal");
        return ask("/mpesa/b2c/v3/paymentrequest", b, originatorId);
    }

    public Ack accountBalance() {
        Map<String, Object> b = initiated("Initiator", "AccountBalance");
        b.put("PartyA", cfg.paybill);
        b.put("IdentifierType", "4");
        b.put("Remarks", "Balance check");
        b.put("QueueTimeOutURL", cfg.opsTimeoutUrl());
        b.put("ResultURL", cfg.opsResultUrl());
        return ask("/mpesa/accountbalance/v1/query", b, null);
    }

    public Ack transactionStatus(String transactionId, String remarks) {
        Map<String, Object> b = initiated("Initiator", "TransactionStatusQuery");
        b.put("TransactionID", transactionId);
        b.put("PartyA", cfg.paybill);
        b.put("IdentifierType", "4");
        b.put("ResultURL", cfg.opsResultUrl());
        b.put("QueueTimeOutURL", cfg.opsTimeoutUrl());
        b.put("Remarks", remarks);
        b.put("Occasion", "Status check");
        return ask("/mpesa/transactionstatus/v1/query", b, null);
    }

    public Ack reversal(String transactionId, long shillings, String remarks) {
        Map<String, Object> b = initiated("Initiator", "TransactionReversal");
        b.put("TransactionID", transactionId);
        b.put("Amount", shillings);
        b.put("ReceiverParty", cfg.paybill);
        b.put("RecieverIdentifierType", "11");
        b.put("ResultURL", cfg.opsResultUrl());
        b.put("QueueTimeOutURL", cfg.opsTimeoutUrl());
        b.put("Remarks", remarks);
        b.put("Occasion", "Reversal");
        return ask("/mpesa/reversal/v1/request", b, null);
    }

    // ------------------------------------------------------ pull transactions

    public Registered registerPull() {
        if (cfg.pullNominatedNumber.isBlank()) {
            return new Registered(false, false, "Set MPESA_PULL_NOMINATED_NUMBER to the phone number that registered the paybill");
        }
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("ShortCode", cfg.paybill);
        b.put("RequestType", "Pull");
        b.put("NominatedNumber", cfg.pullNominatedNumber);
        b.put("CallBackURL", cfg.pullUrl());
        Reply r = post("/pulltransactions/v1/register", b);
        String status = !str(r.body(), "ResponseStatus").isEmpty() ? str(r.body(), "ResponseStatus") : str(r.body(), "Response Status");
        String desc = !str(r.body(), "ResponseDescription").isEmpty() ? str(r.body(), "ResponseDescription") : str(r.body(), "Response Description");
        boolean ok = status.equals("1000") || status.equals("1001");
        return new Registered(ok, status.equals("1001"), desc.isEmpty() ? (ok ? "Registered" : "Safaricom refused the registration") : desc);
    }

    /** One page of paybill payments between two moments, Nairobi time. */
    public Pulled pull(LocalDateTime from, LocalDateTime to, int offset) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("ShortCode", cfg.paybill);
        b.put("StartDate", from.format(fmt));
        b.put("EndDate", to.format(fmt));
        b.put("OffSetValue", String.valueOf(offset));
        Reply r = post("/pulltransactions/v1/query", b);
        Map<String, Object> body = r.body();
        if (body == null) return new Pulled(false, "Safaricom sent no readable answer", List.of());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object entry : Json.list(body.get("Response"))) {
            if (entry instanceof List<?> inner) {
                for (Object x : inner) addRow(rows, x);
            } else {
                addRow(rows, entry);
            }
        }
        String code = !str(body, "ResponseCode").isEmpty() ? str(body, "ResponseCode") : str(body, "ResponseStatus");
        boolean ok = r.status() == 200 && (code.equals("0") || code.equals("1000") || !rows.isEmpty());
        String message = !str(body, "ResponseMessage").isEmpty() ? str(body, "ResponseMessage") : str(body, "ResponseDescription");
        return new Pulled(ok, message.isEmpty() ? (ok ? "Done" : "Safaricom refused the query") : message, rows);
    }

    private static void addRow(List<Map<String, Object>> rows, Object x) {
        if (!(x instanceof Map<?, ?> m)) return;
        Map<String, Object> row = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) row.put(String.valueOf(e.getKey()), e.getValue());
        rows.add(row);
    }

    // ----------------------------------------------------------- name check

    /** The name registered on a phone number, with most of it hidden by Safaricom. Needs the B2C Hakikisha product. */
    public Owner phoneOwner(String msisdn) {
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("requestID", UUID.randomUUID().toString());
        header.put("timestamp", String.valueOf(System.currentTimeMillis() / 1000));
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("msisdn", msisdn);
        inner.put("shortcode", cfg.nameCheckShortcode);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("header", header);
        body.put("body", inner);
        Reply r = post("/mpesa/b2c/hakikisha/v1/hakikisha", body);
        Map<String, Object> m = r.body();
        if (m == null || !str(m, "errorMessage").isEmpty()) return new Owner(false, null, null, null, "The name check could not be completed right now");
        String status = Json.text(m, "header", "status");
        Map<String, Object> answer = m.get("body") instanceof Map<?, ?> a ? cast(a) : new LinkedHashMap<>();
        if ("200".equals(status)) {
            String first = str(answer, "firstName").trim();
            String middle = str(answer, "middleName").trim();
            String last = str(answer, "lastName").trim();
            if (first.isEmpty() && middle.isEmpty() && last.isEmpty()) return new Owner(false, null, null, null, "Safaricom did not return a name for this number");
            return new Owner(true, first, middle, last, "Name found");
        }
        String reason = !str(answer, "message").isEmpty() ? str(answer, "message") : Json.text(m, "header", "message");
        String lower = reason == null ? "" : reason.toLowerCase();
        String friendly = lower.contains("not exist") ? "No M-Pesa customer was found for this number"
                : lower.contains("invalid phone") ? "This does not look like a valid M-Pesa number" : "The name for this number could not be confirmed";
        return new Owner(false, null, null, null, friendly);
    }

    private static Map<String, Object> cast(Map<?, ?> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        return out;
    }
}
