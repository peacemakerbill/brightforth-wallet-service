package com.brightforth.wallet.services;

import com.brightforth.wallet.exceptions.WalletNotFoundException;
import com.brightforth.wallet.models.AdjustmentRequest;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.dto.ManualAdjustmentRequest;
import com.brightforth.wallet.models.dto.PaymentResponse;
import com.brightforth.wallet.repositories.AdjustmentRequestRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Two people for every balance change above the direct limit. One staff member asks for a credit or a debit, with a reason.
 * A different one reads it and approves or rejects it. Only an approval changes the balance, through the same code the direct
 * credit and debit use, so the manual adjustment record names both people. Small amounts, up to the direct limit, can still
 * be done by one person straight away, so a correction of a few cents does not need a meeting.
 */
@Slf4j
@Service
public class AdjustmentApprovalService {

    static final BigDecimal MOST = new BigDecimal("100000");
    static final BigDecimal LEAST = new BigDecimal("0.01");

    private final AdjustmentRequestRepository requests;
    private final WalletRepository wallets;
    private final AdminWalletService adminWalletService;
    private final MongoTemplate mongo;
    private final NotificationService notifications;
    private final BigDecimal directLimitUsd;

    public AdjustmentApprovalService(AdjustmentRequestRepository requests, WalletRepository wallets,
                                     AdminWalletService adminWalletService, MongoTemplate mongo,
                                     NotificationService notifications,
                                     @Value("${wallet.adjustments.direct-limit-usd:100}") BigDecimal directLimitUsd) {
        this.requests = requests;
        this.wallets = wallets;
        this.adminWalletService = adminWalletService;
        this.mongo = mongo;
        this.notifications = notifications;
        this.directLimitUsd = directLimitUsd;
    }

    public record View(String id, String accountNumber, String type, BigDecimal amount, String reason, String status,
                       String requestedBy, LocalDateTime createdAt, String decidedBy, LocalDateTime decidedAt,
                       String decisionNote) {
    }

    private static View view(AdjustmentRequest r) {
        return new View(r.getId(), r.getAccountNumber(), r.getType(), r.getAmount(), r.getReason(), r.getStatus(),
                r.getRequestedBy(), r.getCreatedAt(), r.getDecidedBy(), r.getDecidedAt(), r.getDecisionNote());
    }

    /** The direct credit and debit routes call this first. A bigger amount has to go through a request. */
    public void requireDirectAllowed(BigDecimal amount) {
        if (amount != null && amount.compareTo(directLimitUsd) > 0) {
            throw new IllegalStateException("Changing a balance by more than USD " + directLimitUsd.setScale(2, RoundingMode.HALF_UP)
                    + " needs a second person. Create an adjustment request and ask another staff member to approve it.");
        }
    }

    public View create(String staff, String accountEmail, String type, BigDecimal amount, String reason) {
        String kind = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        if (!kind.equals("CREDIT") && !kind.equals("DEBIT")) {
            throw new IllegalArgumentException("The type must be CREDIT or DEBIT.");
        }
        if (amount == null || amount.compareTo(LEAST) < 0 || amount.compareTo(MOST) > 0) {
            throw new IllegalArgumentException("The amount must be between USD 0.01 and USD 100,000.");
        }
        String why = reason == null ? "" : reason.trim();
        if (why.length() < 10 || why.length() > 300) {
            throw new IllegalArgumentException("Give a reason of 10 to 300 characters. The approver reads it before deciding.");
        }
        String email = accountEmail == null ? "" : accountEmail.trim();
        Wallet wallet = wallets.findByAccountNumber(email)
                .orElseThrow(() -> new WalletNotFoundException("No wallet belongs to " + email + "."));
        AdjustmentRequest r = new AdjustmentRequest();
        r.setUserId(wallet.getUserId());
        r.setAccountNumber(wallet.getAccountNumber());
        r.setType(kind);
        r.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
        r.setReason(why);
        r.setStatus(AdjustmentRequest.PENDING);
        r.setRequestedBy(staff);
        r.setCreatedAt(LocalDateTime.now());
        log.info("Adjustment requested by {}: {} {} on {}", staff, kind, r.getAmount(), wallet.getAccountNumber());
        return view(requests.save(r));
    }

    /** Waiting requests by default, or the most recent ones when {@code status} is ALL. */
    public List<View> list(String status) {
        String s = status == null || status.isBlank() ? AdjustmentRequest.PENDING : status.trim().toUpperCase(Locale.ROOT);
        List<AdjustmentRequest> rows = s.equals("ALL") ? requests.findTop100ByOrderByCreatedAtDesc()
                : requests.findTop100ByStatusOrderByCreatedAtDesc(s);
        return rows.stream().map(AdjustmentApprovalService::view).toList();
    }

    private AdjustmentRequest find(String id) {
        return requests.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That adjustment request was not found."));
    }

    private boolean move(String id, String from, Update update) {
        return mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is(from)), update,
                AdjustmentRequest.class).getModifiedCount() == 1;
    }

    public View approve(String checker, String id) {
        AdjustmentRequest r = find(id);
        if (r.getRequestedBy().equalsIgnoreCase(checker)) {
            throw new IllegalStateException("A different staff member has to approve this. You asked for it yourself.");
        }
        if (!move(id, AdjustmentRequest.PENDING, new Update().set("status", AdjustmentRequest.APPLYING))) {
            throw new IllegalStateException("This request is not waiting any more (" + find(id).getStatus().toLowerCase(Locale.ROOT) + ").");
        }
        ManualAdjustmentRequest body = new ManualAdjustmentRequest();
        body.setAmount(r.getAmount());
        body.setReason(r.getReason() + " (request " + id + ")");
        String doneBy = r.getRequestedBy() + " asked, " + checker + " approved";
        try {
            PaymentResponse result = "CREDIT".equals(r.getType())
                    ? adminWalletService.creditWallet(r.getUserId(), body, doneBy)
                    : adminWalletService.debitWallet(r.getUserId(), body, doneBy);
            LocalDateTime now = LocalDateTime.now();
            move(id, AdjustmentRequest.APPLYING, new Update().set("status", AdjustmentRequest.APPLIED).set("decidedBy", checker)
                    .set("decidedAt", now).set("appliedReference", result == null ? null : result.getTransactionId()));
            notifications.add(r.getUserId(), "CREDIT".equals(r.getType()) ? "MONEY_IN" : "MONEY_OUT", "Balance adjusted",
                    "Your balance was " + ("CREDIT".equals(r.getType()) ? "increased" : "reduced") + " by USD " + r.getAmount()
                            + " by Brightforth staff. Reason: " + r.getReason());
            log.info("Adjustment {} applied: {} {} on {} by {}", id, r.getType(), r.getAmount(), r.getAccountNumber(), doneBy);
        } catch (RuntimeException e) {
            String why = e.getMessage() == null ? "It could not be applied." : e.getMessage();
            move(id, AdjustmentRequest.APPLYING, new Update().set("status", AdjustmentRequest.FAILED).set("decidedBy", checker)
                    .set("decidedAt", LocalDateTime.now()).set("decisionNote", why));
            throw new IllegalStateException("It could not be applied, and nothing changed: " + why);
        }
        return view(find(id));
    }

    /** Anyone on the staff may reject, and the person who asked may withdraw their own. */
    public View reject(String staff, String id, String note) {
        find(id);
        String why = note == null ? "" : note.trim();
        if (why.isEmpty()) {
            throw new IllegalArgumentException("Say why it is rejected.");
        }
        if (!move(id, AdjustmentRequest.PENDING, new Update().set("status", AdjustmentRequest.REJECTED).set("decidedBy", staff)
                .set("decidedAt", LocalDateTime.now()).set("decisionNote", why.length() > 300 ? why.substring(0, 300) : why))) {
            throw new IllegalStateException("This request is not waiting any more.");
        }
        return view(find(id));
    }
}
