package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.services.QuoteService;
import com.brightforth.wallet.services.StatementService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** History with filters, one receipt, a statement for any period, and a price check before money moves. */
@RestController
@RequiredArgsConstructor
public class StatementController {

    private final StatementService statements;
    private final QuoteService quotes;

    /** Every filter is optional. Newest first, with the balance each row left behind. */
    @GetMapping("/api/v1/transactions/search")
    public ResponseEntity<ApiResponse<StatementService.HistoryPage>> search(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size,
            Authentication auth) {
        return ResponseEntity.ok(ApiResponse.success("History retrieved",
                statements.search(auth.getName(), type, status, from, to, q, page, size)));
    }

    @GetMapping("/api/v1/transactions/{id}")
    public ResponseEntity<ApiResponse<StatementService.Entry>> receipt(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(ApiResponse.success("Receipt retrieved", statements.receipt(auth.getName(), id)));
    }

    /** The statement and the same statement as a spreadsheet file's text, ready to be saved as statement.csv. */
    @GetMapping("/api/v1/wallet/statement/export")
    public ResponseEntity<ApiResponse<Map<String, Object>>> export(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Authentication auth) {
        StatementService.Statement statement = statements.statement(auth.getName(), from, to);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("filename", "brightforth-statement-" + statement.from() + "-to-" + statement.to() + ".csv");
        body.put("statement", statement);
        body.put("csv", statements.csv(statement));
        return ResponseEntity.ok(ApiResponse.success("Statement retrieved", body));
    }

    /** What a deposit, withdrawal or transfer will cost and deliver. Nothing is saved or moved. */
    @PostMapping("/api/v1/wallet/quote")
    public ResponseEntity<ApiResponse<QuoteService.Quote>> quote(@RequestBody Map<String, Object> body,
                                                                 Authentication auth) {
        Object amount = body.get("amount");
        BigDecimal value;
        try {
            value = amount == null ? null : new BigDecimal(amount.toString());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Enter the amount as a number.");
        }
        return ResponseEntity.ok(ApiResponse.success("Quote ready", quotes.quote(auth.getName(),
                text(body.get("type")), text(body.get("provider")), value, text(body.get("currency")))));
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }
}
