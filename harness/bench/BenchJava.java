import io.ledgerlift.core.GlAccount;
import io.ledgerlift.core.Journal;
import io.ledgerlift.core.LedgerState;
import io.ledgerlift.core.Posting;
import io.ledgerlift.core.PostingEngine;
import io.ledgerlift.core.ValidationResult;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Benchmark driver for the Java 17 posting core.
 *
 * <p>Reads the same golden journal workload format used by the upstream COBOL
 * benchmark driver, runs each journal through {@link PostingEngine#post}, and
 * records the elapsed nanoseconds of that posting call to a timing file
 * ({@code LAT|<journalId>|<nanoseconds>}). Canonical output is not printed so
 * the benchmark measures the posting core, not display I/O.</p>
 */
public final class BenchJava {

    private BenchJava() {
    }

    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("usage: BenchJava <workload-file> <timing-file> [chart-file]");
            System.exit(2);
        }
        Path workload = Path.of(args[0]);
        Path timing = Path.of(args[1]);
        Path chart = args.length > 2 ? Path.of(args[2]) : Path.of("etc", "chart.cfg");
        try {
            run(workload, timing, chart);
        } catch (IOException e) {
            System.err.println("ERROR|" + e.getMessage());
            System.exit(1);
        }
    }

    private static void run(Path workload, Path timing, Path chart) throws IOException {
        LedgerState state = loadState(chart);
        PostingEngine engine = new PostingEngine(state);
        long journals = 0L;
        long accepted = 0L;
        long rejected = 0L;
        long postingsCount = 0L;

        BufferedReader reader = Files.newBufferedReader(workload, StandardCharsets.UTF_8);
        BufferedWriter writer = new BufferedWriter(
                Files.newBufferedWriter(timing, StandardCharsets.UTF_8), 1 << 16);
        try {
            String journalId = null;
            String txnId = "";
            String type = "";
            String bizDate = "";
            String channel = "";
            String operator = "";
            String corr = "";
            String request = "";
            List<Posting> postings = null;
            String raw;
            while ((raw = reader.readLine()) != null) {
                if (raw.isBlank() || raw.startsWith("#")) {
                    continue;
                }
                String[] fields = raw.split("\\|", -1);
                if (fields.length == 0) {
                    continue;
                }
                String tag = fields[0].trim();
                if ("JRN".equals(tag)) {
                    if (journalId != null) {
                        ValidationResult result = timedPost(engine, writer, new Journal(
                                journalId, txnId, type, bizDate, channel, operator, corr, request, postings));
                        journals++;
                        postingsCount += postings.size();
                        if (result.accepted()) {
                            accepted++;
                        } else {
                            rejected++;
                        }
                    }
                    journalId = field(fields, 1);
                    txnId = field(fields, 2);
                    type = field(fields, 3);
                    bizDate = field(fields, 4);
                    channel = field(fields, 5);
                    operator = field(fields, 6);
                    corr = field(fields, 7);
                    request = field(fields, 8);
                    postings = new ArrayList<>();
                } else if ("PST".equals(tag)) {
                    if (journalId == null) {
                        System.err.println("ERROR|POSTING WITHOUT JOURNAL");
                        System.exit(1);
                    }
                    postings.add(parsePosting(fields));
                } else {
                    System.err.println("ERROR|UNKNOWN RECORD " + tag);
                    System.exit(1);
                }
            }
            if (journalId != null) {
                ValidationResult result = timedPost(engine, writer, new Journal(
                        journalId, txnId, type, bizDate, channel, operator, corr, request, postings));
                journals++;
                postingsCount += postings.size();
                if (result.accepted()) {
                    accepted++;
                } else {
                    rejected++;
                }
            }
        } finally {
            reader.close();
            writer.close();
        }

        System.out.println("BENCH|journals=" + journals
                + "|accepted=" + accepted
                + "|rejected=" + rejected
                + "|postings=" + postingsCount);
    }

    private static ValidationResult timedPost(
            PostingEngine engine, BufferedWriter writer, Journal journal) throws IOException {
        long start = System.nanoTime();
        ValidationResult result = engine.post(journal);
        long elapsed = System.nanoTime() - start;
        writer.write("LAT|");
        writer.write(journal.journalId());
        writer.write("|");
        writer.write(Long.toString(elapsed));
        writer.newLine();
        return result;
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
}
