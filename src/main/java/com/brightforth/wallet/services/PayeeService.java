package com.brightforth.wallet.services;

import com.brightforth.wallet.models.Payee;
import com.brightforth.wallet.repositories.PayeeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The people someone pays often, kept so they do not have to type the details again. */
@Service
@RequiredArgsConstructor
public class PayeeService {

    static final int MOST_PER_PERSON = 25;

    /** What each kind of recipient may carry. Anything else is refused, so nothing unexpected is stored. */
    private static final Map<String, Set<String>> ALLOWED = Map.of(
            "WALLET", Set.of("email"),
            "FLUTTERWAVE", Set.of("currency", "destination", "flutterwaveTransferType", "flutterwaveAccountNumber",
                    "flutterwaveAccountBank", "flutterwaveBeneficiaryName"),
            "NOWPAYMENTS", Set.of("nowPaymentsCurrency", "destination"),
            "MPESA_TILL", Set.of("number", "organizationName"),
            "MPESA_PAYBILL", Set.of("number", "accountReference", "organizationName"));

    private final PayeeRepository payees;

    public record View(String id, String name, String provider, Map<String, String> details, LocalDateTime createdAt) {
    }

    private static View view(Payee p) {
        return new View(p.getId(), p.getName(), p.getProvider(), p.getDetails(), p.getCreatedAt());
    }

    public List<View> list(String userId) {
        return payees.findByUserIdOrderByCreatedAtDesc(userId).stream().map(PayeeService::view).toList();
    }

    public View add(String userId, String name, String provider, Map<String, String> details) {
        String label = name == null ? "" : name.trim();
        if (label.isEmpty() || label.length() > 40) {
            throw new IllegalArgumentException("Give the recipient a name of up to 40 characters.");
        }
        String kind = provider == null ? "" : provider.trim().toUpperCase(Locale.ROOT);
        Set<String> keys = ALLOWED.get(kind);
        if (keys == null) {
            throw new IllegalArgumentException("A recipient is a WALLET, FLUTTERWAVE, NOWPAYMENTS, MPESA_TILL or MPESA_PAYBILL one.");
        }
        Map<String, String> clean = new LinkedHashMap<>();
        if (details != null) {
            for (Map.Entry<String, String> e : details.entrySet()) {
                String value = e.getValue() == null ? "" : e.getValue().trim();
                if (!keys.contains(e.getKey())) {
                    throw new IllegalArgumentException("'" + e.getKey() + "' is not a field of a " + kind + " recipient.");
                }
                if (value.length() > 120) {
                    throw new IllegalArgumentException("'" + e.getKey() + "' is too long.");
                }
                if (!value.isEmpty()) {
                    clean.put(e.getKey(), value);
                }
            }
        }
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("Add the recipient's details.");
        }
        if (kind.startsWith("MPESA_") && !clean.getOrDefault("number", "").matches("\\d{5,7}")) {
            throw new IllegalArgumentException("A till or paybill number has 5 to 7 digits.");
        }
        if ("WALLET".equals(kind) && !clean.getOrDefault("email", "").contains("@")) {
            throw new IllegalArgumentException("A wallet recipient needs the email of their wallet.");
        }
        List<Payee> mine = payees.findByUserIdOrderByCreatedAtDesc(userId);
        if (mine.size() >= MOST_PER_PERSON) {
            throw new IllegalArgumentException("You can keep up to " + MOST_PER_PERSON + " recipients. Remove one first.");
        }
        for (Payee p : mine) {
            if (p.getProvider().equals(kind) && p.getName().equalsIgnoreCase(label)) {
                throw new IllegalArgumentException("You already have a " + kind.toLowerCase(Locale.ROOT) + " recipient called " + label + ".");
            }
        }
        Payee p = new Payee();
        p.setUserId(userId);
        p.setName(label);
        p.setProvider(kind);
        p.setDetails(clean);
        p.setCreatedAt(LocalDateTime.now());
        return view(payees.save(p));
    }

    public void remove(String userId, String id) {
        Payee p = payees.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That recipient was not found."));
        payees.delete(p);
    }
}
