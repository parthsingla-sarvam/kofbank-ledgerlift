package io.ledgerlift.core;

/**
 * In-memory account balance record mirroring {@code BAL-REC} in
 * {@code BGLPST.cbl}. Amounts are integer paise.
 *
 * <p>The engine maintains {@code availablePaise == ledgerPaise - blockedPaise}
 * after every posting update.</p>
 */
public record AccountBalance(
        String accountId,
        long ledgerPaise,
        long availablePaise,
        long blockedPaise,
        String currency,
        String updated,
        long sequence) {

    public static AccountBalance zero(String accountId, String currency) {
        return new AccountBalance(accountId, 0L, 0L, 0L, currency, "", 0L);
    }
}
