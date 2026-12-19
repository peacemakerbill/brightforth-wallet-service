package com.brightforth.wallet.models;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** Someone a person pays often: another wallet, a bank account, a mobile money number or a crypto address. */
@Data
@Document(collection = "payees")
@CompoundIndex(name = "payee_user_idx", def = "{'userId': 1, 'createdAt': -1}")
public class Payee {
    @Id
    private String id;
    private String userId;
    private String name;
    /** WALLET, FLUTTERWAVE, NOWPAYMENTS, MPESA_TILL or MPESA_PAYBILL. */
    private String provider;
    private Map<String, String> details = new LinkedHashMap<>();
    private LocalDateTime createdAt;
}
