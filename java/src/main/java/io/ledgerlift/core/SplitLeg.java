package io.ledgerlift.core;

/**
 * One destination leg of a {@code SPLITPIX} transaction.
 *
 * <p>Amounts are stored as integer paise, matching {@link Posting}.</p>
 */
public record SplitLeg(String role, String destination, long amountPaise) {
}
