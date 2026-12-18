package com.brightforth.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HtmlTextTest {
    @Test
    void keepsTextAndLinkAddressesAndDropsMarkup() {
        String html = "<html><head><style>p{color:red}</style></head><body><div style=\"display:none\">hidden</div>"
                + "<h1>Deposit &amp; more</h1><p>Hello<br>there</p><table><tr><td>Reference</td><td>ABC123</td></tr></table>"
                + "<a href=\"https://example.com/x?a=1&amp;b=2\">Open</a> <a href=\"mailto:help@example.com\">help@example.com</a></body></html>";
        String text = HtmlText.plain(html);
        assertTrue(text.contains("Deposit & more"), text);
        assertTrue(text.contains("Hello\nthere"), text);
        assertTrue(text.contains("Reference ABC123"), text);
        assertTrue(text.contains("Open: https://example.com/x?a=1&b=2"), text);
        assertTrue(text.contains("help@example.com"), text);
        assertFalse(text.contains("hidden") || text.contains("<") || text.contains("color:red"), text);
    }
}
