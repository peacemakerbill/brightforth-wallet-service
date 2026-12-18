package com.brightforth.wallet.services;

import com.brightforth.wallet.models.Disbursement;
import com.brightforth.wallet.models.enums.DisbursementStatus;
import com.brightforth.wallet.repositories.DisbursementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Money a wallet has already promised to withdrawals that a provider has not confirmed yet.
 *
 * A withdrawal debits the wallet only when the provider confirms it, so while one is waiting the balance still shows the
 * full amount. Without this, two requests made one after the other could both pass the balance check and both be paid.
 * Every new withdrawal or transfer is checked against the balance minus what is already waiting.
 */
@Component
@RequiredArgsConstructor
public class PendingWithdrawals {

    private final DisbursementRepository disbursementRepository;

    /** What the wallet's withdrawals that are still waiting will take from it, in USD. */
    public BigDecimal reservedUsd(String walletId) {
        BigDecimal total = BigDecimal.ZERO;
        for (Disbursement d : disbursementRepository.findByWalletIdAndStatus(walletId, DisbursementStatus.PENDING)) {
            if (d.getTotalDebitedUsd() != null) {
                total = total.add(d.getTotalDebitedUsd());
            }
        }
        return total;
    }

    /** The sentence shown when the balance would be enough, but not once the waiting withdrawals are counted. */
    public static String shortage(BigDecimal balance, BigDecimal reserved, BigDecimal needed) {
        BigDecimal free = balance.subtract(reserved).max(BigDecimal.ZERO);
        return "Insufficient funds. USD " + reserved.setScale(2, RoundingMode.HALF_UP).toPlainString()
                + " of your balance is held for withdrawals that are still being confirmed, so USD "
                + free.setScale(2, RoundingMode.HALF_UP).toPlainString() + " is free and this needs USD "
                + needed.setScale(2, RoundingMode.HALF_UP).toPlainString() + ". Wait for them to finish, then try again.";
    }
}
