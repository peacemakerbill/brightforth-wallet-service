package com.brightforth.wallet.models;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/**
 * A name M-Pesa gave for a phone number, till or paybill, kept so the answer survives a restart, so staff can see what was
 * checked, and so a withdrawal can record who the money went to. Only answers that found a name are kept, never a miss, so
 * a typo is never remembered. Safaricom hides most of a person's middle and last names and they are stored as they came.
 */
@Data
@Document(collection = "name_checks")
@CompoundIndex(name = "kind_number", def = "{'kind': 1, 'number': 1}", unique = true)
public class NameCheck {

    @Id
    private String id;

    /** PHONE, TILL or PAYBILL. */
    private String kind;

    /** A phone in 254XXXXXXXXX form, or the till or paybill number. */
    private String number;

    /** The name to show: a person's names joined, or the business name. */
    private String displayName;

    private String firstName;
    private String middleName;
    private String lastName;

    /** The sentence that was shown to the person who checked. */
    private String message;

    private String firstCheckedBy;
    private String lastCheckedBy;
    private LocalDateTime firstCheckedAt;
    private LocalDateTime lastCheckedAt;

    /** How many times Safaricom was asked, not counting answers served from this record. */
    private int checks;
}
