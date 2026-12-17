package com.brightforth.wallet.services;

import com.brightforth.wallet.models.Payment;
import com.brightforth.wallet.models.Transaction;
import com.brightforth.wallet.models.enums.Currency;
import com.brightforth.wallet.models.enums.TransactionStatus;
import com.brightforth.wallet.models.enums.TransactionType;
import com.brightforth.wallet.repositories.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Records the Transaction row for a confirmed payment - mirrors
 * DepositTransactionRecorder/DisbursementTransactionRecorder exactly.
 */
@Service
@RequiredArgsConstructor
public class PaymentTransactionRecorder {

    private final TransactionRepository transactionRepository;

    public void record(Payment payment) {
        Transaction tx = new Transaction();
        tx.setUserId(payment.getUserId());
        tx.setWalletId(payment.getWalletId());
        tx.setType(TransactionType.PAYMENT);
        tx.setStatus(TransactionStatus.COMPLETED);
        tx.setAmount(payment.getAmount());
        tx.setCurrency(Currency.USD);
        tx.setDescription("Payment to " + payment.getService()
                + (payment.getDescription() != null && !payment.getDescription().isBlank() ? " - " + payment.getDescription() : ""));
        tx.setReference(payment.getReference());
        transactionRepository.save(tx);
    }
}