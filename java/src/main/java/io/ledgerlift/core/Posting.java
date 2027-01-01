package io.ledgerlift.core;

/**
 * One double-entry posting line.
 *
 * <p>Amounts are stored as integer paise. The COBOL adapter is responsible for
 * converting packed decimal values into this bounded representation.</p>
 */
public record Posting(
        String glCode,
        char dc,
        long amountPaise,
        String entity,
        String currency,
        String description,
        String valueDate) {
}
