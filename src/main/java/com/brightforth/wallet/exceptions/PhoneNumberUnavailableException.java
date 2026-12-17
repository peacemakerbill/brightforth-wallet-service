package com.brightforth.wallet.exceptions;

public class PhoneNumberUnavailableException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public PhoneNumberUnavailableException(String message) {
        super(message);
    }
}