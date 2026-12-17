package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.services.UserNameResolver;
import com.brightforth.wallet.repositories.WalletRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The wallets that can receive paybill payments, listed for the C2B Hakikisha service. */
@RestController
public class InternalAccountsController {
    private final WalletRepository wallets;
    private final UserNameResolver names;

    public InternalAccountsController(WalletRepository wallets, UserNameResolver names) {
        this.wallets = wallets;
        this.names = names;
    }

    /**
     * A wallet is listed under the M-Pesa number its owner attached, because that number is what a customer types as the
     * account number. A frozen wallet is listed as frozen so the name lookup refuses it and Safaricom never takes the payment.
     */
    @GetMapping("/internal/accounts")
    public Map<String, Object> accounts(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "200") int size) {
        int s = Math.max(1, Math.min(size, 500));
        Page<Wallet> found = wallets.findByMpesaPhoneNumberNotNull(PageRequest.of(Math.max(page, 0), s, Sort.by("id")));
        List<Map<String, Object>> rows = found.getContent().stream().<Map<String, Object>>map(w -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", w.getUserId());
            m.put("accountNumber", w.getMpesaPhoneNumber());
            m.put("fullName", names.resolveNameSafely(w.getAccountNumber()));
            m.put("frozen", w.isFrozen());
            return m;
        }).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("content", rows);
        out.put("page", found.getNumber());
        out.put("totalPages", found.getTotalPages());
        return out;
    }
}
