package io.ledgerlift.core;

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
        List<Posting> postings) {

    public Journal {
        postings = postings == null ? List.of() : List.copyOf(postings);
    }
}
