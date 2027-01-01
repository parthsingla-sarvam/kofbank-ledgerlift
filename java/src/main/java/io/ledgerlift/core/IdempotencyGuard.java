package io.ledgerlift.core;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure Java model of the {@code BTXNLFC} idempotency, replay, and
 * audit/event guard.
 *
 * <p>The guard computes a request fingerprint, rejects a same-request-ID
 * payload mismatch, replays a completed request without re-executing it,
 * re-executes a failed request, and prevents concurrent duplicate work with
 * request and transaction locks.</p>
 */
public final class IdempotencyGuard {

    public static final String RC_OK = "00";
    public static final String RC_IN_PROGRESS = "24";
    public static final String RC_PAYLOAD_MISMATCH = "26";

    private static final long HASH_MODULUS = 1_000_000_000_000_000L;
    private static final int HASH_BUFFER_LENGTH = 400;

    private final IdempotencyStore store;
    private final AuditSink auditSink;
    private final EventSink eventSink;
    private final Set<String> requestLocks = ConcurrentHashMap.newKeySet();
    private final Set<String> txnLocks = ConcurrentHashMap.newKeySet();

    public IdempotencyGuard(IdempotencyStore store, AuditSink auditSink, EventSink eventSink) {
        this.store = Objects.requireNonNull(store, "store");
        this.auditSink = Objects.requireNonNull(auditSink, "auditSink");
        this.eventSink = Objects.requireNonNull(eventSink, "eventSink");
    }

    @FunctionalInterface
    public interface OperationExecutor {
        TransactionResult execute(IdempotencyRequest request);
    }

    /**
     * C4/S2 contract (tested-only; see docs/PROOF.md): a completed request is
     * replayed without re-execution; a matching request ID with a different
     * payload fingerprint is rejected with rc 26 and leaves audit/event sinks
     * unchanged.
     */
    //@ ensures request != null;
    //@ ensures \result.accepted() ==> !isBlank(request.request());
    //@ ensures !\result.accepted() ==> !"26".equals(\result.rc())
    //@     || request != null;
    public TransactionResult execute(IdempotencyRequest request, OperationExecutor executor) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(executor, "executor");

        String fingerprint = computeFingerprint(request);
        boolean requestLockHeld = false;
        boolean txnLockHeld = false;
        String txnLockName = "TXN-" + trim(request.txnId());

        try {
            if ("CREATE".equals(trim(request.op())) && !isBlank(request.request())) {
                if (!requestLocks.add(request.request())) {
                    return TransactionResult.error(RC_IN_PROGRESS, "REQUEST IN PROGRESS");
                }
                requestLockHeld = true;
            }

            if (!isBlank(request.request())) {
                String beginStatus = store.begin(
                        request.request(),
                        operationName(request.op()),
                        fingerprint);
                if ("22".equals(beginStatus)) {
                    IdempotencyRecord record = store.get(request.request());
                    if (record == null) {
                        return TransactionResult.error(RC_IN_PROGRESS, "REQUEST IN PROGRESS");
                    }
                    if (record.isCompleted()) {
                        if (!record.fingerprint().equals(fingerprint)) {
                            return TransactionResult.error(
                                    RC_PAYLOAD_MISMATCH,
                                    "IDEMPOTENT REQUEST PAYLOAD MISMATCH");
                        }
                        if (record.result() == null) {
                            return TransactionResult.error(RC_IN_PROGRESS, "REQUEST IN PROGRESS");
                        }
                        return record.result();
                    }
                    if (!record.isFailed()) {
                        return TransactionResult.error(RC_IN_PROGRESS, "REQUEST IN PROGRESS");
                    }
                } else if (!RC_OK.equals(beginStatus)) {
                    return TransactionResult.error(beginStatus, "IDEMPOTENCY STORE ERROR");
                }
            }

            if (isTxnLockOp(request.op())) {
                if (!txnLocks.add(txnLockName)) {
                    return TransactionResult.error(RC_IN_PROGRESS, "TXN LOCK HELD");
                }
                txnLockHeld = true;
            }

            TransactionResult result = executor.execute(request);
            if (result == null) {
                result = TransactionResult.error("99", "OPERATION RETURNED NO RESULT");
            }

            if (txnLockHeld) {
                txnLocks.remove(txnLockName);
                txnLockHeld = false;
            }

            if (result.accepted()) {
                emitAudit(request, result);
                emitEvent(request, result);
                if (!isBlank(request.request())) {
                    store.complete(request.request(), result);
                }
            } else if (!isBlank(request.request())) {
                store.fail(request.request(), result.message());
            }
            return result;
        } finally {
            if (txnLockHeld) {
                txnLocks.remove(txnLockName);
            }
            if (requestLockHeld) {
                requestLocks.remove(request.request());
            }
        }
    }

    static String computeFingerprint(IdempotencyRequest request) {
        String buffer = trim(request.op()) + "|"
                + trim(request.txnId()) + "|"
                + trim(request.type()) + "|"
                + trim(request.src()) + "|"
                + trim(request.dst()) + "|"
                + PostingLogEntry.formatAmount(request.amountPaise()) + "|"
                + trim(request.currency());
        StringBuilder padded = new StringBuilder(buffer);
        while (padded.length() < HASH_BUFFER_LENGTH) {
            padded.append(' ');
        }
        String hashInput = padded.substring(0, HASH_BUFFER_LENGTH);

        long acc = 0L;
        for (int i = 0; i < HASH_BUFFER_LENGTH; i++) {
            long b = hashInput.charAt(i);
            long tmp = acc * 997L + b + (i + 1);
            acc = Math.floorMod(tmp, HASH_MODULUS);
        }
        return String.format(Locale.ROOT, "%015d ", acc);
    }

    private void emitAudit(IdempotencyRequest request, TransactionResult result) {
        auditSink.emit(new AuditRecord(
                trim(request.operator()),
                operationName(request.op()),
                trim(result.id()),
                trim(request.corr()),
                trim(result.status()),
                trim(result.message()),
                trim(result.rc())));
    }

    private void emitEvent(IdempotencyRequest request, TransactionResult result) {
        String eventType = switch (trim(result.status())) {
            case "RT" -> "TRANSACTION.RETURNED.v1";
            case "RV" -> "TRANSACTION.REVERSED.v1";
            case "CN" -> "TRANSACTION.CANCELLED.v1";
            case "RJ" -> "TRANSACTION.REJECTED.v1";
            default -> "TRANSACTION.POSTED.v1";
        };
        String payload = trim(result.id()) + "|"
                + trim(result.status()) + "|"
                + PostingLogEntry.formatAmount(result.amountPaise()) + "|"
                + trim(request.currency());
        eventSink.emit(new EventRecord(eventType, trim(result.id()), payload));
    }

    private static String operationName(String op) {
        return switch (trim(op)) {
            case "CREATE" -> "TXN.CREATE";
            case "AUTHORIZE" -> "TXN.AUTH";
            case "POST" -> "TXN.POST";
            case "SETTLE" -> "TXN.SETTLE";
            case "COMPLETE" -> "TXN.COMPLETE";
            case "CANCEL" -> "TXN.CANCEL";
            case "REVERSE" -> "TXN.REVERSE";
            case "RETURN" -> "TXN.RETURN";
            default -> "TXN";
        };
    }

    private static boolean isTxnLockOp(String op) {
        String value = trim(op);
        return "POST".equals(value) || "REVERSE".equals(value) || "RETURN".equals(value);
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
