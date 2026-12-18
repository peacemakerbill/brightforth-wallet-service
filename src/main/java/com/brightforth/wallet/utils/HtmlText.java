package com.brightforth.wallet.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.util.HtmlUtils;

/** Makes the plain text twin of an HTML email, so clients and spam filters that want one have one. */
public final class HtmlText {
    private static final Pattern LINK = Pattern.compile("<a\\s[^>]*href=\"([^\"]*)\"[^>]*>(.*?)</a>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private HtmlText() {
    }

    public static String plain(String html) {
        String t = html.replaceAll("(?is)<(style|head|script)[^>]*>.*?</\\1>", "")
                .replaceAll("(?is)<div[^>]*display:none[^>]*>.*?</div>", "")
                .replaceAll("(?s)<!--.*?-->", "");
        t = LINK.matcher(t).replaceAll(hit -> {
            String label = hit.group(2).replaceAll("<[^>]+>", "").trim();
            String url = HtmlUtils.htmlUnescape(hit.group(1));
            if (url.startsWith("mailto:")) {
                return Matcher.quoteReplacement(url.substring(7));
            }
            return Matcher.quoteReplacement(label.equals(url) || label.isEmpty() ? url : label + ": " + url);
        });
        t = t.replaceAll("(?i)</(td)>\\s*<td[^>]*>", " ")
                .replaceAll("(?i)<br\\s*/?>|</(p|div|tr|h1|h2|h3|table)>", "\n")
                .replaceAll("<[^>]+>", "");
        t = HtmlUtils.htmlUnescape(t).replace('\u00A0', ' ');
        t = t.replaceAll("[ \\t]+", " ").replaceAll(" ?\\n ?", "\n").replaceAll("\\n{3,}", "\n\n");
        return t.strip() + "\n";
    }
}
