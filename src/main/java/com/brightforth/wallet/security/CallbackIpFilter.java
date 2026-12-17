package com.brightforth.wallet.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Safaricom does not sign its callbacks, so the only proof a callback is real is where it comes from. When
 * {@code MPESA_CALLBACK_ALLOWED_IPS} is set, the M-Pesa callback addresses answer only those addresses. Empty allows any
 * caller, which is fine for local testing and wrong for production. Behind a trusted proxy set {@code MPESA_TRUST_PROXY=true}
 * so the caller's address is read from X-Forwarded-For.
 */
@Component
public class CallbackIpFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(CallbackIpFilter.class);

    private final Set<String> allowed;
    private final boolean trustProxy;

    public CallbackIpFilter(@Value("${mpesa.callback-allowed-ips:}") String allowed, @Value("${mpesa.trust-proxy:false}") boolean trustProxy) {
        this.allowed = Arrays.stream(allowed.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        this.trustProxy = trustProxy;
        if (this.allowed.isEmpty()) {
            log.warn("MPESA_CALLBACK_ALLOWED_IPS is empty: any caller can reach the M-Pesa callbacks. Set it before production.");
        }
    }

    private static boolean isMpesaCallback(String path) {
        return path.equals("/payments/stk-callback") || path.equals("/payments/c2b-validation") || path.equals("/payments/c2b-confirmation")
                || (path.startsWith("/payments/mpesa/") && !path.startsWith("/payments/mpesa/c2b/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain next) throws ServletException, IOException {
        if (!allowed.isEmpty() && isMpesaCallback(req.getRequestURI())) {
            String caller = req.getRemoteAddr();
            String forwarded = trustProxy ? req.getHeader("X-Forwarded-For") : null;
            if (forwarded != null && !forwarded.isBlank()) caller = forwarded.split(",")[0].trim();
            if (!allowed.contains(caller)) {
                log.warn("Refused an M-Pesa callback from {}", caller);
                res.setStatus(HttpServletResponse.SC_FORBIDDEN);
                return;
            }
        }
        next.doFilter(req, res);
    }
}
