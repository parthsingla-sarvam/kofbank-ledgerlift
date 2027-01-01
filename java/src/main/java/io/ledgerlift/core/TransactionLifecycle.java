package io.ledgerlift.core;

/**
 * Pure Java model of the {@code BTXNSTT} transaction lifecycle state machine
 * (ADR 0012).
 *
 * <p>States are {@code CR}, {@code VA}, {@code AU}, {@code PO}, {@code ST},
 * {@code CP}, and the terminal states {@code RJ}, {@code CN}, {@code RT},
 * {@code RV}. Any transition not listed in {@code BTXNSTT} is rejected with
 * return code {@code 20} and message {@code INVALID STATE TRANSITION}.</p>
 */
public final class TransactionLifecycle {

    /**
     * Result of applying one lifecycle action. {@code nextState} is blank for
     * a rejected transition.
     */
    public record TransitionResult(String rc, String nextState, String message) {
        public boolean accepted() {
            return "00".equals(rc);
        }
    }

    private TransactionLifecycle() {
    }

    /**
     * Applies an action to a current transaction state.
     *
     * <p>C7 contract (tested-only; see docs/PROOF.md): rejected transitions
     * return rc {@code 20} with a blank next state and never a target state.</p>
     */
    //@ ensures !\result.accepted() ==> \result.nextState().isEmpty();
    //@ ensures !\result.accepted() ==> "20".equals(\result.rc());
    public static TransitionResult apply(String current, String action) {
        String cur = trim(current);
        String act = trim(action);
        String next = nextState(cur, act);
        if (next != null) {
            return new TransitionResult("00", next, "");
        }
        if (!isKnownAction(act)) {
            return new TransitionResult("20", "", "UNKNOWN ACTION");
        }
        return new TransitionResult("20", "", "INVALID STATE TRANSITION");
    }

    /** Returns true only when the action is allowed from the current state. */
    public static boolean isAllowedTransition(String current, String action) {
        return nextState(trim(current), trim(action)) != null;
    }

    private static String nextState(String cur, String act) {
        switch (act) {
            case "VALIDATE":
                return "CR".equals(cur) ? "VA" : null;
            case "AUTH":
                return "VA".equals(cur) ? "AU" : null;
            case "POST":
                return "AU".equals(cur) ? "PO" : null;
            case "SETTLE":
                return "PO".equals(cur) ? "ST" : null;
            case "COMPLETE":
                return "ST".equals(cur) ? "CP" : null;
            case "FAIL":
                return isAny(cur, "CR", "VA", "AU", "PO") ? "RJ" : null;
            case "RETURN":
                return isAny(cur, "ST", "CP") ? "RT" : null;
            case "REVERSE":
                return isAny(cur, "ST", "CP") ? "RV" : null;
            case "CANCEL":
                return isAny(cur, "CR", "VA", "AU") ? "CN" : null;
            default:
                return null;
        }
    }

    private static boolean isKnownAction(String action) {
        return isAny(action,
                "VALIDATE", "AUTH", "POST", "SETTLE", "COMPLETE",
                "FAIL", "RETURN", "REVERSE", "CANCEL");
    }

    private static boolean isAny(String value, String... candidates) {
        for (String candidate : candidates) {
            if (candidate.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
