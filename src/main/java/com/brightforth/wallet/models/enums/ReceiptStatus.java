package com.brightforth.wallet.models.enums;

/** Where a paybill payment stands. */
public enum ReceiptStatus {
    /** Written down, not yet in the ledger. */
    RECEIVED,
    /** In the ledger, held in the suspense account because no wallet matched yet. */
    IN_SUSPENSE,
    /** Credited to a wallet. */
    CREDITED,
    /** Staff asked Safaricom to reverse it. */
    RETURN_REQUESTED,
    /** Sent back to the payer. */
    RETURNED
}
