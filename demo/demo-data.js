window.LEDGERLIFT_GOLDEN = {
  "note": "Canonical outputs captured from the Java 17 CLI (io.ledgerlift.cli.PostingCli) for the harness golden journals. CI differential parity confirms the upstream GnuCOBOL driver produces byte-identical canonical output for every scenario.",
  "capturedFrom": "java -cp java/target/classes io.ledgerlift.cli.PostingCli <golden.jrn>",
  "scenarios": [
    {
      "id": "deposit",
      "name": "Deposit",
      "file": "harness/differential/golden/deposit.jrn",
      "blurb": "Opening journal seeds A00000000001 with 500000.00, then a 250000.00 deposit lands.",
      "input": "# Deposit scenario derived from tests/run.sh (DEPOSIT 250000, final balance 750000.00).\n# The opening journal seeds A00000000001 with 500000.00 before the deposit.\nJRN|J00000000001|T00000000001|OPENING|20261002|TXN|OP01|CORR1|REQ1\nPST|1000|D|500000.00||BRL|INITIAL CASH|20261002\nPST|2000|C|500000.00|A00000000001|BRL|INITIAL DEPOSIT|20261002\nJRN|J00000000002|T00000000002|DEPOSIT|20261002|TXN|OP01|CORR2|REQ2\nPST|1000|D|250000.00||BRL|SALARIO|20261002\nPST|2000|C|250000.00|A00000000001|BRL|SALARIO|20261002",
      "output": "JOURNAL|J00000000001|T00000000001|OPENING|20261002|TXN|OP01|CORR1|REQ1|2|500000.00|500000.00\nPOSTING|1|1000|D|500000.00||BRL|INITIAL CASH|20261002\nPOSTING|2|2000|C|500000.00|A00000000001|BRL|INITIAL DEPOSIT|20261002\nRESULT|J00000000001|00|\nBALANCE|A00000000001|500000.00|500000.00|0.00|BRL\nJOURNAL|J00000000002|T00000000002|DEPOSIT|20261002|TXN|OP01|CORR2|REQ2|2|250000.00|250000.00\nPOSTING|1|1000|D|250000.00||BRL|SALARIO|20261002\nPOSTING|2|2000|C|250000.00|A00000000001|BRL|SALARIO|20261002\nRESULT|J00000000002|00|\nBALANCE|A00000000001|750000.00|750000.00|0.00|BRL",
      "highlights": [
        "RESULT|J00000000002|00|",
        "BALANCE|A00000000001|750000.00|750000.00|0.00|BRL"
      ],
      "highlightLabel": "Final balance"
    },
    {
      "id": "duplicate",
      "name": "Duplicate",
      "file": "harness/differential/golden/duplicate.jrn",
      "blurb": "The same journal id J00000000001 is posted twice; the second returns rc 22.",
      "input": "# Duplicate journal: the same journal ID is submitted twice.\n# The first submission is accepted; the second is rejected with rc 22 and JOURNAL ALREADY WRITTEN.\nJRN|J00000000001|T00000000001|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1\nPST|1000|D|250000.00||BRL|SALARIO|20261002\nPST|2000|C|250000.00|A00000000001|BRL|SALARIO|20261002\nJRN|J00000000001|T00000000001|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1\nPST|1000|D|250000.00||BRL|SALARIO|20261002\nPST|2000|C|250000.00|A00000000001|BRL|SALARIO|20261002",
      "output": "JOURNAL|J00000000001|T00000000001|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1|2|250000.00|250000.00\nPOSTING|1|1000|D|250000.00||BRL|SALARIO|20261002\nPOSTING|2|2000|C|250000.00|A00000000001|BRL|SALARIO|20261002\nRESULT|J00000000001|00|\nBALANCE|A00000000001|250000.00|250000.00|0.00|BRL\nJOURNAL|J00000000001|T00000000001|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1|2|250000.00|250000.00\nPOSTING|1|1000|D|250000.00||BRL|SALARIO|20261002\nPOSTING|2|2000|C|250000.00|A00000000001|BRL|SALARIO|20261002\nRESULT|J00000000001|22|JOURNAL ALREADY WRITTEN\nBALANCE|A00000000001|250000.00|250000.00|0.00|BRL",
      "highlights": [
        "RESULT|J00000000001|22|JOURNAL ALREADY WRITTEN",
        "BALANCE|A00000000001|250000.00|250000.00|0.00|BRL"
      ],
      "highlightLabel": "Second result"
    },
    {
      "id": "transfer",
      "name": "Transfer",
      "file": "harness/differential/golden/transfer.jrn",
      "blurb": "50000.00 moves from A00000000001 to A00000000003 after the opening journals.",
      "input": "# Transfer scenario derived from tests/run.sh (TRANSFER 50000 from A00000000001 to A00000000003).\n# The opening journal seeds A00000000001 with 649000.00 and A00000000003 with 100000.00.\nJRN|J00000000001|T00000000001|OPENING|20261002|TXN|OP01|CORR1|REQ1\nPST|1000|D|749000.00||BRL|INITIAL CASH|20261002\nPST|2000|C|649000.00|A00000000001|BRL|INITIAL DEPOSIT|20261002\nPST|2000|C|100000.00|A00000000003|BRL|INITIAL DEPOSIT|20261002\nJRN|J00000000002|T00000000002|TRANSFER|20261002|TXN|OP01|CORR2|REQ2\nPST|2000|D|50000.00|A00000000001|BRL|TRANSF|20261002\nPST|2000|C|50000.00|A00000000003|BRL|TRANSF|20261002",
      "output": "JOURNAL|J00000000001|T00000000001|OPENING|20261002|TXN|OP01|CORR1|REQ1|3|749000.00|749000.00\nPOSTING|1|1000|D|749000.00||BRL|INITIAL CASH|20261002\nPOSTING|2|2000|C|649000.00|A00000000001|BRL|INITIAL DEPOSIT|20261002\nPOSTING|3|2000|C|100000.00|A00000000003|BRL|INITIAL DEPOSIT|20261002\nRESULT|J00000000001|00|\nBALANCE|A00000000001|649000.00|649000.00|0.00|BRL\nBALANCE|A00000000003|100000.00|100000.00|0.00|BRL\nJOURNAL|J00000000002|T00000000002|TRANSFER|20261002|TXN|OP01|CORR2|REQ2|2|50000.00|50000.00\nPOSTING|1|2000|D|50000.00|A00000000001|BRL|TRANSF|20261002\nPOSTING|2|2000|C|50000.00|A00000000003|BRL|TRANSF|20261002\nRESULT|J00000000002|00|\nBALANCE|A00000000001|599000.00|599000.00|0.00|BRL\nBALANCE|A00000000003|150000.00|150000.00|0.00|BRL",
      "highlights": [
        "BALANCE|A00000000001|599000.00|599000.00|0.00|BRL",
        "BALANCE|A00000000003|150000.00|150000.00|0.00|BRL"
      ],
      "highlightLabel": "Updated balances"
    },
    {
      "id": "unbalanced",
      "name": "Unbalanced",
      "file": "harness/differential/golden/unbalanced.jrn",
      "blurb": "Debit 100.00 against credit 99.00; the posting boundary rejects the journal.",
      "input": "# Unbalanced journal: debit 100.00, credit 99.00.\n# Upstream BGLPST rejects with rc 20 and DEBIT CREDIT MISMATCH.\nJRN|J00000000001|T00000000001|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1\nPST|1000|D|100.00||BRL|UNBALANCED|20261002\nPST|2000|C|99.00|A00000000001|BRL|UNBALANCED|20261002",
      "output": "JOURNAL|J00000000001|T00000000001|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1|2|100.00|99.00\nPOSTING|1|1000|D|100.00||BRL|UNBALANCED|20261002\nPOSTING|2|2000|C|99.00|A00000000001|BRL|UNBALANCED|20261002\nRESULT|J00000000001|20|DEBIT CREDIT MISMATCH\nBALANCE|A00000000001|NONE",
      "highlights": [
        "RESULT|J00000000001|20|DEBIT CREDIT MISMATCH",
        "BALANCE|A00000000001|NONE"
      ],
      "highlightLabel": "Rejected result"
    }
  ]
}
;

window.LEDGERLIFT_DEMO = {
  "generatedAt": "2027-01-01T20:40:16Z",
  "upstreamCommit": "cf9e12b20e3c379d7560561806adc0c11536d3d4",
  "proof": {
    "status": "passed",
    "proved": 1,
    "testedOnly": 8,
    "unknown": 0,
    "properties": [
      {"id": "C1", "status": "proved"},
      {"id": "C2", "status": "tested-only"},
      {"id": "C3", "status": "tested-only"},
      {"id": "C4", "status": "tested-only"},
      {"id": "C5", "status": "tested-only"},
      {"id": "C6", "status": "tested-only"},
      {"id": "S1", "status": "tested-only"},
      {"id": "S2", "status": "tested-only"},
      {"id": "S3", "status": "tested-only"}
    ]
  },
  "mutationSummary": {
    "total": 9,
    "killed": 9,
    "testsFailed": 9,
    "proofFailed": 6,
    "testsOnly": 3
  },
  "mutants": [
    {"id": "C1", "name": "double-entry balance check removed", "testsFailed": true, "proofFailed": true, "killed": true},
    {"id": "C4", "name": "duplicate journal check removed", "testsFailed": true, "proofFailed": true, "killed": true},
    {"id": "C5", "name": "asset/liability sign rule flipped", "testsFailed": true, "proofFailed": true, "killed": true},
    {"id": "C6", "name": "postings log append skipped", "testsFailed": true, "proofFailed": false, "killed": true},
    {"id": "C6", "name": "audit/event emission skipped", "testsFailed": true, "proofFailed": false, "killed": true},
    {"id": "S1", "name": "unauthorized operator allowed", "testsFailed": true, "proofFailed": true, "killed": true},
    {"id": "S3", "name": "amount bound removed", "testsFailed": true, "proofFailed": true, "killed": true},
    {"id": "C7", "name": "invalid transaction state transition allowed", "testsFailed": true, "proofFailed": false, "killed": true},
    {"id": "C8", "name": "interest rounding on ties changed", "testsFailed": true, "proofFailed": true, "killed": true}
  ],
  "benchmark": {
    "profile": "standard",
    "workloadId": "standard-a1000-j100-p5000-s20260101",
    "accounts": "1,000",
    "journals": "100",
    "postings": "5,000",
    "seed": "20260101",
    "measuredRuns": "3",
    "warmupRuns": "1",
    "workloadSha256": "6ff6a32ce80fee62d5e9a19bd89e353d53602831d634a3e7986bcb7a288e5ed0",
    "ratio": "7.44",
    "throughputCobol": "1,505.49",
    "throughputJava": "11,205.36",
    "throughputPct": "+644.3%",
    "p50Cobol": "30.802",
    "p50Java": "0.182",
    "p50Pct": "-99.4%",
    "medianCobol": "3,321.168",
    "medianJava": "446.215",
    "medianPct": "-86.6%",
    "rssCobol": "19,688",
    "rssJava": "63,668",
    "rssPct": "+223.4%",
    "startupCobol": "170.697",
    "startupJava": "246.397",
    "startupPct": "+44.3%",
    "artifactCobol": "142,109",
    "artifactJava": "87,498",
    "artifactPct": "-38.4%",
    "rows": [
      {"label": "Throughput", "unit": "postings/s", "cobol": "1,505.49", "java": "11,205.36", "delta": "+9,699.87 (+644.3%)"},
      {"label": "Median run wall time", "unit": "ms", "cobol": "3,321.168", "java": "446.215", "delta": "-2,874.953 (-86.6%)"},
      {"label": "p50 batch latency", "unit": "ms", "cobol": "30.802", "java": "0.182", "delta": "-30.620 (-99.4%)"},
      {"label": "p95 batch latency", "unit": "ms", "cobol": "42.369", "java": "0.393", "delta": "-41.976 (-99.1%)"},
      {"label": "p99 batch latency", "unit": "ms", "cobol": "45.087", "java": "0.817", "delta": "-44.270 (-98.2%)"},
      {"label": "Peak RSS", "unit": "KB", "cobol": "19,688", "java": "63,668", "delta": "+43,980 (+223.4%)"},
      {"label": "Startup time", "unit": "ms", "cobol": "170.697", "java": "246.397", "delta": "+75.700 (+44.3%)"},
      {"label": "Artifact size", "unit": "bytes", "cobol": "142,109", "java": "87,498", "delta": "-54,611 (-38.4%)"}
    ]
  }
,
  "sourceGroups": [
    {"group": "cobol", "files": 407, "treeSha256": "fd7bdf30e844797a3348cdbb1737294ea579e7c4b043b264f32de20d958a449d"},
    {"group": "java", "files": 39, "treeSha256": "5a4fbb628e05b66da113f08b78fd4abbc29e2969e34c87dc6d4131056e18a961"},
    {"group": "jml", "files": 2, "treeSha256": "f0415ed69844f7a1994d6af76077a949e17daa2291efd1409afc6ad32b2b2d81"},
    {"group": "test_vectors", "files": 4, "treeSha256": "dbe283c0a7df780afea55d06e52c4276e6e1031046c19e85657d9a1394fd9bda"},
    {"group": "harness", "files": 14, "treeSha256": "7c5dd1476a44bf8ac90f2034ab286066d5c99711146320736ac99e45d410b59f"},
    {"group": "tools", "files": 9, "treeSha256": "0660e94e64fc6478c59fa8a03688af38312c16882ad1adef19cb643e7fb3f6c2"}
  ]
};
