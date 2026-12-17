package com.brightforth.wallet.clients;

import com.brightforth.wallet.models.dto.client.UserDetailsDto;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

/** The wallet's view of the auth service. A person who is not found is an empty answer, not an error. */
@Component
public class AuthServiceClient {
    private final AuthApi api;

    public AuthServiceClient(@Value("${auth.service.url}") String url, @Value("${internal.api-key}") String key) {
        this.api = HttpClients.internal(AuthApi.class, url, key, Duration.ofSeconds(5));
    }

    public Optional<UserDetailsDto> getUserDetails(String email) {
        try {
            return Optional.ofNullable(api.details(email));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }

    public Map<String, Object> validateEmail(String email) {
        return api.validateEmail(email);
    }

    public List<Map<String, Object>> getUsersByRoles(List<String> roles) {
        return api.byRoles(roles);
    }

    /** The contact card for a user id, or empty when auth does not know the id. */
    public Optional<Map<String, Object>> contact(String userId) {
        try {
            return Optional.ofNullable(api.contact(userId));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }
}
