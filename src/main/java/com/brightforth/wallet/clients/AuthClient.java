package com.brightforth.wallet.clients;

import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/** The auth service's internal endpoints. */
@HttpExchange
public interface AuthClient {
    /** Name, phone and status of a user: {@code id, name, phone, phoneVerified, status}. */
    @GetExchange(url = "/internal/users/{id}/contact")
    Map<String, Object> contact(@PathVariable("id") String id);
}
