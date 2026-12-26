package com.brightforth.wallet.services;

import com.brightforth.wallet.models.dto.PullTransactionRecord;
import com.brightforth.wallet.models.dto.PullTransactionResponse;
import com.brightforth.wallet.models.Deposit;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.enums.Currency;
import com.brightforth.wallet.models.enums.DepositStatus;
import com.brightforth.wallet.repositories.DepositRepository;
import com.brightforth.wallet.repositories.TransactionRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import com.brightforth.wallet.config.MpesaConfig;
import com.brightforth.wallet.models.UnmatchedPayment;
import com.brightforth.wallet.repositories.UnmatchedPaymentRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/**
 * Pull Transactions: asks Safaricom for every payment made to the paybill or till in the last 48 hours, credits the ones
 * the wallet never heard about, and keeps the ones that belong to no wallet for staff to look at.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PullTransactionService {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final long KEPT_HOURS = 48;
    private static final int MAX_PAGES = 50;
    private static final long CALLBACK_GAP_MS = 60_000;

    /** The account reference on this service's own M-Pesa prompts, which are settled by the prompt's own checks. */
    private static final String PROMPT_REFERENCE = "brightforth";

    private final MpesaService mpesaService;
    private final MpesaConfig config;
    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;
    private final DepositRepository depositRepository;
    private final UnmatchedPaymentRepository unmatchedPayments;
    private final DepositTransactionRecorder depositTransactionRecorder;
    private final ExchangeRateService exchangeRateService;
    private final EmailService emailService;
    private final UserNameResolver userNameResolver;

    private volatile long lastCallbackQuery;

    public PullTransactionResponse register() {
        return mpesaService.registerPullTransactions();
    }

    /** True when the settings Pull Transactions needs are filled in, so the background run does not ask for nothing. */
    public boolean configured() {
        return filled(config.getConsumerKey()) && filled(config.getConsumerSecret())
                && filled(config.getPullTransactions().getNominatedNumber());
    }

    public Page<UnmatchedPayment> unmatched(Pageable pageable) {
        return unmatchedPayments.findAllByOrderByFirstSeenAtDesc(pageable);
    }

    /** Reads every page from the given offset. Safaricom keeps 48 hours, so an older start is moved up to that. */
    public PullTransactionResponse queryAndReconcile(LocalDateTime startDate, LocalDateTime endDate, int offsetValue) {
        LocalDateTime oldest = LocalDateTime.now(NAIROBI).minusHours(KEPT_HOURS);
        LocalDateTime start = startDate.isBefore(oldest) ? oldest : startDate;
        if (!endDate.isAfter(start)) {
            return new PullTransactionResponse(false, "Safaricom only keeps the last 48 hours. Choose a later period.",
                    null, null, List.of(), 0, 0, 0);
        }

        List<PullTransactionRecord> all = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        PullTransactionResponse last = null;
        int offset = Math.max(offsetValue, 0);
        int recovered = 0, duplicates = 0, unmatched = 0;

        for (int page = 0; page < MAX_PAGES; page++) {
            PullTransactionResponse result = mpesaService.queryPullTransactions(start, endDate, offset);
            if (!result.isSuccess()) {
                if (page == 0) {
                    return result;
                }
                log.warn("Pull Transactions stopped after {} page(s): {}", page, result.getMessage());
                break;
            }
            last = result;
            List<PullTransactionRecord> records = result.getTransactions() != null ? result.getTransactions() : List.of();
            int fresh = 0;
            for (PullTransactionRecord record : records) {
                String txId = record.getTransactionId();
                if (!filled(txId) || !seen.add(txId)) {
                    continue;
                }
                fresh++;
                all.add(record);
                try {
                    switch (reconcile(record)) {
                        case CREDITED -> recovered++;
                        case ALREADY_HERE -> duplicates++;
                        case NO_WALLET -> unmatched++;
                        case NOT_A_PAYMENT -> {
                        }
                    }
                } catch (RuntimeException e) {
                    log.error("Pull Transactions could not reconcile transactionId={}", txId, e);
                }
            }
            if (fresh == 0) {
                break;
            }
            offset += records.size();
        }

        PullTransactionResponse out = new PullTransactionResponse(true, last == null ? "Nothing to read" : last.getMessage(),
                last == null ? null : last.getResponseRefId(), null, all, recovered, duplicates, unmatched);
        if (recovered + unmatched > 0) {
            log.info("Pull Transactions: recovered={} duplicates={} unmatched={}", recovered, duplicates, unmatched);
        }
        return out;
    }

    /** The whole of what Safaricom still keeps, or fewer days when MPESA_PULL_DAYS says so. */
    public PullTransactionResponse queryAndReconcileDefault() {
        LocalDateTime end = LocalDateTime.now(NAIROBI);
        int days = Math.max(1, Math.min(config.getPullTransactions().getPullDays(), 2));
        return queryAndReconcile(end.minusDays(days), end, 0);
    }

    /**
     * Anyone who knows the address could post a made-up payment here, so what arrives is never credited. It is only a
     * nudge to ask Safaricom for the list, at most once a minute.
     */
    public void handleCallback(String rawPayload) {
        log.info("Pull Transactions callback received: {} characters", rawPayload == null ? 0 : rawPayload.length());
        long now = System.currentTimeMillis();
        if (now - lastCallbackQuery < CALLBACK_GAP_MS || !configured()) {
            return;
        }
        lastCallbackQuery = now;
        queryAndReconcileDefault();
    }

    // Helpers

    private enum Result { CREDITED, ALREADY_HERE, NO_WALLET, NOT_A_PAYMENT }

    private Result reconcile(PullTransactionRecord record) {
        String txId = record.getTransactionId();
        synchronized (MpesaCreditLock.LOCK) {
            if (transactionRepository.existsByProviderReference(txId)
                    || depositRepository.findByProviderReference(txId).isPresent()) {
                unmatchedPayments.deleteById(txId);
                return Result.ALREADY_HERE;
            }
            String reference = record.getBillReference() == null ? "" : record.getBillReference().trim();
            if (!isCustomerPaymentType(record.getTransactionType()) || PROMPT_REFERENCE.equalsIgnoreCase(reference)) {
                return Result.NOT_A_PAYMENT;
            }
            Wallet wallet = walletFor(reference);
            if (wallet == null) {
                keepUnmatched(record);
                return Result.NO_WALLET;
            }
            creditRecoveredTransaction(wallet, record);
            unmatchedPayments.deleteById(txId);
            return Result.CREDITED;
        }
    }

    /** Paybill payments made by hand carry the owner's phone number as the account number. An email is accepted too. */
    private Wallet walletFor(String reference) {
        if (reference.isEmpty()) {
            return null;
        }
        if (reference.contains("@")) {
            return walletRepository.findByAccountNumber(reference.toLowerCase()).orElse(null);
        }
        String phone = mpesaService.normalizePhone(reference);
        return phone.length() < 12 ? null : walletRepository.findByMpesaPhoneNumber(phone).orElse(null);
    }

    private void keepUnmatched(PullTransactionRecord record) {
        if (unmatchedPayments.existsById(record.getTransactionId())) {
            return;
        }
        UnmatchedPayment payment = new UnmatchedPayment();
        payment.setTransactionId(record.getTransactionId());
        payment.setMsisdn(record.getMsisdn());
        payment.setBillReference(record.getBillReference());
        payment.setAmount(record.getAmount());
        payment.setTransactionType(record.getTransactionType());
        payment.setPaidAt(record.getTrxDate());
        payment.setFirstSeenAt(LocalDateTime.now());
        unmatchedPayments.save(payment);
        log.warn("Pull Transactions: transactionId={} belongs to no wallet and was NOT credited", record.getTransactionId());
    }

    private static boolean filled(String value) {
        return value != null && !value.isBlank();
    }

    private boolean isCustomerPaymentType(String transactionType) {
        if (transactionType == null) return false;
        String t = transactionType.toLowerCase();
        return t.contains("pay-bill-debit") || t.contains("buy-goods-debit") || t.contains("c2b");
    }

    private void creditRecoveredTransaction(Wallet wallet, PullTransactionRecord record) {
        BigDecimal kesAmount = new BigDecimal(record.getAmount());

        BigDecimal rate = exchangeRateService.getRate("KES", "USD");
        BigDecimal usdAmount = kesAmount.multiply(rate).setScale(2, RoundingMode.HALF_UP);

        wallet.setBalance(wallet.getBalance().add(usdAmount));
        walletRepository.save(wallet);

        String recipientName = userNameResolver.resolveNameSafely(wallet.getAccountNumber());

        Deposit deposit = new Deposit();
        deposit.setUserId(wallet.getUserId());
        deposit.setWalletId(wallet.getId());
        deposit.setAmount(usdAmount);
        deposit.setCurrency(Currency.USD);
        deposit.setPriceAmount(kesAmount);
        deposit.setPriceCurrency("kes");
        deposit.setProvider("MPESA");
        deposit.setChannel("MPESA_C2B_PULL_RECOVERY");
        deposit.setSource(record.getMsisdn());
        deposit.setRecipientName(recipientName);
        deposit.setStatus(DepositStatus.SUCCESS);
        deposit.setReference(record.getTransactionId());
        deposit.setProviderReference(record.getTransactionId());
        depositRepository.save(deposit);

        depositTransactionRecorder.record(wallet.getUserId(), wallet.getId(), usdAmount, deposit,
                record.getTransactionId());

        String exchangeRateInfo = "1 KES = " + rate.toPlainString() + " USD";
        emailService.sendDepositConfirmation(wallet.getAccountNumber(), usdAmount.toPlainString(),
                deposit.getCurrency().name(), deposit.getReference(), wallet.getBalance().toPlainString(),
                new EmailService.DepositDetails("M-Pesa", exchangeRateInfo, record.getMsisdn(),
                        null, record.getTransactionId(), recipientName, wallet.getAccountNumber(), wallet.getId()));

        log.info("Pull Transactions recovery credited: transactionId={} wallet={} kesAmount={} usdAmount={} rate={}",
                record.getTransactionId(), wallet.getId(), kesAmount, usdAmount, rate);
    }
}
