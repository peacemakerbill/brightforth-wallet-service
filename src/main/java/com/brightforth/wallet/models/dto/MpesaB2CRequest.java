package com.brightforth.wallet.models.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class MpesaB2CRequest {
    private String phoneNumber;
    private BigDecimal amount;
    private String remarks = "Brightforth Wallet Disbursement";
}