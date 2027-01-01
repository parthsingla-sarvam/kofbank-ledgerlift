package io.ledgerlift.core;

/**
 * Result of a pure core operation. Return codes mirror the upstream COBOL
 * convention: "00" means accepted and "20" means rejected.
 */
public record ValidationResult(String rc, String message) {

    public static ValidationResult ok() {
        return new ValidationResult("00", "");
    }

    public static ValidationResult reject(String message) {
        return new ValidationResult("20", message);
    }

    public boolean accepted() {
        return "00".equals(rc);
    }
}
