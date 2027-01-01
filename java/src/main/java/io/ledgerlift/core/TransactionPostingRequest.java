package io.ledgerlift.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Input to the transaction-to-posting mapper, mirroring upstream
 * {@code BK-TXN-POST-REQ} (copybook {@code BTXNPSP}).
 *
 * <p>Amounts are stored as integer paise. The COBOL adapter is responsible for
 * converting packed decimal values into this bounded representation.</p>
 */
public record TransactionPostingRequest(
        String txnId,
        String type,
        String status,
        String src,
        String dst,
        long amountPaise,
        String currency,
        String description,
        String operator,
        String corr,
        String request,
        String reason,
        String origin,
        String bizDate,
        String journalId,
        String ref,
        String facility,
        long principalPaise,
        long interestPaise,
        long feePaise,
        int splitCount,
        List<SplitLeg> splitLegs,
        String dueDate,
        int installment,
        String role) {

    public TransactionPostingRequest {
        splitLegs = splitLegs == null
                ? List.of()
                : Collections.unmodifiableList(new ArrayList<>(splitLegs));
    }

    /**
     * Compatibility constructor for requests without an explicit operator
     * role; applies the default posting role from {@link AuthorizationGuard}.
     */
    public TransactionPostingRequest(
            String txnId,
            String type,
            String status,
            String src,
            String dst,
            long amountPaise,
            String currency,
            String description,
            String operator,
            String corr,
            String request,
            String reason,
            String origin,
            String bizDate,
            String journalId,
            String ref,
            String facility,
            long principalPaise,
            long interestPaise,
            long feePaise,
            int splitCount,
            List<SplitLeg> splitLegs,
            String dueDate,
            int installment) {
        this(txnId, type, status, src, dst, amountPaise, currency, description,
                operator, corr, request, reason, origin, bizDate, journalId, ref,
                facility, principalPaise, interestPaise, feePaise, splitCount,
                splitLegs, dueDate, installment, AuthorizationGuard.DEFAULT_ROLE);
    }
}
