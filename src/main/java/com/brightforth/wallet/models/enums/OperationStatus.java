package com.brightforth.wallet.models.enums;

public enum OperationStatus {
    /** Safaricom accepted the request and has not reported the result. */
    PENDING,
    SUCCESS,
    FAILED,
    /** Safaricom gave up waiting. Staff should check the M-Pesa portal. */
    TIMED_OUT
}
