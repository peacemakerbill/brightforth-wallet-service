package com.brightforth.wallet.controllers;

import com.brightforth.wallet.repositories.WalletRepository;
import com.brightforth.wallet.services.StatementService;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** A person's statement for the report the assistant emails them on a schedule. Only other services can call it. */
@RestController
public class InternalReportController {
    private final WalletRepository wallets;
    private final StatementService statements;

    public InternalReportController(WalletRepository wallets, StatementService statements) {
        this.wallets = wallets;
        this.statements = statements;
    }

    @GetMapping("/internal/reports/statement")
    public StatementService.Statement statement(@RequestParam String userId,
                                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        String account = wallets.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No wallet"))
                .getAccountNumber();
        return statements.statement(account, from, to);
    }
}
