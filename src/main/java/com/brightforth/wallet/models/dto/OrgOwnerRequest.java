package com.brightforth.wallet.models.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** A till or paybill number whose registered business name the person wants to see before using it. */
@Data
public class OrgOwnerRequest {

    /** TILL for a Lipa na M-Pesa till (buy goods), PAYBILL for a paybill. */
    @NotBlank
    private String kind;

    /** The till or paybill number. Spaces are ignored. */
    @NotBlank
    private String number;
}
