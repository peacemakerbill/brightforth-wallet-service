package com.brightforth.wallet.models;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A daily limit a person set on their own wallet. It can only be lower than the one the platform sets. */
@Data
@Document(collection = "spending_limits")
public class SpendingLimit {
    @Id
    private String id;
    @Indexed(unique = true)
    private String userId;
    private BigDecimal dailyUsd;
    private LocalDateTime updatedAt;
}
