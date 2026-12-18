package com.brightforth.wallet.repositories;

import com.brightforth.wallet.models.AdjustmentRequest;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface AdjustmentRequestRepository extends MongoRepository<AdjustmentRequest, String> {
    List<AdjustmentRequest> findTop100ByStatusOrderByCreatedAtDesc(String status);

    List<AdjustmentRequest> findTop100ByOrderByCreatedAtDesc();

    long countByStatus(String status);
}
