package com.brightforth.wallet.models;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Someone asking to be paid. It is answered by a code, so the asker can also share it as a link. */
@Data
@Document(collection = "payment_requests")
public class PaymentRequest {
    public static final String OPEN = "OPEN";
    public static final String PAYING = "PAYING";
    public static final String PAID = "PAID";
    public static final String DECLINED = "DECLINED";
    public static final String CANCELLED = "CANCELLED";

    @Id
    private String id;
    @Indexed(unique = true)
    private String code;
    @Indexed
    private String requesterUserId;
    private String requesterEmail;
    /** Empty when the request was made for anyone to pay. */
    private String payerEmail;
    private BigDecimal amount;
    private String note;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
    private LocalDateTime paidAt;
    private String paidByEmail;
}
