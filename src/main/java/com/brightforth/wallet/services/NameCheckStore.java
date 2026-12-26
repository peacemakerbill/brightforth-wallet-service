package com.brightforth.wallet.services;

import com.brightforth.wallet.models.NameCheck;
import com.brightforth.wallet.repositories.NameCheckRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Saves the names B2C Hakikisha (phones) and B2B Hakikisha (tills and paybills) found. Saving never stops a check or a
 * payment: a failure is logged and the caller carries on with the answer it already has.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NameCheckStore {

    private final NameCheckRepository repository;

    /** The saved answer, when it was confirmed by Safaricom within the last {@code minutes} minutes. */
    public Optional<NameCheck> fresh(String kind, String number, int minutes) {
        if (minutes <= 0) {
            return Optional.empty();
        }
        try {
            LocalDateTime oldest = LocalDateTime.now().minusMinutes(minutes);
            return repository.findByKindAndNumber(kind, number)
                    .filter(c -> c.getLastCheckedAt() != null && c.getLastCheckedAt().isAfter(oldest));
        } catch (RuntimeException e) {
            log.warn("Name check store could not be read: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /** The name saved for a number whenever it was last confirmed, or null when none was ever saved. */
    public String knownName(String kind, String number) {
        try {
            return repository.findByKindAndNumber(kind, number).map(NameCheck::getDisplayName).orElse(null);
        } catch (RuntimeException e) {
            log.warn("Name check store could not be read: {}", e.getMessage());
            return null;
        }
    }

    /** Saves a name Safaricom just confirmed. A number checked before is updated, not added twice. */
    public void record(String kind, String number, String displayName, String firstName, String middleName,
                       String lastName, String message, String checkedBy) {
        if (displayName == null || displayName.isBlank()) {
            return;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            NameCheck check = repository.findByKindAndNumber(kind, number).orElseGet(() -> {
                NameCheck fresh = new NameCheck();
                fresh.setKind(kind);
                fresh.setNumber(number);
                fresh.setFirstCheckedBy(checkedBy);
                fresh.setFirstCheckedAt(now);
                return fresh;
            });
            check.setDisplayName(displayName);
            check.setFirstName(firstName);
            check.setMiddleName(middleName);
            check.setLastName(lastName);
            check.setMessage(message);
            check.setLastCheckedBy(checkedBy);
            check.setLastCheckedAt(now);
            check.setChecks(check.getChecks() + 1);
            repository.save(check);
        } catch (RuntimeException e) {
            log.warn("Name check could not be saved for {} {}: {}", kind, number, e.getMessage());
        }
    }

    public Page<NameCheck> list(String kind, Pageable pageable) {
        if (kind == null || kind.isBlank()) {
            return repository.findAllByOrderByLastCheckedAtDesc(pageable);
        }
        return repository.findByKindOrderByLastCheckedAtDesc(kind.trim().toUpperCase(), pageable);
    }
}
