package com.brightforth.wallet.clients;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Component
public class Daraja {
    private final String base, key, secret, shortcode, passkey, callbackUrl;
    private final RestClient http = RestClient.create();

    public Daraja(@Value("${mpesa.base-url}") String base, @Value("${mpesa.consumer-key}") String key,
                  @Value("${mpesa.consumer-secret}") String secret, @Value("${mpesa.shortcode}") String shortcode,
                  @Value("${mpesa.passkey}") String passkey, @Value("${mpesa.callback-url}") String callbackUrl) {
        this.base = base; this.key = key; this.secret = secret;
        this.shortcode = shortcode; this.passkey = passkey; this.callbackUrl = callbackUrl;
    }

    private String token() {
        if (key.isBlank() || secret.isBlank() || passkey.isBlank() || callbackUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "M-Pesa is not configured. Fill in the MPESA values in .env");
        }
        String basic = Base64.getEncoder().encodeToString((key + ":" + secret).getBytes(StandardCharsets.UTF_8));
        Map<?, ?> r = http.get().uri(base + "/oauth/v1/generate?grant_type=client_credentials")
                .header("Authorization", "Basic " + basic).retrieve().body(Map.class);
        if (r == null || r.get("access_token") == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Daraja returned no token");
        return r.get("access_token").toString();
    }

    private Map<String, Object> signed() {
        String ts = ZonedDateTime.now(ZoneId.of("Africa/Nairobi")).format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("BusinessShortCode", shortcode);
        m.put("Password", Base64.getEncoder().encodeToString((shortcode + passkey + ts).getBytes(StandardCharsets.UTF_8)));
        m.put("Timestamp", ts);
        return m;
    }

    /** Returns the CheckoutRequestID. */
    public String stkPush(String phone, long shillings) {
        String token = token();
        Map<String, Object> b = signed();
        b.put("TransactionType", "CustomerPayBillOnline");
        b.put("Amount", shillings);
        b.put("PartyA", phone);
        b.put("PartyB", shortcode);
        b.put("PhoneNumber", phone);
        b.put("CallBackURL", callbackUrl);
        b.put("AccountReference", "Brightforth");
        b.put("TransactionDesc", "Wallet deposit");
        Map<?, ?> r = http.post().uri(base + "/mpesa/stkpush/v1/processrequest")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .body(b).retrieve().body(Map.class);
        if (r == null || !"0".equals(String.valueOf(r.get("ResponseCode"))) || r.get("CheckoutRequestID") == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Safaricom did not accept the STK push");
        }
        return r.get("CheckoutRequestID").toString();
    }

    /** Safaricom's ResultCode, or null while it is still processing or cannot be asked. Null never means failed. */
    public String query(String checkoutId) {
        try {
            String token = token();
            Map<String, Object> b = signed();
            b.put("CheckoutRequestID", checkoutId);
            Map<?, ?> r = http.post().uri(base + "/mpesa/stkpushquery/v1/query")
                    .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                    .body(b).retrieve().body(Map.class);
            return r == null || r.get("ResultCode") == null ? null : r.get("ResultCode").toString();
        } catch (RestClientException e) {
            return null;
        }
    }
}
