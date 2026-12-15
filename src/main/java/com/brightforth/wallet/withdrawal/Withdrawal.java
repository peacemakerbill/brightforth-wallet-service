package com.brightforth.wallet.withdrawal;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("withdrawals")
public class Withdrawal {
    @Id public String id;
    public String userId;
    public String phone;
    public long amount;
    /** NEW, REQUESTED, PAYING, PAID, FAILING, FAILED */
    public String status;
    public String receipt;

    public Withdrawal() {}
}
