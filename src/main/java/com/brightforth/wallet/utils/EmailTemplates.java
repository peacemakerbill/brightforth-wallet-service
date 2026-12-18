package com.brightforth.wallet.utils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.util.HtmlUtils;

/**
 * Builds a Brightforth email page from templates/email/layout.html and one body file next to it.
 *
 * A placeholder looks like {{name}} and is replaced in one pass, so a value can never be read as another placeholder.
 * Values are escaped for HTML, except those whose name ends in Html (and extraRows), which the caller has built from
 * already escaped pieces. A placeholder with no value becomes empty text.
 */
public final class EmailTemplates {
    private static final Pattern TOKEN = Pattern.compile("\\{\\{(\\w+)}}");
    private static final String FOLDER = "templates/email/";
    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();

    private EmailTemplates() {
    }

    public static String page(String body, Map<String, String> values) {
        String inner = expand(load(body), values);
        return expand(load("layout.html"), with(values, "bodyHtml", inner));
    }

    private static Map<String, String> with(Map<String, String> values, String key, String value) {
        Map<String, String> copy = new HashMap<>(values);
        copy.put(key, value);
        return copy;
    }

    private static String expand(String template, Map<String, String> values) {
        Matcher m = TOKEN.matcher(template);
        return m.replaceAll(hit -> {
            String key = hit.group(1);
            String value = values.get(key);
            if (value == null) {
                return "";
            }
            boolean raw = key.endsWith("Html") || "extraRows".equals(key);
            return Matcher.quoteReplacement(raw ? value : HtmlUtils.htmlEscape(value));
        });
    }

    private static String load(String file) {
        return CACHE.computeIfAbsent(file, name -> {
            try (var in = new ClassPathResource(FOLDER + name, EmailTemplates.class.getClassLoader()).getInputStream()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException("Email template " + FOLDER + name + " is missing", e);
            }
        });
    }
}
