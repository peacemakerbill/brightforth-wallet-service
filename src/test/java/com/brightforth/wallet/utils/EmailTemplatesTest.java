package com.brightforth.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EmailTemplatesTest {
    private static final String[] PAGES = {
        "deposit-confirmation-email.html", "disbursement-success-email.html", "disbursement-failed-email.html",
        "transfer-notification-email.html", "payment-confirmation-email.html"
    };

    private static Map<String, String> values() {
        Map<String, String> v = new HashMap<>();
        v.put("eyebrow", "Deposit");
        v.put("title", "Deposit received");
        v.put("preheader", "KES 1,500.00 was added to your wallet.");
        v.put("amount", "1,500.00");
        v.put("currency", "KES");
        v.put("reference", "QGH7ABC12");
        v.put("newBalance", "4,200.00");
        v.put("destination", "254712345678");
        v.put("destinationLabel", "M-Pesa number");
        v.put("summary", "KES 1,500.00 was added to your wallet.");
        v.put("reason", "The provider declined the request");
        v.put("service", "Water bill");
        v.put("counterpartyEmail", "jane@example.com");
        v.put("counterpartyLabel", "Sent To");
        v.put("amountLabel", "Amount Sent");
        v.put("timestamp", "18 Dec 2026, 9:30 AM");
        v.put("appUrl", "https://app.example.com");
        v.put("supportEmail", "help@example.com");
        v.put("year", "2026");
        v.put("extraRows", "<tr><td>Payment Gateway</td><td>M-Pesa</td></tr>");
        return v;
    }

    @Test
    void everyPageRendersCompletely() {
        for (String page : PAGES) {
            String html = EmailTemplates.page(page, values());
            assertFalse(html.contains("{{"), page);
            assertTrue(html.contains("KES 1,500.00"), page);
            assertTrue(html.contains("QGH7ABC12") || page.startsWith("disbursement-failed"), page);
            assertTrue(html.contains("Payment Gateway"), page);
            assertTrue(html.contains("help@example.com"), page);
            assertTrue(html.contains("Brightforth"), page);
            assertTrue(html.contains("cid:brightforth-logo"), page);
        }
    }

    @Test
    void valuesAreEscaped() {
        Map<String, String> v = values();
        v.put("reference", "<script>alert(1)</script>");
        String html = EmailTemplates.page("deposit-confirmation-email.html", v);
        assertFalse(html.contains("<script>alert"), html);
        assertTrue(html.contains("&lt;script&gt;"), html);
    }

    @Test
    void aValueIsNeverReadAsAPlaceholder() {
        Map<String, String> v = values();
        v.put("reference", "{{amount}}");
        String html = EmailTemplates.page("deposit-confirmation-email.html", v);
        assertTrue(html.contains("{{amount}}"), html);
    }
}
