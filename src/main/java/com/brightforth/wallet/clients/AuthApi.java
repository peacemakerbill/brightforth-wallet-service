package com.brightforth.wallet.clients;

import com.brightforth.wallet.models.dto.client.UserDetailsDto;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/** The auth service's internal endpoints. Every call carries the shared service key. */
@HttpExchange("/internal/users")
public interface AuthApi {
    /** Who owns an account: {@code id, name, email, phone, phoneVerified, status}. */
    @GetExchange("/{id}/contact")
    Map<String, Object> contact(@PathVariable String id);

    /** Name parts and state of the person with this email. Answers 404 when there is none. */
    @GetExchange("/{email}/details")
    UserDetailsDto details(@PathVariable String email);

    /** Whether the email belongs to an active, verified, live account: {@code valid, reason}. */
    @GetExchange("/validate-email/{email}")
    Map<String, Object> validateEmail(@PathVariable String email);

    /** Everyone holding one of the roles, as {@code id, email, role}. */
    @GetExchange("/by-roles")
    List<Map<String, Object>> byRoles(@RequestParam List<String> roles);
}
