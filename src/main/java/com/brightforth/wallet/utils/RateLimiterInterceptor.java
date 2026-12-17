package com.brightforth.wallet.utils;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Limits how often one caller may use the API. A caller is a signed-in user, or an address when there is no token, so one
 * noisy client cannot use up everyone else's allowance. Provider callbacks are left out in {@code WebConfig}.
 */
@Component
public class RateLimiterInterceptor implements HandlerInterceptor {
    private static final int MAX_CALLERS = 20_000;

    private final int perMinute;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimiterInterceptor(@Value("${rate-limit.requests-per-minute:120}") int perMinute) {
        this.perMinute = perMinute;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (buckets.size() > MAX_CALLERS) buckets.clear();
        Bucket bucket = buckets.computeIfAbsent(caller(request), k -> Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(perMinute).refillIntervally(perMinute, Duration.ofMinutes(1)).build())
                .build());
        if (bucket.tryConsume(1)) return true;
        response.setStatus(429);
        response.setContentType("application/json");
        response.getWriter().write("{\"success\":false,\"message\":\"Too many requests. Wait a moment and try again.\"}");
        return false;
    }

    private static String caller(HttpServletRequest request) {
        String token = request.getHeader("Authorization");
        return token != null && token.length() > 20 ? "t:" + token.substring(token.length() - 24) : "ip:" + request.getRemoteAddr();
    }
}
