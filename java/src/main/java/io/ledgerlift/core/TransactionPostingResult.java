package io.ledgerlift.core;

/**
 * Result of mapping a transaction posting request. Return codes mirror the
 * upstream COBOL convention: "00" means accepted and "20" means rejected.
 */
public record TransactionPostingResult(String rc, String message, Journal journal) {

    public static TransactionPostingResult ok(Journal journal) {
        return new TransactionPostingResult("00", "", journal);
    }

    public static TransactionPostingResult reject(String message) {
        return new TransactionPostingResult("20", message, null);
    }

    public boolean accepted() {
        return "00".equals(rc);
    }
}
