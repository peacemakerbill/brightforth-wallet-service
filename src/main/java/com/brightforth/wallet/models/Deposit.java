package com.brightforth.wallet.models;

import java.util.Date;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("deposits")
public class Deposit {
    @Id public String id;
    @Indexed(unique = true) public String checkoutId;
    public String userId;
    public long amount;
    /** PENDING, COMPLETED, FAILED or EXPIRED. EXPIRED means Safaricom never gave an answer. No money was credited. */
    public String status;
    public String phone;
    /** The M-Pesa receipt number, when Safaricom's callback carried one. */
    public String receipt;
    public Date createdAt;
    public Date checkedAt;
    public int checks;

    public Deposit() {}
}
