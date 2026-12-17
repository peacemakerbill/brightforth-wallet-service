package com.brightforth.wallet.config;

import com.brightforth.wallet.security.Revoked;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.security.PublicKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfig {

    @Bean
    UserDetailsService noGeneratedUser() {
        return name -> { throw new UsernameNotFoundException("Token authentication only"); };
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http,
                              @Value("${jwt.public-key}") String publicKey,
                              @Value("${internal.api-key}") String internalKey,
                              @Value("${AUTH_SERVICE_URL:http://localhost:9101}") String authUrl,
                              @Value("${app.allowed-origins}") List<String> origins) throws Exception {
        if (internalKey.length() < 32) throw new IllegalStateException("INTERNAL_API_KEY must be at least 32 characters");
        PublicKey key = JwtKeys.publicKey(publicKey);
        Revoked.start(authUrl, internalKey);
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOriginPatterns(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Confirm-Token"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        http.csrf(c -> c.disable())
            .cors(c -> c.configurationSource(source))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/console", "/console/", "/console/*").permitAll()
                .requestMatchers("/health", "/error", "/webhooks/**").permitAll()
                .requestMatchers("/internal/**").hasRole("INTERNAL")
                .requestMatchers("/api/v1/admin/withdrawals/**", "/api/v1/admin/creditor-payouts/**", "/api/v1/admin/mpesa/**",
                        "/api/v1/admin/c2b/**", "/api/v1/admin/ledger/**").hasAnyRole("FINANCE", "ADMIN")
                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                .anyRequest().hasAnyRole("USER", "SPONSOR", "MODERATOR", "COMPLIANCE", "FINANCE", "ADMIN"))
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) -> res.sendError(401))
                .accessDeniedHandler((req, res, ex) -> res.sendError(403)))
            .addFilterBefore(new AuthFilter(key, internalKey), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    public static final class AuthFilter extends OncePerRequestFilter {
        private final PublicKey key;
        private final byte[] internalKey;

        public AuthFilter(PublicKey key, String internalKey) {
            this.key = key;
            this.internalKey = internalKey.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain next)
                throws ServletException, IOException {
            String given = req.getHeader("X-Internal-Api-Key");
            String header = req.getHeader("Authorization");
            if (req.getRequestURI().startsWith("/internal/")) {
                if (given != null && MessageDigest.isEqual(internalKey, given.getBytes(StandardCharsets.UTF_8))) {
                    set("internal", "INTERNAL");
                }
            } else if (header != null && header.startsWith("Bearer ")) {
                try {
                    Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(header.substring(7)).getPayload();
                    if (Boolean.TRUE.equals(c.get("unactivated", Boolean.class)) && "POST".equals(req.getMethod())
                            && req.getRequestURI().matches("/api/v1/wallet/withdrawals")) {
                        res.setStatus(403);
                        res.setContentType("application/json");
                        res.getWriter().write("{\"message\":\"Activate your account first. Open the link we emailed you, or ask for a new one from your Profile\"}");
                        return;
                    }
                    String role = c.get("role", String.class);
                    if (role != null && java.util.List.of("USER", "SPONSOR", "MODERATOR", "COMPLIANCE", "FINANCE", "ADMIN").contains(role)
                            && !Revoked.is(c.get("sid", String.class))) set(c.getSubject(), role);
                } catch (RuntimeException ignored) {
                    SecurityContextHolder.clearContext();
                }
            }
            next.doFilter(req, res);
        }

        private void set(String who, String role) {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    who, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        }
    }
}
