package com.brightforth.wallet.repositories;

import com.brightforth.wallet.models.ReconciliationRun;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ReconciliationRunRepository extends MongoRepository<ReconciliationRun, String> {

    Page<ReconciliationRun> findAllByOrderByStartedAtDesc(Pageable pageable);
}
