package io.ledgerlift.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A journal is the unit that must be validated before any balance changes.
 */
public record Journal(
        String journalId,
        String txnId,
        String type,
        String bizDate,
        String channel,
        String operator,
        String corr,
        String request,
        List<Posting> postings,
        String role) {

    public Journal {
        postings = postings == null
                ? List.of()
                : Collections.unmodifiableList(new ArrayList<>(postings));
    }

    /**
     * Compatibility constructor for records without an explicit operator
     * role; applies the default posting role from {@link AuthorizationGuard}.
     */
    public Journal(
            String journalId,
            String txnId,
            String type,
            String bizDate,
            String channel,
            String operator,
            String corr,
            String request,
            List<Posting> postings) {
        this(journalId, txnId, type, bizDate, channel, operator, corr, request,
                postings, AuthorizationGuard.DEFAULT_ROLE);
    }
}
