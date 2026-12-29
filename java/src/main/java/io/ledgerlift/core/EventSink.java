package io.ledgerlift.core;

/**
 * Event sink boundary. The verified core emits one event per accepted
 * transaction lifecycle operation.
 */
public interface EventSink {
    void emit(EventRecord record);
}
