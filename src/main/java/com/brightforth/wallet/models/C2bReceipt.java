package com.brightforth.wallet.models;

import com.brightforth.wallet.models.enums.ReceiptStatus;
import java.util.Date;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * One payment to the paybill. It is written down before anything else happens, so a failure later never loses it. The id
 * is the M-Pesa transaction id, so a payment Safaricom tells us about twice is one payment.
 */
@Document("c2b_receipts")
public class C2bReceipt {
    @Id public String id;
    public String billRef;
    /** KES cents. */
    public long amount;
    public String payer;
    public String msisdn;
    public String shortcode;
    /** CONFIRMATION, PULL or SIMULATION. */
    public String source;
    @Indexed public ReceiptStatus status;
    public String userId;
    /** Chosen once, atomically: CREDIT or RETURN. It stops a credit and a return both happening to the same payment. */
    public String outcome;
    public String reason;
    public int attempts;
    public Date receivedAt;
    @Indexed public Date nextAttemptAt;
    public Date creditedAt;
    public String handledBy;
    public String note;

    public C2bReceipt() {}
}
