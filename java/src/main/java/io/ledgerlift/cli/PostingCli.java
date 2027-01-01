package io.ledgerlift.cli;

import io.ledgerlift.core.AccountBalance;
import io.ledgerlift.core.GlAccount;
import io.ledgerlift.core.Journal;
import io.ledgerlift.core.LedgerState;
import io.ledgerlift.core.Posting;
import io.ledgerlift.core.PostingEngine;
import io.ledgerlift.core.PostingLogEntry;
import io.ledgerlift.core.ValidationResult;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Command-line adapter for the differential harness.
 *
 * <p>Reads a golden journal file, runs each journal through the pure
 * {@link PostingEngine}, and writes canonical pipe-delimited output that
 * matches the upstream COBOL driver.</p>
 */
public final class PostingCli {

    private PostingCli() {
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("usage: PostingCli <golden-file> [chart-file]");
            System.exit(2);
        }
        Path golden = Path.of(args[0]);
        Path chart = args.length > 1 ? Path.of(args[1]) : Path.of("etc", "chart.cfg");
        try {
            int rc = run(golden, chart, System.out);
            if (rc != 0) {
                System.exit(rc);
            }
        } catch (IOException e) {
            System.err.println("ERROR|" + e.getMessage());
            System.exit(1);
        }
    }

    public static int run(Path goldenFile, Path chartFile, PrintStream out) throws IOException {
        LedgerState state = loadState(chartFile);
        PostingEngine engine = new PostingEngine(state);

        List<String> lines = Files.readAllLines(goldenFile, StandardCharsets.UTF_8);
        JournalBuilder current = null;
        for (String raw : lines) {
            if (raw.isBlank() || raw.startsWith("#")) {
                continue;
            }
            String[] fields = raw.split("\\|", -1);
            if (fields.length == 0) {
                continue;
            }
            switch (fields[0].trim()) {
                case "JRN" -> {
                    if (current != null) {
                        submit(engine, state, current, out);
                    }
                    current = parseJournal(fields);
                }
                case "PST" -> {
                    if (current == null) {
                        System.err.println("ERROR|POSTING WITHOUT JOURNAL");
                        return 1;
                    }
                    current.postings.add(parsePosting(fields));
                }
                default -> {
                    System.err.println("ERROR|UNKNOWN RECORD " + fields[0].trim());
                    return 1;
                }
            }
        }
        if (current != null) {
            submit(engine, state, current, out);
        }
        return 0;
    }

    private static LedgerState loadState(Path chartFile) throws IOException {
        LedgerState state = new LedgerState();
        if (!Files.exists(chartFile)) {
            state.setChartOfAccountsPresent(false);
            return state;
        }
        for (String line : Files.readAllLines(chartFile, StandardCharsets.UTF_8)) {
            if (line.isBlank()) {
                continue;
            }
            String[] fields = line.split("\\|", -1);
            if (fields.length < 3) {
                continue;
            }
            String code = trim(fields[0]);
            String name = trim(fields[1]);
            String typeText = trim(fields[2]);
            char type = typeText.isEmpty() ? ' ' : typeText.charAt(0);
            state.addGlAccount(new GlAccount(code, name, type, 'A'));
        }
        state.setChartOfAccountsPresent(true);
        return state;
    }

    private static JournalBuilder parseJournal(String[] fields) {
        return new JournalBuilder(
                field(fields, 1),
                field(fields, 2),
                field(fields, 3),
                field(fields, 4),
                field(fields, 5),
                field(fields, 6),
                field(fields, 7),
                field(fields, 8),
                optionalRole(fields));
    }

    private static String optionalRole(String[] fields) {
        if (fields.length <= 9) {
            return io.ledgerlift.core.AuthorizationGuard.DEFAULT_ROLE;
        }
        return field(fields, 9);
    }

    private static Posting parsePosting(String[] fields) {
        String glCode = field(fields, 1);
        String dcText = field(fields, 2);
        char dc = dcText.isEmpty() ? ' ' : dcText.charAt(0);
        long amountPaise = parsePaise(field(fields, 3));
        String entity = field(fields, 4);
        String currency = field(fields, 5);
        String description = field(fields, 6);
        String valueDate = field(fields, 7);
        return new Posting(glCode, dc, amountPaise, entity, currency, description, valueDate);
    }

    private static void submit(
            PostingEngine engine,
            LedgerState state,
            JournalBuilder builder,
            PrintStream out) {
        Journal journal = builder.build();
        long debitTotal = 0L;
        long creditTotal = 0L;
        for (Posting posting : journal.postings()) {
            if (posting.dc() == 'D') {
                debitTotal += posting.amountPaise();
            } else {
                creditTotal += posting.amountPaise();
            }
        }

        out.print("JOURNAL|"
                + journal.journalId() + "|"
                + journal.txnId() + "|"
                + journal.type() + "|"
                + journal.bizDate() + "|"
                + journal.channel() + "|"
                + journal.operator() + "|"
                + journal.corr() + "|"
                + journal.request() + "|"
                + journal.postings().size() + "|"
                + formatAmount(debitTotal) + "|"
                + formatAmount(creditTotal) + "\n");

        int seq = 1;
        for (Posting posting : journal.postings()) {
            out.print("POSTING|"
                    + seq + "|"
                    + posting.glCode() + "|"
                    + posting.dc() + "|"
                    + formatAmount(posting.amountPaise()) + "|"
                    + posting.entity() + "|"
                    + posting.currency() + "|"
                    + posting.description() + "|"
                    + posting.valueDate() + "\n");
            seq++;
        }

        ValidationResult result = engine.post(journal);
        out.print("RESULT|" + journal.journalId() + "|" + result.rc() + "|" + result.message() + "\n");

        Set<String> entities = new LinkedHashSet<>();
        for (Posting posting : journal.postings()) {
            if (!posting.entity().isEmpty()) {
                entities.add(posting.entity());
            }
        }
        for (String entity : entities) {
            AccountBalance balance = state.balance(entity);
            if (balance == null) {
                out.print("BALANCE|" + entity + "|NONE\n");
            } else {
                out.print("BALANCE|" + entity + "|"
                        + formatAmount(balance.ledgerPaise()) + "|"
                        + formatAmount(balance.availablePaise()) + "|"
                        + formatAmount(balance.blockedPaise()) + "|"
                        + balance.currency() + "\n");
            }
        }
    }

    private static String field(String[] fields, int index) {
        return index < fields.length ? trim(fields[index]) : "";
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static long parsePaise(String text) {
        String value = trim(text);
        boolean negative = value.startsWith("-");
        if (negative) {
            value = value.substring(1);
        }
        int dot = value.indexOf('.');
        String whole = dot >= 0 ? value.substring(0, dot) : value;
        String fraction = dot >= 0 ? value.substring(dot + 1) : "";
        if (whole.isEmpty()) {
            whole = "0";
        }
        if (fraction.isEmpty()) {
            fraction = "00";
        } else if (fraction.length() == 1) {
            fraction = fraction + "0";
        } else if (fraction.length() > 2) {
            fraction = fraction.substring(0, 2);
        }
        long paise = Long.parseLong(whole) * 100L + Long.parseLong(fraction);
        return negative ? -paise : paise;
    }

    private static String formatAmount(long amountPaise) {
        return PostingLogEntry.formatAmount(amountPaise);
    }

    private static final class JournalBuilder {
        private final String journalId;
        private final String txnId;
        private final String type;
        private final String bizDate;
        private final String channel;
        private final String operator;
        private final String corr;
        private final String request;
        private final String role;
        private final List<Posting> postings = new ArrayList<>();

        private JournalBuilder(
                String journalId,
                String txnId,
                String type,
                String bizDate,
                String channel,
                String operator,
                String corr,
                String request,
                String role) {
            this.journalId = journalId;
            this.txnId = txnId;
            this.type = type;
            this.bizDate = bizDate;
            this.channel = channel;
            this.operator = operator;
            this.corr = corr;
            this.request = request;
            this.role = role;
        }

        private Journal build() {
            return new Journal(
                    journalId,
                    txnId,
                    type,
                    bizDate,
                    channel,
                    operator,
                    corr,
                    request,
                    postings,
                    role);
        }
    }
}
