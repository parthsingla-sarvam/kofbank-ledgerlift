package io.ledgerlift.core;

/**
 * Chart-of-accounts entry used by the posting engine.
 *
 * <p>Mirrors the {@code GL-REC} record in {@code BGLPST.cbl}: code, name, type
 * and status. Only the code and type affect posting behavior; status is carried
 * for parity with the COBOL record.</p>
 */
public record GlAccount(String code, String name, char type, char status) {

    public GlAccount(String code, char type) {
        this(code, "", type, 'A');
    }

    public GlAccount(String code, String name, char type) {
        this(code, name, type, 'A');
    }

    public boolean isAsset() {
        return type == 'A';
    }

    public boolean isLiability() {
        return type == 'L';
    }
}
