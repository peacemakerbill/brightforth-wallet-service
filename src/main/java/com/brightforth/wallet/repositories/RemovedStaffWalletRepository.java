package com.brightforth.wallet.repositories;

import com.brightforth.wallet.models.RemovedStaffWallet;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface RemovedStaffWalletRepository extends MongoRepository<RemovedStaffWallet, String> {
}
