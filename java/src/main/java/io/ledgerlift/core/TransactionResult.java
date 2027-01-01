package io.ledgerlift.core;

/**
 * Result of a transaction lifecycle operation, mirroring {@code BK-TXN-RES}.
 */
public record TransactionResult(
        String id,
        String status,
        String type,
        long amountPaise,
        String journalId,
        String rc,
        String message) {

    public static TransactionResult error(String rc, String message) {
        return new TransactionResult("", "", "", 0L, "", rc, message);
    }

    public boolean accepted() {
        return "00".equals(rc);
    }
}
