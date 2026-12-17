package com.brightforth.wallet.services;

import com.brightforth.wallet.models.CallbackEvent;
import com.mongodb.client.model.IndexOptions;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/** Keeps what Safaricom sent for 30 days. A payment that seems to be missing can be traced here. */
@Service
public class CallbackLog {
    private static final int LIMIT = 4000;

    private final MongoTemplate mongo;

    public CallbackLog(MongoTemplate mongo) {
        this.mongo = mongo;
        mongo.getCollection("callback_events").createIndex(new Document("at", 1), new IndexOptions().expireAfter(30L, TimeUnit.DAYS));
    }

    public void record(String kind, boolean ok, String summary, String body) {
        try {
            CallbackEvent e = new CallbackEvent();
            e.kind = kind;
            e.at = new Date();
            e.ok = ok;
            e.summary = summary;
            e.body = body != null && body.length() > LIMIT ? body.substring(0, LIMIT) : body;
            mongo.insert(e);
        } catch (RuntimeException ignored) {
            // Logging must never get in the way of handling the callback.
        }
    }

    public List<CallbackEvent> recent(String kind) {
        Query q = new Query().with(Sort.by(Sort.Direction.DESC, "at")).limit(100);
        if (kind != null && !kind.isBlank()) q.addCriteria(Criteria.where("kind").is(kind));
        return mongo.find(q, CallbackEvent.class);
    }
}
