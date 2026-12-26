package com.brightforth.wallet.repositories;

import com.brightforth.wallet.models.NameCheck;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface NameCheckRepository extends MongoRepository<NameCheck, String> {

    Optional<NameCheck> findByKindAndNumber(String kind, String number);

    Page<NameCheck> findAllByOrderByLastCheckedAtDesc(Pageable pageable);

    Page<NameCheck> findByKindOrderByLastCheckedAtDesc(String kind, Pageable pageable);
}
