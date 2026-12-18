package com.brightforth.wallet.models;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/** One line in a person's notification list. It is removed by the database 90 days after it was made. */
@Data
@Document(collection = "notifications")
@CompoundIndex(name = "notification_user_idx", def = "{'userId': 1, 'createdAt': -1}")
public class Notification {
    @Id
    private String id;
    private String userId;
    /** MONEY_IN, MONEY_OUT, REQUEST, TOPUP or LIMIT. */
    private String kind;
    private String title;
    private String text;
    @Indexed(expireAfter = "90d")
    private LocalDateTime createdAt;
    private LocalDateTime readAt;
}
