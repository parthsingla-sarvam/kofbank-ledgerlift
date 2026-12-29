package io.ledgerlift.core;

/**
 * One idempotency record, mirroring {@code IDM-REC} in {@code BIDM.cbl}.
 *
 * <p>Status is {@code R} (in progress), {@code C} (completed), or {@code F}
 * (failed). A failed request is re-executed on retry; a completed request is
 * replayed without re-execution.</p>
 */
public record IdempotencyRecord(
        String requestId,
        String operation,
        char status,
        String fingerprint,
        TransactionResult result,
        String failureMessage) {

    public boolean isCompleted() {
        return status == 'C';
    }

    public boolean isFailed() {
        return status == 'F';
    }

    public boolean isInProgress() {
        return status == 'R';
    }
}
