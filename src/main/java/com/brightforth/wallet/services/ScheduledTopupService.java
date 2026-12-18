package com.brightforth.wallet.services;

import com.brightforth.wallet.exceptions.WalletNotFoundException;
import com.brightforth.wallet.models.ScheduledTopup;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.dto.DepositRequest;
import com.brightforth.wallet.models.dto.PaymentResponse;
import com.brightforth.wallet.repositories.ScheduledTopupRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

/**
 * Top-ups that repeat by themselves. Each one charges the person's saved default card, the same way a one-tap deposit
 * does. A card that needs the person to approve it (3D Secure) cannot be charged while they are away, so that run counts
 * as a failure. After three failures in a row the schedule pauses itself so a broken card is not tried for ever.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduledTopupService {

    static final int MOST_PER_PERSON = 5;
    static final int PAUSE_AFTER_FAILURES = 3;
    static final BigDecimal LEAST = new BigDecimal("1");
    static final BigDecimal MOST = new BigDecimal("500");

    private final ScheduledTopupRepository topups;
    private final WalletRepository walletRepository;
    private final StripeDepositService stripeDepositService;
    private final ProviderAvailabilityService availability;
    private final MongoTemplate mongo;
    private final NotificationService notifications;

    public record View(String id, BigDecimal amount, String frequency, LocalDateTime nextRunAt, LocalDateTime lastRunAt,
                       String lastResult, String lastError, int failures, boolean active) {
    }

    private static View view(ScheduledTopup t) {
        return new View(t.getId(), t.getAmount(), t.getFrequency(), t.getNextRunAt(), t.getLastRunAt(), t.getLastResult(),
                t.getLastError(), t.getFailures(), t.isActive());
    }

    /** The first moment after {@code now} that is a whole number of periods after {@code from}. */
    static LocalDateTime nextAfter(LocalDateTime from, LocalDateTime now, String frequency) {
        LocalDateTime next = step(from, frequency);
        int guard = 0;
        while (!next.isAfter(now) && guard++ < 1000) {
            next = step(next, frequency);
        }
        return next;
    }

    private static LocalDateTime step(LocalDateTime at, String frequency) {
        return "WEEKLY".equals(frequency) ? at.plusWeeks(1) : at.plusMonths(1);
    }

    public List<View> list(String userId) {
        return topups.findByUserIdOrderByCreatedAtDesc(userId).stream().map(ScheduledTopupService::view).toList();
    }

    public View create(String userId, String email, BigDecimal amount, String frequency) {
        String every = frequency == null ? "" : frequency.trim().toUpperCase(Locale.ROOT);
        if (!"WEEKLY".equals(every) && !"MONTHLY".equals(every)) {
            throw new IllegalArgumentException("Choose WEEKLY or MONTHLY.");
        }
        if (amount == null || amount.compareTo(LEAST) < 0 || amount.compareTo(MOST) > 0) {
            throw new IllegalArgumentException("A scheduled top-up is between USD " + LEAST.toPlainString() + " and USD "
                    + MOST.toPlainString() + ".");
        }
        Wallet wallet = walletRepository.findByUserId(userId)
                .orElseThrow(() -> new WalletNotFoundException("Wallet not found. Please create a wallet first."));
        if (wallet.getStripeDefaultPaymentMethodId() == null) {
            throw new IllegalArgumentException("Save a card first. Scheduled top-ups charge your default card.");
        }
        if (topups.findByUserIdOrderByCreatedAtDesc(userId).size() >= MOST_PER_PERSON) {
            throw new IllegalArgumentException("You can keep up to " + MOST_PER_PERSON + " scheduled top-ups. Remove one first.");
        }
        ScheduledTopup t = new ScheduledTopup();
        t.setUserId(userId);
        t.setEmail(email);
        t.setAmount(amount.setScale(2, java.math.RoundingMode.HALF_UP));
        t.setFrequency(every);
        t.setCreatedAt(LocalDateTime.now());
        // The first charge is a day away, so there is time to change your mind.
        t.setNextRunAt(t.getCreatedAt().plusDays(1));
        t.setActive(true);
        return view(topups.save(t));
    }

    public View setActive(String userId, String id, boolean active) {
        ScheduledTopup t = topups.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That top-up was not found."));
        t.setActive(active);
        if (active) {
            t.setFailures(0);
            if (!t.getNextRunAt().isAfter(LocalDateTime.now())) {
                t.setNextRunAt(nextAfter(t.getNextRunAt(), LocalDateTime.now(), t.getFrequency()));
            }
        }
        return view(topups.save(t));
    }

    public void remove(String userId, String id) {
        ScheduledTopup t = topups.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That top-up was not found."));
        topups.delete(t);
    }

    @Scheduled(initialDelay = 3 * 60 * 1000, fixedDelay = 15 * 60 * 1000)
    public void runDue() {
        for (ScheduledTopup due : topups.findByActiveTrueAndNextRunAtBefore(LocalDateTime.now())) {
            try {
                runOne(due, LocalDateTime.now());
            } catch (RuntimeException e) {
                log.warn("Scheduled top-up {} could not be processed: {}", due.getId(), e.getMessage());
            }
        }
    }

    /**
     * Charges one due top-up. The next date is moved on first, in a single conditional update, so two servers or two
     * overlapping runs can never both charge the same one.
     */
    void runOne(ScheduledTopup due, LocalDateTime now) {
        if (!availability.current().depositsOpen()) {
            // Switched off for everyone. Wait with the date unchanged, and do not count it against the person.
            return;
        }
        LocalDateTime next = nextAfter(due.getNextRunAt(), now, due.getFrequency());
        long claimed = mongo.updateFirst(
                Query.query(Criteria.where("_id").is(due.getId()).and("active").is(true).and("nextRunAt").is(due.getNextRunAt())),
                new Update().set("nextRunAt", next), ScheduledTopup.class).getModifiedCount();
        if (claimed != 1) {
            return;
        }
        String error = charge(due);
        Update outcome = new Update().set("lastRunAt", now);
        String title;
        String text;
        if (error == null) {
            outcome.set("lastResult", "OK").set("lastError", null).set("failures", 0);
            title = "Top-up added";
            text = "USD " + due.getAmount() + " was added from your card.";
        } else {
            int failures = due.getFailures() + 1;
            outcome.set("lastResult", "FAILED").set("lastError", error).set("failures", failures);
            title = "Top-up failed";
            text = "USD " + due.getAmount() + " could not be added. " + error;
            if (failures >= PAUSE_AFTER_FAILURES) {
                outcome.set("active", false);
                title = "Top-up paused";
                text = text + " It has failed " + failures + " times in a row, so it is paused until you resume it.";
                log.warn("Scheduled top-up {} paused after {} failures: {}", due.getId(), failures, error);
            }
        }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(due.getId())), outcome, ScheduledTopup.class);
        notifications.add(due.getUserId(), "TOPUP", title, text);
    }

    /** Null when the money arrived, otherwise what went wrong in words a person can read. */
    private String charge(ScheduledTopup due) {
        Wallet wallet = walletRepository.findByUserId(due.getUserId()).orElse(null);
        if (wallet == null) {
            return "The wallet no longer exists.";
        }
        if (wallet.isFrozen()) {
            return "The wallet is frozen.";
        }
        if (wallet.getStripeDefaultPaymentMethodId() == null) {
            return "No card is saved. Add a card and resume this top-up.";
        }
        DepositRequest request = new DepositRequest();
        request.setProvider("STRIPE");
        request.setAmount(due.getAmount());
        request.setCurrency("USD");
        String key = "TOPUP-" + due.getId() + "-" + due.getNextRunAt().toEpochSecond(ZoneOffset.UTC);
        try {
            PaymentResponse response = stripeDepositService.initiateStripeDeposit(due.getUserId(), due.getEmail(), request,
                    wallet, key);
            if (response.isSuccess() && response.getMessage() != null && response.getMessage().startsWith("Deposit successful")) {
                return null;
            }
            return "The card needs you to approve the payment. Open the app and add money by hand once.";
        } catch (RuntimeException e) {
            String why = e.getMessage() == null ? "The card was declined." : e.getMessage();
            return why.length() > 200 ? why.substring(0, 200) : why;
        }
    }
}
