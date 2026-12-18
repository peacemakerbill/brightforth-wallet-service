package com.brightforth.wallet.services;

import com.brightforth.wallet.exceptions.WalletNotFoundException;
import com.brightforth.wallet.models.PaymentRequest;
import com.brightforth.wallet.models.dto.TransferRequest;
import com.brightforth.wallet.repositories.PaymentRequestRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Asking for money and paying what was asked. A request is answered by a short code, so it can be sent as a link or
 * read out. Paying is an ordinary wallet transfer, with the code as its reference, so the same request can never be paid
 * twice even if the button is pressed twice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentRequestService {

    static final int MOST_OPEN = 20;
    static final int DAYS_OPEN = 7;
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final PaymentRequestRepository requests;
    private final WalletRepository walletRepository;
    private final TransferService transferService;
    private final MongoTemplate mongo;
    private final LimitService limits;
    private final NotificationService notifications;

    /** What an owner or a payer sees of a request. */
    public record View(String id, String code, String requester, String payer, BigDecimal amount, String note,
                       String status, LocalDateTime createdAt, LocalDateTime expiresAt, LocalDateTime paidAt) {
    }

    /** What anyone holding the code sees: no email address in full. */
    public record Public(String code, String requester, BigDecimal amount, String note, String status,
                         LocalDateTime expiresAt) {
    }

    public record Mine(List<View> sent, List<View> received) {
    }

    static String mask(String email) {
        if (email == null || !email.contains("@")) {
            return "Someone";
        }
        String name = email.substring(0, email.indexOf('@'));
        String domain = email.substring(email.indexOf('@'));
        return (name.length() <= 1 ? name : name.substring(0, 1)) + "***" + domain;
    }

    /** OPEN turns into EXPIRED once its time has passed. Nothing is stored for that, it is read off the date. */
    static String effectiveStatus(PaymentRequest r, LocalDateTime now) {
        if (PaymentRequest.OPEN.equals(r.getStatus()) && r.getExpiresAt() != null && r.getExpiresAt().isBefore(now)) {
            return "EXPIRED";
        }
        return r.getStatus();
    }

    private static View view(PaymentRequest r, boolean showRequesterEmail) {
        return new View(r.getId(), r.getCode(), showRequesterEmail ? r.getRequesterEmail() : mask(r.getRequesterEmail()),
                r.getPayerEmail(), r.getAmount(), r.getNote(), effectiveStatus(r, LocalDateTime.now()),
                r.getCreatedAt(), r.getExpiresAt(), r.getPaidAt());
    }

    private static String newCode() {
        StringBuilder out = new StringBuilder(10);
        for (int i = 0; i < 10; i++) {
            out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return out.toString();
    }

    public View create(String userId, String email, BigDecimal amount, String note, String payerEmail) {
        if (amount == null || amount.compareTo(new BigDecimal("0.50")) < 0 || amount.compareTo(new BigDecimal("100000")) > 0) {
            throw new IllegalArgumentException("Ask for an amount between USD 0.50 and USD 100,000.");
        }
        String reason = note == null ? "" : note.trim();
        if (reason.length() > 140) {
            throw new IllegalArgumentException("Keep the note to 140 characters.");
        }
        String payer = payerEmail == null ? "" : payerEmail.trim().toLowerCase(Locale.ROOT);
        if (!payer.isEmpty() && (!payer.contains("@") || payer.equalsIgnoreCase(email))) {
            throw new IllegalArgumentException("Enter the email of someone else, or leave it empty for anyone to pay.");
        }
        walletRepository.findByUserId(userId)
                .orElseThrow(() -> new WalletNotFoundException("Wallet not found. Please create a wallet first."));
        long open = requests.findByRequesterUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(r -> "OPEN".equals(effectiveStatus(r, LocalDateTime.now()))).count();
        if (open >= MOST_OPEN) {
            throw new IllegalArgumentException("You have " + MOST_OPEN + " requests waiting. Cancel one first.");
        }
        PaymentRequest r = new PaymentRequest();
        r.setCode(newCode());
        r.setRequesterUserId(userId);
        r.setRequesterEmail(email);
        r.setPayerEmail(payer.isEmpty() ? null : payer);
        r.setAmount(amount.setScale(2, java.math.RoundingMode.HALF_UP));
        r.setNote(reason.isEmpty() ? null : reason);
        r.setStatus(PaymentRequest.OPEN);
        r.setCreatedAt(LocalDateTime.now());
        r.setExpiresAt(r.getCreatedAt().plusDays(DAYS_OPEN));
        PaymentRequest saved = requests.save(r);
        if (saved.getPayerEmail() != null) {
            walletRepository.findByAccountNumber(saved.getPayerEmail()).ifPresent(w -> notifications.add(w.getUserId(),
                    "REQUEST", "Payment request", email + " asks you for USD " + saved.getAmount()
                            + (saved.getNote() == null ? "" : " for " + saved.getNote()) + "."));
        }
        return view(saved, true);
    }

    public Mine mine(String userId, String email) {
        List<View> sent = requests.findByRequesterUserIdOrderByCreatedAtDesc(userId).stream().map(r -> view(r, true)).toList();
        List<View> received = requests.findByPayerEmailIgnoreCaseAndStatusOrderByCreatedAtDesc(email, PaymentRequest.OPEN).stream()
                .filter(r -> "OPEN".equals(effectiveStatus(r, LocalDateTime.now())))
                .map(r -> view(r, false)).toList();
        return new Mine(sent, received);
    }

    public Public lookup(String code) {
        PaymentRequest r = find(code);
        return new Public(r.getCode(), mask(r.getRequesterEmail()), r.getAmount(), r.getNote(),
                effectiveStatus(r, LocalDateTime.now()), r.getExpiresAt());
    }

    private PaymentRequest find(String code) {
        String c = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        return requests.findByCode(c)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That request was not found. Check the code."));
    }

    /** Moves a request from one state to another only if it is still in the first one. */
    private boolean move(String id, String from, String to) {
        return mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is(from)),
                new Update().set("status", to), PaymentRequest.class).getModifiedCount() == 1;
    }

    public View pay(String userId, String email, String code) {
        PaymentRequest r = find(code);
        if (r.getRequesterUserId().equals(userId)) {
            throw new IllegalArgumentException("This is your own request. Share the code with the person who should pay.");
        }
        if (r.getPayerEmail() != null && !r.getPayerEmail().equalsIgnoreCase(email)) {
            throw new IllegalArgumentException("This request was made for someone else.");
        }
        String state = effectiveStatus(r, LocalDateTime.now());
        if ("EXPIRED".equals(state)) {
            throw new IllegalStateException("This request has expired. Ask them to send a new one.");
        }
        // Checked before the request is claimed, so a refusal leaves it open for another try.
        limits.check(email, "TRANSFER", "WALLET", r.getAmount(), "USD");
        if (!move(r.getId(), PaymentRequest.OPEN, PaymentRequest.PAYING)) {
            throw new IllegalStateException("This request is not open any more (" + state.toLowerCase(Locale.ROOT) + ").");
        }
        try {
            TransferRequest transfer = new TransferRequest();
            transfer.setAmount(r.getAmount());
            transfer.setRecipientAccountNumber(r.getRequesterEmail());
            transfer.setDescription(r.getNote() == null ? "Payment request " + r.getCode() : r.getNote());
            transfer.setReference("REQ-" + r.getCode());
            transferService.transfer(userId, transfer);
        } catch (RuntimeException e) {
            move(r.getId(), PaymentRequest.PAYING, PaymentRequest.OPEN);
            throw e;
        }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(r.getId())),
                new Update().set("status", PaymentRequest.PAID).set("paidAt", LocalDateTime.now()).set("paidByEmail", email),
                PaymentRequest.class);
        log.info("Payment request {} paid by userId={}", r.getCode(), userId);
        return view(find(r.getCode()), false);
    }

    /** The person asked to pay says no. */
    public View decline(String email, String id) {
        PaymentRequest r = requests.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That request was not found."));
        if (r.getPayerEmail() == null || !r.getPayerEmail().equalsIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That request was not found.");
        }
        if (!move(r.getId(), PaymentRequest.OPEN, PaymentRequest.DECLINED)) {
            throw new IllegalStateException("This request is not open any more.");
        }
        notifications.add(r.getRequesterUserId(), "REQUEST", "Request declined",
                email + " declined your request for USD " + r.getAmount() + ".");
        return view(requests.findById(id).orElse(r), false);
    }

    /** The asker takes the request back. */
    public View cancel(String userId, String id) {
        PaymentRequest r = requests.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That request was not found."));
        if (!r.getRequesterUserId().equals(userId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That request was not found.");
        }
        if (!move(r.getId(), PaymentRequest.OPEN, PaymentRequest.CANCELLED)) {
            throw new IllegalStateException("This request is not open any more.");
        }
        return view(requests.findById(id).orElse(r), true);
    }
}
