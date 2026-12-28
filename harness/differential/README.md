# Differential harness

Compares the upstream KofBank COBOL posting path with the Java 17 posting core
on the same golden journals.

## Layout

- `run.sh`: builds or reuses `build/bank`, compiles `upstream_driver.cbl`, runs
  each golden journal through upstream COBOL and the Java CLI, and diffs the
  canonical outputs.
- `upstream_driver.cbl`: thin COBOL driver that reads a golden journal file and
  calls the upstream `BGLPST` module built by `make build`.
- `golden/*.jrn`: golden journal inputs derived from `tests/run.sh`.

## Prerequisites

- GnuCOBOL 3.2 (`cobc`), `make`, `bash`, `diff`, `sed`, `tr`
- Java 17 and the Java posting CLI for the comparison side

## Run

```bash
bash harness/differential/run.sh
```

The script uses `build/bank` if it exists; otherwise it runs `make build`.
Before each golden file it resets `var/` and initializes the chart of accounts
with `build/bank` (`ledger.init`). The upstream driver then calls `BGLPST` from
`build/` with `BANK_HOME` and `COB_LIBRARY_PATH` set to the repository root and
`build/`.

Override the Java command (the value is split on whitespace, so use a wrapper
script if arguments need quoting):

```bash
JAVA_CMD="java -cp java/target/classes io.ledgerlift.cli.PostingCli" \
  bash harness/differential/run.sh
```

Run only the upstream COBOL side (useful while the Java CLI is being built):

```bash
bash harness/differential/run.sh --upstream-only
```

Run specific golden files:

```bash
bash harness/differential/run.sh harness/differential/golden/deposit.jrn
```

Exit codes: `0` all golden files match, `1` at least one canonical output
differs, `2` harness or CLI error (for example the Java CLI is not available).

## Golden journal input format

Pipe-delimited text, UTF-8, one record per line. Blank lines and lines starting
with `#` are ignored. A file contains one or more journals; each journal starts
with a `JRN` line followed by one or more `PST` lines.

```
JRN|<journalId>|<txnId>|<type>|<bizDate>|<channel>|<operator>|<corr>|<request>
PST|<glCode>|<dc>|<amount>|<entity>|<currency>|<description>|<valueDate>
```

`JRN` fields:

| Field | Width | Notes |
|---|---|---|
| `journalId` | 20 | Unique journal identifier, e.g. `J00000000001` |
| `txnId` | 24 | Transaction identifier, e.g. `T00000000001` |
| `type` | 8 | Journal type, e.g. `DEPOSIT`, `TRANSFER`, `OPENING` |
| `bizDate` | 8 | Business date, `YYYYMMDD` |
| `channel` | 8 | Originating channel, e.g. `TXN` |
| `operator` | 12 | Operator identifier, e.g. `OP01` |
| `corr` | 24 | Correlation identifier |
| `request` | 24 | Request identifier |

`PST` fields:

| Field | Width | Notes |
|---|---|---|
| `glCode` | 10 | Chart-of-accounts code, e.g. `1000`, `2000` |
| `dc` | 1 | `D` for debit, `C` for credit |
| `amount` | decimal | Positive amount with two fraction digits, e.g. `250000.00` |
| `entity` | 20 | Account identifier, or empty for the contra leg |
| `currency` | 3 | Currency code, e.g. `BRL` |
| `description` | 40 | Posting description |
| `valueDate` | 8 | Value date, `YYYYMMDD` |

The format maps directly to the upstream `BKJRNP` and `BKPSTT` copybooks and to
the Java `Journal` and `Posting` records. Amounts are converted to integer paise
by the Java CLI.

## Canonical output format

Both sides emit the same pipe-delimited lines, in input order, with no
timestamps, paths, or padding. For each submitted journal:

```
JOURNAL|<journalId>|<txnId>|<type>|<bizDate>|<channel>|<operator>|<corr>|<request>|<count>|<debitTotal>|<creditTotal>
POSTING|<seq>|<glCode>|<dc>|<amount>|<entity>|<currency>|<description>|<valueDate>
...
RESULT|<journalId>|<rc>|<msg>
BALANCE|<entity>|<ledger>|<available>|<blocked>|<currency>
...
```

- `JOURNAL` echoes the submitted header with the posting count and the debit and
  credit totals computed from the submitted postings.
- `POSTING` lines echo the submitted postings in order with a 1-based sequence.
- `RESULT` carries the posting core return code and message. `00` is accepted,
  `20` is rejected, `22` is a duplicate journal. The message is empty for `00`,
  so the line ends with a trailing `|`.
- `BALANCE` lines are emitted for each distinct non-empty entity in the journal,
  in first-appearance order, after the posting call. If no balance record exists
  for the entity, the line is `BALANCE|<entity>|NONE`.
- Amounts are formatted with two fraction digits and no thousands separators.
  Fields are trimmed of leading and trailing spaces.

## Java CLI contract

The harness invokes the configured Java command with the golden journal file
path as its single argument:

```bash
java -cp java/target/classes io.ledgerlift.cli.PostingCli <golden-file>
```

The CLI must:

- Read the golden journal file and process journals in order.
- Keep in-memory state for the run: the chart of accounts from `etc/chart.cfg`,
  seen journal IDs, and account balances.
- Validate postings in upstream `BGLPST` order: posting count 1 to 50, known GL
  code, debit/credit flag `D` or `C`, positive amount, then debit total equals
  credit total, then duplicate journal ID.
- Return `20` with the upstream messages (`INVALID POSTING COUNT`,
  `UNKNOWN GL ACCOUNT`, `INVALID DEBIT CREDIT`, `AMOUNT MUST BE POSITIVE`,
  `DEBIT CREDIT MISMATCH`) and `22` with `JOURNAL ALREADY WRITTEN` for a
  duplicate journal ID.
- On acceptance, update balances with the upstream sign rules: asset (`A`)
  credits and liability (`L`) debits are negative; all other postings are
  positive for debits and negative for credits. Available equals ledger minus
  blocked, and blocked stays zero. Currency is set from the first posting that
  creates the balance and retained on later updates.
- Write the canonical output lines to stdout and exit `0` when the file was
  processed, regardless of whether individual journals were accepted or
  rejected. A non-zero exit is treated as a CLI failure by the harness.

## Golden files

- `deposit.jrn`: opening journal plus a `DEPOSIT` of `250000.00`, derived from
  the deposit flow in `tests/run.sh`; final balance `750000.00`.
- `transfer.jrn`: opening journal plus a `TRANSFER` of `50000.00` from
  `A00000000001` to `A00000000003`, derived from the transfer flow in
  `tests/run.sh`; final balances `599000.00` and `150000.00`.
- `unbalanced.jrn`: debit `100.00` against credit `99.00`; upstream rejects with
  `20` and `DEBIT CREDIT MISMATCH` and leaves balances unchanged.
- `duplicate.jrn`: the same journal ID submitted twice; the first is accepted
  and the second is rejected with `22` and `JOURNAL ALREADY WRITTEN` without
  double posting.

## Limitations

- The Java CLI is not implemented yet. The default run exits `2` with a clear
  message until `io.ledgerlift.cli.PostingCli` exists; use `--upstream-only` to
  verify the COBOL side.
- The upstream side calls `BGLPST` directly through `upstream_driver.cbl`
  instead of driving `build/bank` transaction commands. This keeps the input
  format identical on both sides and lets the harness cover unbalanced and
  duplicate journals that the transaction CLI cannot produce.
- Upstream `BGLPST` does not short-circuit its posting validation loop, so the
  last validation error wins. The Java `PostingValidator` currently
  short-circuits on the first error. The golden files contain at most one
  validation error per journal, so this difference is not exercised yet.
- The harness compares posting validation, duplicate detection, balance updates,
  and canonical journal output. It does not compare audit, events, idempotency
  records, locks, or crash recovery.
- The harness is not wired into `make` or CI; the task scope excludes editing
  `Makefile` and `.github/workflows/`.
