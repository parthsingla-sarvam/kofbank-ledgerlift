package io.ledgerlift.core;

/**
 * One {@code GLP} line in the postings log.
 *
 * <p>Format: {@code GLP|<gl>|<dc>|<amount>|<entity>|<currency>|<journalId>|<bizDate>}.
 * Amounts are formatted from integer paise with two decimal places, matching
 * the COBOL {@code WS-AMT-ED} decimal representation without the fixed-width
 * numeric-edited padding.</p>
 */
public record PostingLogEntry(
        String glCode,
        char dc,
        long amountPaise,
        String entity,
        String currency,
        String journalId,
        String bizDate) {

    public static PostingLogEntry fromPosting(Posting posting, Journal journal) {
        return new PostingLogEntry(
                posting.glCode(),
                posting.dc(),
                posting.amountPaise(),
                posting.entity(),
                posting.currency(),
                journal.journalId(),
                journal.bizDate());
    }

    public String toLogLine() {
        return "GLP|"
                + trim(glCode) + "|"
                + dc + "|"
                + formatAmount(amountPaise) + "|"
                + trim(entity) + "|"
                + trim(currency) + "|"
                + trim(journalId) + "|"
                + trim(bizDate);
    }

    public static String formatAmount(long amountPaise) {
        long whole = amountPaise / 100L;
        long fraction = Math.abs(amountPaise % 100L);
        String sign = amountPaise < 0L ? "-" : "";
        return sign + Math.abs(whole) + "." + (fraction < 10L ? "0" : "") + fraction;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
