package com.brightforth.wallet.models;

import java.util.Date;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** What Safaricom sent to a callback address, kept for 30 days so a missing payment can be traced. */
@Document("callback_events")
public class CallbackEvent {
    @Id public String id;
    public String kind;
    public Date at;
    public boolean ok;
    public String summary;
    public String body;

    public CallbackEvent() {}
}
