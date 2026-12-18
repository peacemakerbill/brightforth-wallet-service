package com.brightforth.wallet.security;

import com.brightforth.wallet.clients.AuthServiceClient;
import com.brightforth.wallet.models.dto.ApiResponse;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Signs requests in. A person arrives with the access token the auth service signed, and another Brightforth service with
 * the shared service key. The wallet is keyed by email, so the token's user id is turned into an email once and remembered
 * for a few minutes. The principal name is that email, and the user id is on the request as the {@code userId} attribute.
 */
public final class TokenFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(TokenFilter.class);
    private static final List<String> ROLES = List.of("USER", "SPONSOR", "MODERATOR", "COMPLIANCE", "FINANCE", "ADMIN");
    private static final long EMAIL_MINUTES = 10;

    /**
     * Requests that move money out of a wallet, that charge the person's card, that change how much may leave, or that
     * change a balance by hand. They need the activated account and a fresh password confirmation.
     */
    private static boolean movesMoneyOut(HttpServletRequest req) {
        if (!"POST".equals(req.getMethod())) return false;
        String path = req.getRequestURI();
        return path.equals("/api/v1/disbursements") || path.equals("/api/v1/disbursements/b2pochi") || path.equals("/api/v1/wallet/transfer")
                || path.equals("/api/v1/wallet/topups") || path.equals("/api/v1/wallet/limits")
                || path.matches("/api/v1/wallet/requests/[^/]+/pay")
                || path.matches("/api/v1/admin/wallet/wallets/[^/]+/(credit|debit)")
                || path.matches("/api/v1/admin/wallet/adjustment-requests/[^/]+/approve");
    }

    private record Known(String email, long until) {}

    private final PublicKey key;
    private final byte[] internalKey;
    private final AuthServiceClient auth;
    private final JsonMapper json;
    private final ConcurrentHashMap<String, Known> emails = new ConcurrentHashMap<>();

    public TokenFilter(PublicKey key, String internalKey, AuthServiceClient auth, JsonMapper json) {
        this.key = key;
        this.internalKey = internalKey.getBytes(StandardCharsets.UTF_8);
        this.auth = auth;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain next) throws ServletException, IOException {
        String given = req.getHeader("X-Internal-Api-Key");
        String header = req.getHeader("Authorization");
        if (req.getRequestURI().startsWith("/internal/")) {
            if (given != null && MessageDigest.isEqual(internalKey, given.getBytes(StandardCharsets.UTF_8))) {
                set("internal-service", "INTERNAL_SERVICE");
            }
        } else if (header != null && header.startsWith("Bearer ")) {
            Claims claims = parse(header.substring(7));
            String role = claims == null ? null : claims.get("role", String.class);
            if (claims != null && role != null && ROLES.contains(role) && !Revoked.is(claims.get("sid", String.class))) {
                Optional<String> email = emailOf(claims.getSubject());
                if (email.isPresent()) {
                    if (movesMoneyOut(req) && !allowed(req, res, claims)) return;
                    req.setAttribute("userId", claims.getSubject());
                    set(email.get(), role);
                }
            }
        }
        next.doFilter(req, res);
    }

    /** Writes the refusal itself and answers false when this request may not move money out. */
    private boolean allowed(HttpServletRequest req, HttpServletResponse res, Claims claims) throws IOException {
        if (Boolean.TRUE.equals(claims.get("unactivated", Boolean.class))) {
            refuse(res, 403, "Activate your account first. Open the link we emailed you, or ask for a new one from your Profile");
            return false;
        }
        Claims confirm = parse(req.getHeader("X-Confirm-Token"));
        if (confirm == null || !"confirm".equals(confirm.get("purpose", String.class)) || !claims.getSubject().equals(confirm.getSubject())) {
            refuse(res, 428, "Confirm your password first");
            return false;
        }
        return true;
    }

    private void refuse(HttpServletResponse res, int status, String message) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        res.getWriter().write(json.writeValueAsString(ApiResponse.error(message)));
    }

    private Claims parse(String token) {
        if (token == null || token.isBlank()) return null;
        try {
            return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Optional<String> emailOf(String userId) {
        long now = System.currentTimeMillis();
        Known known = emails.get(userId);
        if (known != null && known.until() > now) return Optional.of(known.email());
        try {
            Optional<Map<String, Object>> card = auth.contact(userId);
            String email = card.map(c -> c.get("email")).map(Object::toString).orElse(null);
            String status = card.map(c -> c.get("status")).map(Object::toString).orElse("ACTIVE");
            if (email == null || email.isBlank() || !"ACTIVE".equals(status)) {
                emails.remove(userId);
                return Optional.empty();
            }
            if (emails.size() > 10_000) emails.entrySet().removeIf(e -> e.getValue().until() <= now);
            emails.put(userId, new Known(email, now + EMAIL_MINUTES * 60_000L));
            return Optional.of(email);
        } catch (RuntimeException e) {
            log.warn("Could not look up the email for user {}: {}", userId, e.getMessage());
            return known == null ? Optional.empty() : Optional.of(known.email());
        }
    }

    private void set(String who, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                who, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
