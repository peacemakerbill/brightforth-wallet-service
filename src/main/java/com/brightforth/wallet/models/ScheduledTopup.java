package com.brightforth.wallet.models;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A card top-up that repeats by itself, charging the saved default card. */
@Data
@Document(collection = "scheduled_topups")
public class ScheduledTopup {
    @Id
    private String id;
    @Indexed
    private String userId;
    private String email;
    private BigDecimal amount;
    /** WEEKLY or MONTHLY. */
    private String frequency;
    private LocalDateTime nextRunAt;
    private LocalDateTime lastRunAt;
    /** OK or FAILED, empty before the first run. */
    private String lastResult;
    private String lastError;
    private int failures;
    private boolean active = true;
    private LocalDateTime createdAt;
}
