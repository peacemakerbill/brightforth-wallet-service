package com.brightforth.wallet.controllers;

import java.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Everything in this service's database that belongs to the signed-in person, for their data export. */
@RestController
public class DataExportController {
    private static final List<String> OWNER_FIELDS = List.of("userId", "authorId", "ownerId", "senderId", "sponsorId",
            "reporterId", "followerId", "hostId", "clientId", "lines.account");

    private final MongoTemplate mongo;

    public DataExportController(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @GetMapping("/api/v1/privacy/export")
    public Map<String, Object> export(Principal me) {
        String id = me.getName();
        List<Document> mine = new ArrayList<>();
        for (String f : OWNER_FIELDS) mine.add(new Document(f, new Document("$in", List.of(id, "user:" + id))));
        mine.add(new Document("_id", id));
        Map<String, Object> out = new LinkedHashMap<>();
        for (String c : mongo.getCollectionNames()) {
            if (c.startsWith("system.")) continue;
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Document d : mongo.getCollection(c).find(new Document("$or", mine)).limit(10000)) {
                Map<String, Object> row = new LinkedHashMap<>(d);
                row.put("_id", String.valueOf(d.get("_id")));
                row.remove("_class");
                rows.add(row);
            }
            if (!rows.isEmpty()) out.put(c, rows);
        }
        return out;
    }
}
