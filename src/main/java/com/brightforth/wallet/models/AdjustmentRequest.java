package com.brightforth.wallet.models;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A staff member's request to credit or debit a wallet by hand. Nothing moves until a different staff member approves
 * it, so no single person can change a balance above the direct limit alone.
 */
@Data
@Document(collection = "adjustment_requests")
@CompoundIndex(name = "adjustment_status_idx", def = "{'status': 1, 'createdAt': -1}")
public class AdjustmentRequest {
    public static final String PENDING = "PENDING";
    public static final String APPLYING = "APPLYING";
    public static final String APPLIED = "APPLIED";
    public static final String REJECTED = "REJECTED";
    public static final String FAILED = "FAILED";

    @Id
    private String id;
    private String userId;
    private String accountNumber;
    /** CREDIT or DEBIT. */
    private String type;
    private BigDecimal amount;
    private String reason;
    private String status;
    private String requestedBy;
    private LocalDateTime createdAt;
    private String decidedBy;
    private LocalDateTime decidedAt;
    /** Why it was rejected, or why applying it failed. */
    private String decisionNote;
    /** The reference of the manual adjustment that was recorded when it was applied. */
    private String appliedReference;
}
