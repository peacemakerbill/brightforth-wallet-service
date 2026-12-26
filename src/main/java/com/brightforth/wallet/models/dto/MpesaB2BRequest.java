package com.brightforth.wallet.models.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class MpesaB2BRequest {

    @NotNull
    @DecimalMin("10.00")
    private BigDecimal amount;

    /** TILL or PAYBILL, chosen by the person paying. It decides the Daraja command and the receiver's identifier type. */
    @NotBlank
    @jakarta.validation.constraints.Pattern(regexp = "(?i)TILL|PAYBILL", message = "kind must be TILL or PAYBILL")
    private String kind;

    /** Receiver's paybill/till shortcode - NOT a phone number. */
    @NotBlank
    private String receiverShortcode;

    private String accountReference;

    private String remarks;

    /** Idempotency key. */
    private String reference;

    /**
     * If true, DisbursementService runs a "B2B Hakikisha" (Query Org Info)
     * check against receiverShortcode before sending any money - if the
     * organization name can't be confirmed, the payment is aborted before
     * Safaricom's B2B endpoint is ever called. Defaults to false so existing
     * callers are unaffected; recommended for anything paying a
     * receiverShortcode that isn't already a trusted, known partner.
     */
    private boolean verifyRecipient = false;

    /**
     * KES or USD - which currency amount above is denominated in.
     * Defaults to KES if omitted, same reasoning as B2PochiRequest.currency
     * - every existing caller has always assumed amount is KES (what
     * Safaricom's B2B API actually pays out in), so the default stays KES
     * rather than silently reinterpreting existing requests. Set to "USD"
     * explicitly to specify the payment in dollars instead - converted to
     * the real KES amount before being sent to Safaricom.
     */
    private String currency;

    public boolean till() {
        return "TILL".equalsIgnoreCase(kind);
    }

    /** BusinessBuyGoods pays a till, BusinessPayBill pays a paybill. */
    public String commandId() {
        return till() ? "BusinessBuyGoods" : "BusinessPayBill";
    }

    /** Safaricom's identifier type of the receiver: 2 for a till, 4 for a paybill. */
    public String identifierType() {
        return till() ? "2" : "4";
    }
}
