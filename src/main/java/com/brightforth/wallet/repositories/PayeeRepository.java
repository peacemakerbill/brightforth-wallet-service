package com.brightforth.wallet.repositories;

import com.brightforth.wallet.models.Payee;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PayeeRepository extends MongoRepository<Payee, String> {
    List<Payee> findByUserIdOrderByCreatedAtDesc(String userId);

    Optional<Payee> findByIdAndUserId(String id, String userId);
}
