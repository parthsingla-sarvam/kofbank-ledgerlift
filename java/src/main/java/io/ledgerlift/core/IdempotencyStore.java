package io.ledgerlift.core;

/**
 * Idempotency store boundary. The in-memory implementation is used by the
 * verified core; a file adapter can implement the same contract later.
 */
public interface IdempotencyStore {

    /**
     * Begins a request. Returns {@code "00"} when a new record was created and
     * {@code "22"} when the request ID already exists.
     */
    String begin(String requestId, String operation, String fingerprint);

    /**
     * Returns the stored record, or {@code null} when the request ID is unknown.
     */
    IdempotencyRecord get(String requestId);

    /**
     * Marks a request completed with its stored result.
     */
    void complete(String requestId, TransactionResult result);

    /**
     * Marks a request failed with the failure message.
     */
    void fail(String requestId, String failureMessage);
}
