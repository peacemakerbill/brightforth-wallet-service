package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.models.dto.TransactionResponse;
import com.brightforth.wallet.services.TransactionService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/transactions")
@RequiredArgsConstructor
public class TransactionController {

    private final TransactionService transactionService;

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<List<TransactionResponse>>> getHistory(Authentication auth, HttpServletRequest request) {
        // The signed-in name is the email. Transactions are keyed by the user id the token carries.
        String userId = (String) request.getAttribute("userId");
        if (userId == null) userId = auth.getName();
        List<TransactionResponse> history = transactionService.getTransactionHistory(userId);
        return ResponseEntity.ok(ApiResponse.success("Transaction history retrieved", history));
    }
}