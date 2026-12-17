package com.brightforth.wallet.models;

import com.brightforth.wallet.models.enums.OperationStatus;
import com.brightforth.wallet.models.enums.OperationType;
import java.util.Date;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** A request to Safaricom that is answered later, by a call to one of our result addresses. */
@Document("mpesa_operations")
public class MpesaOperation {
    @Id public String id;
    public OperationType type;
    @Indexed public OperationStatus status;
    @Indexed(unique = true, sparse = true) public String originatorId;
    @Indexed(sparse = true) public String conversationId;
    public String requestedBy;
    /** The paybill receipt this is about, for a reversal. */
    public String receiptId;
    /** The M-Pesa transaction id asked about or reversed. */
    public String transactionId;
    public long amount;
    public String resultCode;
    public String resultDesc;
    public Map<String, Object> resultData;
    public Date createdAt;
    public Date updatedAt;

    public MpesaOperation() {}
}
