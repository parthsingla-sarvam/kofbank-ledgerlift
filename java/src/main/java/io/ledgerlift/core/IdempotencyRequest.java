package io.ledgerlift.core;

/**
 * Input to the idempotency guard, mirroring the fields of
 * {@code BK-TXN-LFC-REQ} that affect fingerprinting, audit, and events.
 */
public record IdempotencyRequest(
        String op,
        String txnId,
        String type,
        String src,
        String dst,
        long amountPaise,
        String currency,
        String description,
        String operator,
        String corr,
        String request) {
}
