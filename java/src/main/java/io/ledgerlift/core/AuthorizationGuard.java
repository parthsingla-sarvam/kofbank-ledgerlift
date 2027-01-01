package io.ledgerlift.core;

import java.util.Collections;
import java.util.Set;

/**
 * S1 authorization guard for the Java posting boundary.
 *
 * <p>Upstream {@code BGLPST} relies on surrounding layers for operator
 * authorization. The modernized boundary rejects a journal before any
 * journal, balance, postings-log, audit, or event mutation when the operator
 * is missing or blank, or when the operator role is outside
 * {@link #ALLOWED_ROLES}.</p>
 */
public final class AuthorizationGuard {

    /** Legacy nine-field journal records carry the default posting role. */
    public static final String DEFAULT_ROLE = "OPERATOR";

    /** Roles allowed to submit postings at the Java posting boundary. */
    public static final Set<String> ALLOWED_ROLES = Collections.unmodifiableSet(
            Set.of("OPERATOR", "TELLER", "CLERK", "SUPERVISOR", "MANAGER", "ADMIN", "OPS", "BATCH"));

    private AuthorizationGuard() {
    }

    /**
     * S1 contract (tested-only; see docs/PROOF.md): returns rc {@code 20} and
     * leaves all ledger state and sinks untouched for a missing journal,
     * missing/blank operator, or disallowed role. The pure decision predicate
     * is proved in {@link PostingRules#authorized(boolean, boolean)}.
     */
    //@ ensures !\result.accepted() <==> (journal == null || isBlank(journal.operator()) || !isAllowedRole(journal.role()));
    //@ ensures \result.accepted() ==> !isBlank(journal.operator()) && isAllowedRole(journal.role());
    public static ValidationResult authorize(Journal journal) {
        if (journal == null) {
            return ValidationResult.reject("JOURNAL REQUIRED");
        }
        boolean operatorPresent = !isBlank(journal.operator());
        boolean roleAllowed = isAllowedRole(journal.role());
        if (PostingRules.authorized(operatorPresent, roleAllowed)) {
            return ValidationResult.ok();
        }
        if (!operatorPresent) {
            return ValidationResult.reject("OPERATOR REQUIRED");
        }
        return ValidationResult.reject("OPERATOR ROLE NOT ALLOWED");
    }

    public static boolean isAllowedRole(String role) {
        return role != null && ALLOWED_ROLES.contains(role.trim());
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
