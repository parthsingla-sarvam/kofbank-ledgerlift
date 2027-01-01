# LedgerLift two-minute demo script

Run this script from the repository root (`make demo` prints it). The demo is 2:00 long, from 0:00 to 2:00. It is built as four hooks: a cold open, a tension turn, a visual payoff, and a one-command close.

## Story spine

| Hook | Time | Question it plants | Where it pays off |
|---|---|---|---|
| Cold open | 0:00 | "1,627 passing tests. Is that enough to prove a rewrite is safe?" | Mutation gate at 1:00 |
| Tension | 0:12 | "Keep the old system honest while replacing its engine." | Differential parity at 0:28 |
| Reveal | 0:44 | "What if the proof checker catches what tests cannot see?" | Proof turns red at 1:00 |
| Close | 1:44 | "Can one command re-verify the whole release?" | `make judge` and product demo |

## The 2:00 script

| Time | Command / visual | Expected visual | Spoken line |
|---|---|---|---|
| 0:00 - 0:12 | Show `README.md`, `cobol/ledger/BGLPST.cbl`, `cobol/transactions/BTXNPOST.cbl` | The real upstream KofBank COBOL posting path. | "KofBank's ledger passes 1,627 tests. Is that enough to prove a rewrite is safe? LedgerLift's answer is no — and that is the point." |
| 0:12 - 0:28 | `make test` | Upstream COBOL regression suite: `1627 passed, 0 failed`; concurrency `45 passed, 0 failed`. | "First, lock the floor. The real COBOL core stays intact: 1,627 tests pass, plus 45 concurrency checks. Every change from here is measured against this baseline." |
| 0:28 - 0:44 | `make differential` | Golden journals run through upstream COBOL `BGLPST` and the Java 17 CLI: `differential finished: 4 passed, 0 failed.` | "Next, replace the engine without changing the output. Deposit, transfer, duplicate and unbalanced journals run through both COBOL and Java, and every canonical result and balance line matches byte-for-byte." |
| 0:44 - 1:00 | `make verify` | OpenJML ESC with pinned Z3 4.16.0; log ends `[openjml] ESC passed (4 files)`. | "Now bring in the proof checker. OpenJML verifies contracts across all nine ledger rules — with double-entry balance proved end-to-end." |
| 1:00 - 1:18 | `make mutants` | Nine seeded defects; `9/9 killed`, `6/9 proofs fail`, `3/9 tests-only`; C1 turns the proof red. | "Here is the moment tests alone cannot deliver. We break every rule on purpose. All nine mutants are killed, and six also fail the OpenJML proof — including the double-entry balance check." |
| 1:18 - 1:32 | `make bench-run` | Refreshed `raw.csv`, `summary.md`, and charts: COBOL 1,505.49 vs Java 11,205.36 postings/s; p50 30.802 vs 0.182 ms; p95 42.369 vs 0.393 ms; p99 45.087 vs 0.817 ms. | "Proof-carrying does not mean slow. On the same fixed-seed workload and same machine, the Java core delivers 7.44 times the throughput and 99.4 percent lower p50 batch latency." |
| 1:32 - 1:44 | `make parity-report`, then `make evidence` | `reports/parity.md` lists S1 authorization, S3 bounds, the preserved CREDCHRG/CREDREF reversal quirk, and validation error ordering. `evidence/manifest.json` is regenerated with source, report, and chart hashes. | "Every difference is deliberate and documented: explicit S1 authorization and S3 input bounds, plus the preserved upstream reversal quirk. Then the entire release is sealed into a hashed evidence manifest." |
| 1:44 - 1:56 | Open `demo/index.html`, select `C1`, click `Run mutant again`; then show `make judge` | Mutation Lab shows tests fail and the OpenJML proof turn red. `make judge` prints the PASS/FAIL scorecard with evidence links. | "Here it is live: the product demo runs the same story. Select C1, run the mutant, and the proof turns red. One command, `make judge`, re-runs every gate and prints a PASS scorecard." |
| 1:56 - 2:00 | Show the repository URL and `README.md` | `https://github.com/parthsingla-sarvam/kofbank-ledgerlift` | "LedgerLift: proof-carrying modernization of a real COBOL ledger." |

## Delivery notes

- **Cold open:** start on the 1,627-test number, pause, then land "Is that enough?" Do not read a feature list first.
- **Tension:** slow down on "both engines, same output" and point at the `differential finished: 4 passed, 0 failed.` line.
- **Payoff:** click `Run mutant again` in the demo, then stop talking for one beat while the proof status flips red.
- **Callback:** before the benchmark numbers, say "Remember the 1,627 tests? Here is what they could not show you." Then show the proof-killed mutants.
- **Close:** end on the tagline and the repository URL; leave the dashboard on screen for two seconds.
- **Captions and recording:** record at 1080p with large terminal and browser fonts, caption each step, rehearse once, and keep a backup recording.

## Before recording

1. Use a POSIX shell: Linux, WSL2 Ubuntu, or GitHub Codespaces. On Ubuntu install GnuCOBOL (`sudo apt-get install -y gnucobol make gcc default-jdk maven unzip curl`); `tools/run-openjml.sh` downloads OpenJML 21.0.30 with pinned Z3 4.16.0 on the first `make verify`.
2. Warm the gates once (`make test`, `make differential`, `make verify`, `make mutants`, `make bench-run`) so build artifacts and solver downloads exist before recording.
3. The real commands take longer than their slots live (about 1.5 min for `make test`, 30 s for `make verify`, 4 min for `make mutants`, 1 min for `make bench-run`, 8 min for `make judge`); record each command and speed up or cut between the command start and its summary lines so the final edit is exactly 2:00.
4. Open `demo/index.html` directly in a browser for the product tour at 1:44. It is a single offline page: Story, Differential parity, Mutation Lab, Benchmark, and Trust. `reports/index.html` is the full evidence report behind it; `make demo-page` and `make dashboard` regenerate both.
5. For an AI-generated explainer video, use the brief, storyboard, voiceover script, and 1080p screen list in `docs/DEMO_VIDEO.md`.
6. All AI-assisted work used Sarvam Code only; see `docs/AI_USAGE.md`. No video file is committed to the repository.
