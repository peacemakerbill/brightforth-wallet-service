package com.brightforth.wallet.models.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.math.BigDecimal;

/** A person paying a till or a paybill out of their own wallet. The business name is always checked first. */
@Data
public class B2BWithdrawalRequest {

    @NotNull
    @Positive
    private BigDecimal amount;

    /** KES or USD. Defaults to the wallet's preferred currency, then USD. */
    private String currency;

    /** TILL or PAYBILL. */
    @NotBlank
    private String kind;

    /** The till or paybill number. */
    @NotBlank
    private String number;

    /** The account number to pay into. Needed for a paybill, ignored for a till. */
    private String accountReference;

    private String remarks;

    /** Optional idempotency key. Generated when missing. */
    private String reference;
}
