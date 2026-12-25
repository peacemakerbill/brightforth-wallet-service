package com.brightforth.wallet.utils;

import jakarta.activation.DataHandler;
import jakarta.mail.Multipart;
import jakarta.mail.MessagingException;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimePart;
import jakarta.mail.util.ByteArrayDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts the Brightforth logo, header banners and icons in an email.
 *
 * Templates point at images with a content id, for example {@code <img src="cid:brightforth-header-success">}. This class
 * reads the finished HTML, finds every {@code cid:} reference and handles each picture one of two ways.
 *
 * <p><b>Linked.</b> When the service has a public address (PUBLIC_URL, or EMAIL_ASSETS_URL when it is set), {@code cid:name}
 * in the HTML becomes that address followed by {@code /email-assets/name.png}, which this service serves itself, and nothing
 * is attached. Gmail lists any picture that travels inside an email as an attachment chip in the inbox, even an inline
 * one, so linking is what keeps the inbox clean. See {@link EmailPictureLinks} for which addresses count as public.
 *
 * <p><b>Embedded (fallback).</b> Without a public address, for example while the service runs on a laptop, the picture is
 * added to the message as an inline part with a content id and no file name, so the email still looks right in Gmail,
 * Outlook and Apple Mail.
 *
 * Call {@link #attach} after {@code helper.setText(...)}. The helper must be multipart, which
 * {@code new MimeMessageHelper(message, true, "UTF-8")} is.
 */
public final class EmailAssets {

    private static final Logger log = LoggerFactory.getLogger(EmailAssets.class);
    private static final Pattern CID = Pattern.compile("cid:([a-z0-9-]+)");
    private static final String[][] TYPES = {{"png", "image/png"}, {"gif", "image/gif"}};

    /** The pictures are small and never change while the service runs, so each is read from the jar once. */
    private static final Map<String, byte[]> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> MISSING = ConcurrentHashMap.newKeySet();
    /** Picture name to the address it is linked from. Only pictures that exist are in here. */
    private static final Map<String, String> LINKS = new ConcurrentHashMap<>();

    /** Where pictures are linked from, or null when they travel inside the email. */
    private static volatile String base;

    private EmailAssets() {
    }

    /** Sets where the pictures are linked from. Called once when the service starts, with EMAIL_ASSETS_URL or else PUBLIC_URL. */
    public static void serveFrom(String setting) {
        base = EmailPictureLinks.base(setting);
        LINKS.clear();
        if (base != null) {
            log.info("EMAIL: pictures are linked from this service's public address, so Gmail shows no attachment chip.");
        } else if (setting == null || setting.isBlank()) {
            log.info("EMAIL: pictures travel inside each email. Set PUBLIC_URL to this service's public address to link them instead, which keeps Gmail from showing an attachment chip.");
        } else if (setting.strip().equalsIgnoreCase("embed")) {
            log.info("EMAIL: EMAIL_ASSETS_URL is embed, so pictures travel inside each email.");
        } else {
            log.info("EMAIL: the public address is not one a mail reader can reach (a local or private address, or not http or https), so pictures travel inside each email.");
        }
    }

    public static void attach(MimeMessageHelper helper, String html) throws MessagingException {
        if (html == null || html.isEmpty()) {
            return;
        }
        Map<String, String> linked = new LinkedHashMap<>();
        Set<String> embedded = new LinkedHashSet<>();
        Matcher matcher = CID.matcher(html);
        while (matcher.find()) {
            String name = matcher.group(1);
            String url = link(name);
            if (url != null) {
                linked.put(name, url);
            } else {
                embedded.add(name);
            }
        }
        if (!linked.isEmpty()) {
            try {
                link(helper.getMimeMessage(), linked);
            } catch (MessagingException e) {
                // Never lose an email over its pictures: fall back to embedding the ones that could not be linked.
                log.warn("EMAIL: could not link the pictures, embedding them instead: {}", e.getMessage());
                embedded.addAll(linked.keySet());
            }
        }
        for (String name : embedded) {
            for (String[] type : TYPES) {
                byte[] bytes = bytes(name, type[0]);
                if (bytes != null) {
                    inline(helper, name, bytes, type[1]);
                    break;
                }
            }
        }
    }

    /** The address a picture is linked from, or null when it is not linked: no public address, or no such picture. */
    private static String link(String name) {
        String root = base;
        if (root == null) {
            return null;
        }
        return LINKS.computeIfAbsent(name, key -> {
            for (String[] type : TYPES) {
                byte[] bytes = bytes(key, type[0]);
                if (bytes != null) {
                    return EmailPictureLinks.url(root, key + "." + type[0], bytes);
                }
            }
            return null;
        });
    }

    /** Points the named {@code cid:} references in the HTML part of the message at their linked pictures. */
    private static void link(Part part, Map<String, String> hosted) throws MessagingException {
        try {
            Object content = part.getContent();
            if (content instanceof Multipart multipart) {
                for (int i = 0; i < multipart.getCount(); i++) {
                    link(multipart.getBodyPart(i), hosted);
                }
            } else if (content instanceof String html && part instanceof MimePart mime
                    && part.getDataHandler().getContentType().toLowerCase(Locale.ROOT).startsWith("text/html")) {
                String linked = CID.matcher(html).replaceAll(match -> {
                    String url = hosted.get(match.group(1));
                    return Matcher.quoteReplacement(url != null ? url : match.group());
                });
                if (!linked.equals(html)) {
                    mime.setText(linked, "UTF-8", "html");
                }
            }
        } catch (IOException e) {
            throw new MessagingException("Could not link the email pictures", e);
        }
    }

    /** Adds one picture the way mail clients expect an embedded image: inline, with a content id, and no file name. */
    static void inline(MimeMessageHelper helper, String contentId, byte[] bytes, String mime) throws MessagingException {
        MimeBodyPart part = new MimeBodyPart();
        part.setDataHandler(new DataHandler(new ByteArrayDataSource(bytes, mime)));
        part.setContentID("<" + contentId + ">");
        part.setDisposition(MimeBodyPart.INLINE);
        part.setHeader("Content-Transfer-Encoding", "base64");
        helper.getMimeMultipart().addBodyPart(part);
    }

    private static byte[] bytes(String name, String extension) {
        String key = name + "." + extension;
        byte[] cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        ClassPathResource resource = new ClassPathResource("email-assets/" + key);
        if (!resource.exists()) {
            return null;
        }
        try (InputStream in = resource.getInputStream()) {
            byte[] read = in.readAllBytes();
            CACHE.put(key, read);
            return read;
        } catch (IOException e) {
            if (MISSING.add(key)) {
                log.warn("EMAIL: could not read the picture {}: {}", key, e.getMessage());
            }
            return null;
        }
    }

    /** Builds a multipart helper for the message, the shape {@link #attach} needs. */
    public static MimeMessageHelper helper(MimeMessage message) throws MessagingException {
        return new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED, "UTF-8");
    }
}
