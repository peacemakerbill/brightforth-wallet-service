package com.brightforth.wallet.config;

import com.brightforth.wallet.clients.AuthServiceClient;
import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.security.Revoked;
import com.brightforth.wallet.security.TokenFilter;
import jakarta.servlet.http.HttpServletResponse;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Who may call what. People sign in with the token the auth service signed (RS256), other Brightforth services with the
 * shared service key, and the payment providers reach only their own callback addresses.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    /** Every address a provider calls. They carry no token, so each one checks its own signature or secret. */
    private static final String[] CALLBACKS = {
            "/payments/stk-callback", "/payments/c2b-validation", "/payments/c2b-confirmation",
            "/payments/mpesa/b2c/result", "/payments/mpesa/b2c/timeout",
            "/payments/mpesa/b2b/result", "/payments/mpesa/b2b/timeout", "/payments/mpesa/b2b/express-checkout/result",
            "/payments/mpesa/balance/result", "/payments/mpesa/balance/timeout",
            "/payments/mpesa/transactionstatus/result", "/payments/mpesa/transactionstatus/timeout",
            "/payments/mpesa/reversal/result", "/payments/mpesa/reversal/timeout",
            "/payments/mpesa/b2pochi/result", "/payments/mpesa/b2pochi/timeout",
            "/payments/mpesa/pull/callback",
            "/payments/stripe/webhook", "/payments/stripe/connect/webhook",
            "/payments/paypal/webhook", "/payments/flutterwave/webhook", "/payments/nowpayments/webhook"
    };

    private final JsonMapper json;

    @Value("${frontend.url:http://localhost:2000}")
    private String frontendUrl;

    @Value("${cors.allowed-origin-patterns:}")
    private List<String> extraOrigins;

    public SecurityConfig(JsonMapper json) {
        this.json = json;
    }

    @Bean
    UserDetailsService noGeneratedUser() {
        return name -> { throw new UsernameNotFoundException("Token authentication only"); };
    }

    @Bean
    AccessDeniedHandler accessDeniedHandler() {
        return (request, response, denied) -> {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(json.writeValueAsString(ApiResponse.error("You do not have permission to access this resource.")));
        };
    }

    @Bean
    AuthenticationEntryPoint authenticationEntryPoint() {
        return (request, response, failure) -> {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(json.writeValueAsString(ApiResponse.error("Authentication is required to access this resource.")));
        };
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            AuthServiceClient auth,
                                            @Value("${jwt.public-key}") String publicKey,
                                            @Value("${internal.api-key}") String internalKey,
                                            @Value("${auth.service.url}") String authUrl) throws Exception {
        if (internalKey.length() < 32) throw new IllegalStateException("INTERNAL_API_KEY must be at least 32 characters");
        PublicKey key = JwtKeys.publicKey(publicKey);
        Revoked.start(authUrl, internalKey);
        http
            .cors(c -> c.configurationSource(corsConfigurationSource()))
            .csrf(c -> c.disable())
            .exceptionHandling(e -> e.accessDeniedHandler(accessDeniedHandler()).authenticationEntryPoint(authenticationEntryPoint()))
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/email-assets/**").permitAll()
                .requestMatchers("/health", "/error", "/pay/**", "/console", "/console/", "/console/**", "/payments/stripe/config", "/api/v1/wallet/requests/public/*").permitAll()
                .requestMatchers(CALLBACKS).permitAll()
                .requestMatchers("/internal/**").hasRole("INTERNAL_SERVICE")
                .requestMatchers("/api/v1/admin/**", "/payments/mpesa/c2b/**").hasAnyRole("ADMIN", "FINANCE")
                .anyRequest().authenticated())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(new TokenFilter(key, internalKey, auth, json), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        List<String> origins = new ArrayList<>();
        origins.add(frontendUrl);
        origins.addAll(List.of("http://localhost:*", "http://127.0.0.1:*", "https://localhost:*"));
        extraOrigins.stream().filter(o -> !o.isBlank()).forEach(origins::add);
        configuration.setAllowedOriginPatterns(origins);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Confirm-Token"));
        configuration.setExposedHeaders(List.of("Content-Disposition"));
        configuration.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
