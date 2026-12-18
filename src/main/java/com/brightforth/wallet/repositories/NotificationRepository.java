package com.brightforth.wallet.repositories;

import com.brightforth.wallet.models.Notification;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends MongoRepository<Notification, String> {
    List<Notification> findTop50ByUserIdOrderByCreatedAtDesc(String userId);

    List<Notification> findByUserIdAndReadAtIsNull(String userId);

    long countByUserIdAndReadAtIsNull(String userId);

    Optional<Notification> findByIdAndUserId(String id, String userId);
}
