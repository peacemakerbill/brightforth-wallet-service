package com.brightforth.wallet.models.dto.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * What the auth service tells the wallet about one person, looked up by email. Any name part may be null when the
 * account never set it. Callers treat a null or blank name as "leave that line out", never as an error.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserDetailsDto(
        String id,
        String email,
        String role,
        boolean active,
        boolean verified,
        String firstName,
        String middleName,
        String lastName,
        String fullName
) {
}
