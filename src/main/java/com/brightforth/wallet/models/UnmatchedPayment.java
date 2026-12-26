package com.brightforth.wallet.models;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/** Money M-Pesa says reached the paybill or till that no wallet could be found for, keyed by the M-Pesa receipt. */
@Data
@Document(collection = "unmatched_mpesa_payments")
public class UnmatchedPayment {

    @Id
    private String transactionId;
    private String msisdn;
    private String billReference;
    private String amount;
    private String transactionType;
    private String paidAt;
    private LocalDateTime firstSeenAt;
}
