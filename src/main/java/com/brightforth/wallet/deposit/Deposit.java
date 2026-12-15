package com.brightforth.wallet.deposit;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("deposits")
public class Deposit {
    @Id public String id;
    @Indexed(unique = true) public String checkoutId;
    public String userId;
    public long amount;
    public String status;

    public Deposit() {}
}
