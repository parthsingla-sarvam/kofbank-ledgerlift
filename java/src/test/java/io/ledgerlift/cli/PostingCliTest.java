package io.ledgerlift.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PostingCliTest {

    private static final Path CHART = Path.of("..", "etc", "chart.cfg");
    private static final Path GOLDEN = Path.of("..", "harness", "differential", "golden");

    @Test
    void depositGoldenMatchesUpstreamCanonicalOutput() throws Exception {
        String output = run("deposit.jrn");

        assertEquals("""
                JOURNAL|J00000000001|T00000000001|OPENING|20261002|TXN|OP01|CORR1|REQ1|2|500000.00|500000.00
                POSTING|1|1000|D|500000.00||BRL|INITIAL CASH|20261002
                POSTING|2|2000|C|500000.00|A00000000001|BRL|INITIAL DEPOSIT|20261002
                RESULT|J00000000001|00|
                BALANCE|A00000000001|500000.00|500000.00|0.00|BRL
                JOURNAL|J00000000002|T00000000002|DEPOSIT|20261002|TXN|OP01|CORR2|REQ2|2|250000.00|250000.00
                POSTING|1|1000|D|250000.00||BRL|SALARIO|20261002
                POSTING|2|2000|C|250000.00|A00000000001|BRL|SALARIO|20261002
                RESULT|J00000000002|00|
                BALANCE|A00000000001|750000.00|750000.00|0.00|BRL
                """, output);
    }

    @Test
    void transferGoldenMatchesUpstreamCanonicalOutput() throws Exception {
        String output = run("transfer.jrn");

        assertEquals("""
                JOURNAL|J00000000001|T00000000001|OPENING|20261002|TXN|OP01|CORR1|REQ1|3|749000.00|749000.00
                POSTING|1|1000|D|749000.00||BRL|INITIAL CASH|20261002
                POSTING|2|2000|C|649000.00|A00000000001|BRL|INITIAL DEPOSIT|20261002
                POSTING|3|2000|C|100000.00|A00000000003|BRL|INITIAL DEPOSIT|20261002
                RESULT|J00000000001|00|
                BALANCE|A00000000001|649000.00|649000.00|0.00|BRL
                BALANCE|A00000000003|100000.00|100000.00|0.00|BRL
                JOURNAL|J00000000002|T00000000002|TRANSFER|20261002|TXN|OP01|CORR2|REQ2|2|50000.00|50000.00
                POSTING|1|2000|D|50000.00|A00000000001|BRL|TRANSF|20261002
                POSTING|2|2000|C|50000.00|A00000000003|BRL|TRANSF|20261002
                RESULT|J00000000002|00|
                BALANCE|A00000000001|599000.00|599000.00|0.00|BRL
                BALANCE|A00000000003|150000.00|150000.00|0.00|BRL
                """, output);
    }

    @Test
    void unbalancedGoldenMatchesUpstreamCanonicalOutput() throws Exception {
        String output = run("unbalanced.jrn");

        assertEquals("""
                JOURNAL|J00000000001|T00000000001|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1|2|100.00|99.00
                POSTING|1|1000|D|100.00||BRL|UNBALANCED|20261002
                POSTING|2|2000|C|99.00|A00000000001|BRL|UNBALANCED|20261002
                RESULT|J00000000001|20|DEBIT CREDIT MISMATCH
                BALANCE|A00000000001|NONE
                """, output);
    }

    @Test
    void duplicateGoldenMatchesUpstreamCanonicalOutput() throws Exception {
        String output = run("duplicate.jrn");

        assertEquals("""
                JOURNAL|J00000000001|T00000000001|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1|2|250000.00|250000.00
                POSTING|1|1000|D|250000.00||BRL|SALARIO|20261002
                POSTING|2|2000|C|250000.00|A00000000001|BRL|SALARIO|20261002
                RESULT|J00000000001|00|
                BALANCE|A00000000001|250000.00|250000.00|0.00|BRL
                JOURNAL|J00000000001|T00000000001|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1|2|250000.00|250000.00
                POSTING|1|1000|D|250000.00||BRL|SALARIO|20261002
                POSTING|2|2000|C|250000.00|A00000000001|BRL|SALARIO|20261002
                RESULT|J00000000001|22|JOURNAL ALREADY WRITTEN
                BALANCE|A00000000001|250000.00|250000.00|0.00|BRL
                """, output);
    }

    @Test
    void explicitBlankRoleFieldIsRejected(@TempDir Path tempDir) throws Exception {
        Path golden = tempDir.resolve("blank-role.jrn");
        Files.writeString(golden, """
                JRN|J1|T1|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1|
                PST|1000|D|100.00||BRL|test|20261002
                PST|2000|C|100.00|A00000000001|BRL|test|20261002
                """, StandardCharsets.UTF_8);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
            int rc = PostingCli.run(golden, CHART, out);
            assertEquals(0, rc);
        }
        String output = buffer.toString(StandardCharsets.UTF_8);
        org.junit.jupiter.api.Assertions.assertTrue(
                output.contains("RESULT|J1|20|OPERATOR ROLE NOT ALLOWED"), output);
        org.junit.jupiter.api.Assertions.assertTrue(output.contains("BALANCE|A00000000001|NONE"), output);
    }

    private static String run(String goldenFile) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
            int rc = PostingCli.run(GOLDEN.resolve(goldenFile), CHART, out);
            assertEquals(0, rc);
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }
}
