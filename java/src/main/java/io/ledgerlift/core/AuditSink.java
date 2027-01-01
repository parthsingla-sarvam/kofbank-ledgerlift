package io.ledgerlift.core;

/**
 * Audit sink boundary. The verified core emits one record per accepted
 * transaction lifecycle operation.
 */
public interface AuditSink {
    void emit(AuditRecord record);
}
