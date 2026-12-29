package io.ledgerlift.core;

/**
 * Event record emitted for a successful transaction lifecycle operation.
 */
public record EventRecord(String type, String key, String payload) {
}
