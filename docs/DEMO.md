# LedgerLift two-minute demo script

Run this script from the repository root (`make demo` prints it). The demo is 2 minutes long, starts at 0:00 and ends at 2:00. Use a large terminal font and have the repository tree open in a second pane. No video is recorded in this repository; this script and `make demo` are the recorded deliverable.

| Time | Command | Expected visual |
|---|---|---|
| 0:00 - 0:12 | Show `README.md`, `cobol/ledger/BGLPST.cbl`, `cobol/transactions/BTXNPOST.cbl` | The real upstream GnuCOBOL KofBank ledger posting path that LedgerLift modernized into Java 17. State the one-line pitch: "LedgerLift: proof-carrying modernization of a real COBOL ledger." |
| 0:12 - 0:28 | `make test` | Upstream COBOL regression suite passes: `1627 passed, 0 failed`, then concurrency `45 passed, 0 failed`. This is the unchanged upstream baseline. |
| 0:28 - 0:44 | `make differential` | The golden journals run through both upstream COBOL `BGLPST` and the Java 17 CLI; every line matches: `differential finished: 4 passed, 0 failed.` |
| 0:44 - 1:00 | `make verify` | OpenJML ESC checks the full proof set from `tools/run-openjml.sh`; the log ends with `[openjml] ESC passed` and no unproven obligations. |
| 1:00 - 1:18 | `make mutants` | The mutation gate seeds nine defects, runs tests and proofs, writes `reports/mutants.json`, and reports all 9 killed. Highlight the caught counts: tests fail on 9/9 mutants, tests alone catch 3/9 (the remaining 6 also fail the OpenJML proofs), tests-plus-proofs catch 9/9, and six mutants have `proof_failed: true` (C1, C4, C5, S1, S3, C8). This is the headline moment: removing the debit/credit check turns the OpenJML proof red. |
| 1:18 - 1:32 | `make bench-smoke` | The fixed-seed smoke workload runs through both GnuCOBOL and Java 17; `reports/bench/raw.csv`, `reports/bench/summary.md`, and `reports/bench/charts/` are refreshed with throughput, p50/p95/p99 latency, peak RSS, startup time, and artifact size for the same workload id. Remind the audience that GnuCOBOL is a reproducible proxy, not IBM Enterprise COBOL on z/OS. |
| 1:32 - 1:44 | `make parity-report` then `make evidence` | `reports/parity.md` lists the S1 authorization guard, S3 input guards, the preserved CREDCHRG/CREDREF reversal quirk, and validation error ordering with old output, new output, reason, and covering test. `make evidence` regenerates `evidence/manifest.json` (upstream commit `cf9e12b2`, hashes of COBOL/Java/JML/test-vector/harness/tooling sources, tool versions, proof and mutation results, benchmark CSV/run/chart hashes, AI trace manifest) and rebuilds the evidence dashboard `reports/index.html`. |
| 1:44 - 1:56 | Open `demo/index.html` (Product demo), click `C1` and `Run mutant again`, then show `make judge` | The product frontend is the visual centerpiece: Story pipeline, Differential parity (COBOL and Java side by side, byte-identical), Mutation Lab (select `C1 double-entry balance check removed`; tests fail and the OpenJML proof turns red), Benchmark, and Trust views. `reports/index.html` is the full evidence report behind it; `make judge` prints the PASS/FAIL scorecard and restores the committed bundle. |
| 1:56 - 2:00 | Show the repository URL and `README.md` | Close with the repository URL and the tagline: "LedgerLift: proof-carrying modernization of a real COBOL ledger." |

## Recording the two-minute video

1. Record at 1080p with large terminal and browser fonts, and add captions for each step. Rehearse once and keep a backup recording.
2. Run from a POSIX shell: Linux, WSL2 Ubuntu, or GitHub Codespaces. On Ubuntu install GnuCOBOL (`sudo apt-get install -y gnucobol make gcc default-jdk maven unzip curl`); `tools/run-openjml.sh` downloads OpenJML 21.0.30 and the pinned Z3 4.16.0 on the first `make verify`.
3. Warm the gates once before recording (`make test`, `make differential`, `make verify`, `make mutants`) so build artifacts and downloads exist. The real commands take longer than their slots live (about 1.5 min for `make test`, 30 s for `make verify`, 4 min for `make mutants`, 1.5 min for `make bench-smoke`, 8 min for `make judge`); record each command, then speed up or trim the footage between the command start and its summary lines so the final video is 2:00.
4. Open `demo/index.html` in a browser for the product tour at 1:44: Story, Differential parity, Mutation Lab, Benchmark, and Trust. The page loads only local `demo/demo-data.js` and has no server or network dependency. `reports/index.html` remains the full evidence report, and `make demo-page` / `make dashboard` regenerate the two pages at any time.
5. On Windows/MSYS, the dashboard, `make verify`, `make mutants`, `make bench-smoke`, `make evidence`, and `make demo` work when the local JDK, Maven, GnuCOBOL, and OpenJML paths are configured, but `make build` (and therefore `make test`, `make differential`, and `make judge`) needs POSIX `dlfcn.h` and `diff`, so use Linux, WSL2, or Codespaces for the full sequence.

## Notes for the presenter

- `make judge` runs the gates, restores the committed reports and evidence bundle, and then runs the evidence staleness check, so the last visual is a clean PASS scorecard and the working tree stays clean.
- `make evidence-check` can be shown separately if time allows: it passes on the current tree and fails when any hashed source file is modified.
- The headline moment is the mutation matrix in the dashboard: six of nine mutants fail the OpenJML proofs, including the double-entry balance check.
- All AI-assisted work used Sarvam Code only; see `docs/AI_USAGE.md`. No video file is committed to the repository.
- For an AI-generated explainer video (Indus / Sarvam Studio Product Explainer Video), use the brief, storyboard, voiceover script, and 1080p screen list in `docs/DEMO_VIDEO.md`.
