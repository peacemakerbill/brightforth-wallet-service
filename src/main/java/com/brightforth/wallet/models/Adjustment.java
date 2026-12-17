package com.brightforth.wallet.models;

import com.brightforth.wallet.models.enums.AdjustmentDirection;
import java.util.Date;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** A balance change made by an administrator, with who did it and why. The id is the idempotency key the caller sent. */
@Document("adjustments")
public class Adjustment {
    @Id public String id;
    public String userId;
    public AdjustmentDirection direction;
    /** KES cents. */
    public long amount;
    public String reason;
    public String performedBy;
    public long balanceBefore;
    public long balanceAfter;
    public Date createdAt;

    public Adjustment() {}
}
