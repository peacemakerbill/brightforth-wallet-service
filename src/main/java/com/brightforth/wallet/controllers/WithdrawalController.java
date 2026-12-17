package com.brightforth.wallet.controllers;

import com.brightforth.wallet.config.JwtKeys;
import com.brightforth.wallet.models.Withdrawal;
import com.brightforth.wallet.services.Withdrawals;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.security.Principal;
import java.security.PublicKey;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * A withdrawal holds the money at once. With automatic payouts on, Safaricom pays it and reports back. Otherwise staff pay it
 * on M-Pesa and record the receipt.
 */
@RestController
public class WithdrawalController {
    public record NewWithdrawal(@Pattern(regexp = "254[17]\\d{8}", message = "must look like 2547XXXXXXXX") String phone,
                                @Min(100) long amount) {}
    public record Paid(@NotBlank String receipt) {}

    private final Withdrawals withdrawals;
    private final PublicKey confirmKey;

    public WithdrawalController(Withdrawals withdrawals, @Value("${jwt.public-key}") String publicKey) {
        this.withdrawals = withdrawals;
        this.confirmKey = JwtKeys.publicKey(publicKey);
    }

    /** Money leaving the platform needs proof that the owner just re-entered their password. */
    private void requireConfirmation(String userId, String token) {
        if (token != null) {
            try {
                Claims c = Jwts.parser().verifyWith(confirmKey).build().parseSignedClaims(token).getPayload();
                if ("confirm".equals(c.get("purpose", String.class)) && userId.equals(c.getSubject())) return;
            } catch (RuntimeException ignored) {
                // Falls through to the refusal below.
            }
        }
        throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED, "Confirm your password to continue");
    }

    @PostMapping("/api/v1/wallet/withdrawals")
    public Withdrawal create(Principal me, @RequestHeader("Idempotency-Key") String key,
                             @RequestHeader(value = "X-Confirm-Token", required = false) String proof,
                             @Valid @RequestBody NewWithdrawal req) {
        requireConfirmation(me.getName(), proof);
        return withdrawals.create(me.getName(), key, req.phone(), req.amount());
    }

    @GetMapping("/api/v1/wallet/withdrawals")
    public List<Withdrawal> mine(Principal me) {
        return withdrawals.mine(me.getName());
    }

    @GetMapping("/api/v1/admin/withdrawals")
    public List<Withdrawal> open() {
        return withdrawals.open();
    }

    @PostMapping("/api/v1/admin/withdrawals/{id}/paid")
    public Withdrawal paid(@PathVariable String id, @Valid @RequestBody Paid req) {
        return withdrawals.staffPaid(id, req.receipt());
    }

    @PostMapping("/api/v1/admin/withdrawals/{id}/failed")
    public Withdrawal failed(@PathVariable String id) {
        return withdrawals.staffFailed(id);
    }
}
