package com.brightforth.wallet.services;

/** One M-Pesa payment can arrive from several places at once, so they take turns before crediting it. */
final class MpesaCreditLock {

    static final Object LOCK = new Object();

    private MpesaCreditLock() {
    }
}
