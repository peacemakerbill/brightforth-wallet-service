package com.brightforth.wallet.models.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** What B2B Hakikisha found for a till or paybill number. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrgOwnerResponse {
    private boolean found;
    private String kind;
    private String number;

    /** The business name M-Pesa has for the number. Null when none was found. */
    private String organizationName;
    private String message;
}
