package io.ledgerlift.core;

/**
 * Audit record emitted for a successful transaction lifecycle operation.
 */
public record AuditRecord(
        String operator,
        String action,
        String entity,
        String corr,
        String before,
        String after,
        String result) {
}
