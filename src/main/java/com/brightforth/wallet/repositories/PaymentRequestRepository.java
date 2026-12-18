package com.brightforth.wallet.repositories;

import com.brightforth.wallet.models.PaymentRequest;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentRequestRepository extends MongoRepository<PaymentRequest, String> {
    Optional<PaymentRequest> findByCode(String code);

    List<PaymentRequest> findByRequesterUserIdOrderByCreatedAtDesc(String requesterUserId);

    List<PaymentRequest> findByPayerEmailIgnoreCaseAndStatusOrderByCreatedAtDesc(String payerEmail, String status);
}
