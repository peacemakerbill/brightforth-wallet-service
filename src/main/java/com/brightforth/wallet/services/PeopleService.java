package com.brightforth.wallet.services;

import com.brightforth.wallet.repositories.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Tells the app which people it found can receive money, without handing out their emails. A person is sent money by their
 * id, so the email only ever appears with its middle hidden.
 */
@Service
@RequiredArgsConstructor
public class PeopleService {

    static final int MOST_AT_ONCE = 30;

    private final WalletRepository wallets;

    public record Entry(String userId, boolean hasWallet, boolean frozen, String email) {
    }

    public List<Entry> resolve(String callerUserId, List<String> userIds) {
        List<Entry> out = new ArrayList<>();
        for (String id : userIds.stream().distinct().limit(MOST_AT_ONCE).toList()) {
            if (id.equals(callerUserId)) {
                continue;
            }
            out.add(wallets.findByUserId(id)
                    .map(w -> new Entry(id, true, w.isFrozen(), mask(w.getAccountNumber())))
                    .orElseGet(() -> new Entry(id, false, false, null)));
        }
        return out;
    }

    /** jane.doe@example.com becomes j***@example.com. */
    static String mask(String email) {
        if (email == null || !email.contains("@")) {
            return null;
        }
        int at = email.indexOf('@');
        return email.substring(0, Math.min(1, at)) + "***" + email.substring(at);
    }
}
