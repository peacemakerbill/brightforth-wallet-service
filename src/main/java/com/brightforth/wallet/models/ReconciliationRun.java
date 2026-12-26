package com.brightforth.wallet.models;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * One pass over the deposits and withdrawals that were still pending, saved so finance can see what was checked, what was
 * settled and who started it. A run started by the clock is only saved when it found something to look at. Runs are kept
 * for ninety days.
 */
@Data
@Document(collection = "reconciliation_runs")
public class ReconciliationRun {

    @Id
    private String id;

    /** SCHEDULED when the clock started it, MANUAL when a staff member did. */
    private String source;

    /** The staff member's user id, or "system" for a scheduled run. */
    private String startedBy;

    /** "Everyone", or the user id when the run was limited to one person. */
    private String scope;

    @Indexed(expireAfter = "90d")
    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    private int depositsLooked;
    private int depositsSettled;
    private int withdrawalsLooked;
    private int withdrawalsSettled;

    /** Records the gateway could not be asked about this time. They stay pending for the next run. */
    private int errors;

    /** Records that were looked at and are still pending afterwards. */
    private int stillPending;

    /** Filled only when the run also compared every balance with its transactions. */
    private Long ledgerMismatches;
    private Long ledgerNegative;

    /** One plain line for each record that was settled or could not be checked, at most forty. */
    private List<String> notes = new ArrayList<>();
}
