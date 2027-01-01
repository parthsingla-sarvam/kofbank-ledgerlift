package io.ledgerlift.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Pure in-memory idempotency store used by the verified core and tests.
 */
public final class InMemoryIdempotencyStore implements IdempotencyStore {

    private final Map<String, IdempotencyRecord> records = new LinkedHashMap<>();

    @Override
    public String begin(String requestId, String operation, String fingerprint) {
        Objects.requireNonNull(requestId, "requestId");
        if (records.containsKey(requestId)) {
            return "22";
        }
        records.put(requestId, new IdempotencyRecord(
                requestId,
                operation == null ? "" : operation,
                'R',
                fingerprint == null ? "" : fingerprint,
                null,
                null));
        return "00";
    }

    @Override
    public IdempotencyRecord get(String requestId) {
        return records.get(requestId);
    }

    @Override
    public void complete(String requestId, TransactionResult result) {
        IdempotencyRecord existing = records.get(requestId);
        if (existing == null) {
            return;
        }
        records.put(requestId, new IdempotencyRecord(
                existing.requestId(),
                existing.operation(),
                'C',
                existing.fingerprint(),
                result,
                null));
    }

    @Override
    public void fail(String requestId, String failureMessage) {
        IdempotencyRecord existing = records.get(requestId);
        if (existing == null) {
            return;
        }
        records.put(requestId, new IdempotencyRecord(
                existing.requestId(),
                existing.operation(),
                'F',
                existing.fingerprint(),
                null,
                failureMessage == null ? "" : failureMessage));
    }
}
