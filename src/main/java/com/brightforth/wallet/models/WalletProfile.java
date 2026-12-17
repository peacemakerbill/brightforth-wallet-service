package com.brightforth.wallet.models;

import java.util.Date;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Who a wallet belongs to. The phone number is the paybill account number, so a person can pay in with no more than
 * their number. It comes from the auth service and is copied here so a payment never waits on another service.
 */
@Document("profiles")
public class WalletProfile {
    @Id public String userId;
    public String name;
    /** 254XXXXXXXXX. */
    @Indexed public String phone;
    public boolean frozen;
    public String frozenReason;
    public String frozenBy;
    /** The account is suspended or banned. Money can still arrive, but it waits for a person to look at it. */
    public boolean blocked;
    public Date createdAt;
    public Date updatedAt;
    /** The last time the details were checked with the auth service. */
    public Date checkedAt;

    public WalletProfile() {}

    /** Whether a paybill payment to this wallet is accepted straight away. */
    public boolean canReceive() {
        return !frozen && !blocked && phone != null && name != null && !name.isBlank();
    }
}
