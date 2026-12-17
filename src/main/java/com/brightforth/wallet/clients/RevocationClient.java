package com.brightforth.wallet.clients;

import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/** Ended sessions, one id per line, from the auth service. */
@HttpExchange
public interface RevocationClient {
    @GetExchange(url = "/internal/revocations", accept = "text/plain")
    String revocations();
}
