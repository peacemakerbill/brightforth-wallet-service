package com.brightforth.wallet.models;

import java.util.Date;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("withdrawals")
public class Withdrawal {
    @Id public String id;
    public String userId;
    public String phone;
    public long amount;
    /**
     * NEW and REQUESTED wait for a payout. SENDING, SENT and UNCONFIRMED belong to automatic M-Pesa payouts: SENDING is
     * the request in flight, SENT is accepted by Safaricom and waiting for its result, UNCONFIRMED means nobody knows
     * yet and staff must check M-Pesa. PAYING and FAILING are claims on the final outcome. PAID and FAILED are final.
     */
    public String status;
    public String receipt;
    /** Our id for the payout request. Safaricom returns it with the result. */
    @Indexed(sparse = true) public String originatorId;
    @Indexed(sparse = true) public String conversationId;
    public String resultDesc;
    public Date createdAt;
    public Date updatedAt;

    public Withdrawal() {}
}
