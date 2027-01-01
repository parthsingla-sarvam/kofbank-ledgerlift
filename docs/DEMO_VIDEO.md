# LedgerLift two-minute explainer video kit

This kit feeds the Indus / Sarvam Studio **Product Explainer Video** pipeline (or a human editor). It contains the product brief, the upload list, the 2-minute storyboard, and a voiceover script grounded only in committed results.

## Product link

`https://github.com/parthsingla-sarvam/kofbank-ledgerlift`

Local product screens: open `demo/index.html` in a browser. The page has five views (`#story`, `#differential`, `#lab`, `#benchmark`, `#evidence`) and works offline from `file://`.

## Screens to upload

Capture at 1920x1080 from `demo/index.html` and `reports/index.html`:

| Order | Frame | View in `demo/index.html` | What it shows |
|---|---|---|---|
| 1 | `01-story.png` | `#story` | Hero, pipeline, headline metrics, problem/product/wow cards |
| 2 | `02-differential.png` | `#differential` (`Unbalanced` or `Deposit`) | Journal input and COBOL vs Java canonical output, byte-identical |
| 3 | `03-mutation-proof-red.png` | `#lab/0` | Mutation Lab: C1 double-entry removed, tests fail, OpenJML proof turns red |
| 4 | `04-mutation-tests-only.png` | `#lab/3` | Mutation Lab: C6 postings log, tests catch it, proof stays green (honest tests-only) |
| 5 | `05-benchmark.png` | `#benchmark` | 9.79x throughput, -99.6% p50 latency, table and charts |
| 6 | `06-trust.png` | `#evidence` | Proof/test status, mutation evidence, hashed source groups, AI trace |
| 7 | `07-evidence-dashboard.png` | `reports/index.html` | Full evidence report with charts and artifact hashes |

On Windows these frames are generated with Edge headless, for example:

```powershell
& "C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe" --headless=new --disable-gpu --hide-scrollbars `
  --force-prefers-reduced-motion --virtual-time-budget=3000 --window-size=1920,1080 `
  --screenshot="build\demo-video\frames\03-mutation-proof-red.png" `
  "file:///C:/Users/singl/eoy/kofbank/demo/index.html#lab/0"
```

## Ready-to-paste brief for Sarvam Studio Product Explainer Video

**One-liner:** Create a 2-minute 1080p product explainer for LedgerLift, proof-carrying modernization of a real COBOL core banking ledger into pure Java 17.

**Full brief:**

> Build a crisp, confident 2-minute tech product explainer for LedgerLift (dark navy fintech visual style matching the uploaded screens). The problem: core banking still runs on COBOL, and rewriting a ledger by hand risks silent balance and rounding bugs that tests alone cannot rule out. The product: LedgerLift keeps KofBank's real COBOL core (1,627 tests, 0 failures), modernizes the ledger posting path into pure Java 17, proves ledger rules with OpenJML, and checks parity on golden journals so upstream COBOL and Java produce byte-identical canonical output (4/4). The hero moment is the nine-mutant Mutation Lab: when the double-entry balance check is removed, tests fail and the OpenJML proof also turns red. All 9/9 mutants are killed; 6 of 9 are proof-killed, while 3 tests-only mutants are labelled honestly. Show the fixed-seed smoke benchmark: Java delivers 9.79x throughput (14,543.97 vs 1,485.32 postings/s) and 99.6% lower p50 batch latency (0.120 ms vs 29.017 ms), noting it is a smoke profile, not a full-scale claim. Close with the trust layer: S1 authorization and S3 bounds are intentional hardening, CREDCHRG/CREDREF reversal quirk is preserved, evidence is hashed in a manifest, and `make judge` verifies every gate. End with the repository link https://github.com/parthsingla-sarvam/kofbank-ledgerlift and the tagline "LedgerLift: proof-carrying modernization of a real COBOL ledger." Use clean animated recreations of the uploaded screens, large readable text, captions, subtle electronic music, and a warm confident voiceover. Do not invent numbers or claims beyond this brief.

**Do not claim:** full benchmark run, C9 limits modernized, all properties formally proved (only 1 proved; 8 tested-only), or that tests are proofs.

## Storyboard (2:00)

| Time | Scene | Visual / screen | On-screen text | Voiceover |
|---|---|---|---|---|
| 0:00-0:12 | Hook | Frame 1 hero (`01-story.png`) | Modernize COBOL with proofs, not hope. | Core banking still runs on COBOL. Rewriting a ledger by hand is risky: one silent balance bug can cost millions. LedgerLift modernizes a real COBOL ledger with proofs, not hope. |
| 0:12-0:28 | Baseline | Frame 1 pipeline card 01 + simple terminal card: `make test` -> `1,627 passed, 0 failed` | Real KofBank core. 1,627 / 0. | We started with KofBank, a real open-source COBOL core banking system. Its full regression suite still passes: one thousand six hundred twenty-seven tests, zero failures. |
| 0:28-0:44 | Differential parity | Frame 2 (`02-differential.png`), show COBOL and Java outputs side by side | Same journals. Both engines. Zero diff. | Then we replayed the same golden journals through upstream COBOL and our new Java 17 core. Every canonical result and balance line matches byte for byte. Four of four. |
| 0:44-1:00 | Proofs | Frame 1 proofs node or Frame 6 proof pills | OpenJML proves the rules. Labels stay honest. | The posting path is pure Java 17, and OpenJML proves its rules. Double-entry balance is proved end to end, and pure predicates are proved for validation, idempotency, balances, authorization, bounds and rounding. Everything else is labelled tested-only, never proof. |
| 1:00-1:18 | Mutation Lab (wow) | Frame 3 (`03-mutation-proof-red.png`): click C1, Run mutant, tests fail, proof turns red; brief cut to Frame 4 tests-only | Break a rule on purpose. 9/9 killed. 6 proof-killed. | Here is the proof-carrying moment: the mutation gate. We break each rule on purpose. Remove the debit-credit check, and the Java tests fail, but the OpenJML proof also turns red. Nine of nine mutants are killed, and six are caught by proofs. |
| 1:18-1:32 | Benchmark | Frame 5 (`05-benchmark.png`), animate bars 1,485 -> 14,544 | 9.79x throughput. -99.6% p50 latency. | On the fixed-seed smoke workload, the Java core delivers nine point seven nine times the GnuCOBOL throughput and ninety-nine point six percent lower p50 batch latency. Same workload, same machine, raw CSV. |
| 1:32-1:44 | Parity and evidence | Bottom of Frame 2 (hardening cards) then Frame 6 | Intentional differences, documented. Everything hashed. | Every intentional difference is documented: S1 authorization, S3 input bounds, and a preserved CREDCHRG reversal quirk. And the whole release is hashed into an evidence manifest. |
| 1:44-1:56 | Product demo | Quick cuts across Frames 1, 2, 3, 5, 6, then Frame 7 | One command: `make judge` | One command, make judge, runs parity, tests, differential, proofs, mutants, benchmark and evidence checks. The product demo shows the same story live: Story, Differential, Mutation Lab, Benchmark, and Trust. |
| 1:56-2:00 | Close | Repo URL + tagline on dark gradient | github.com/parthsingla-sarvam/kofbank-ledgerlift | LedgerLift: proof-carrying modernization of a real COBOL ledger. Built with Sarvam Code. |

## Voiceover script only (~265 words)

Core banking still runs on COBOL. Rewriting a ledger by hand is risky: one silent balance bug can cost millions. LedgerLift modernizes a real COBOL ledger with proofs, not hope.

We started with KofBank, a real open-source COBOL core banking system. Its full regression suite still passes: one thousand six hundred twenty-seven tests, zero failures.

Then we replayed the same golden journals through upstream COBOL and our new Java 17 core. Every canonical result and balance line matches byte for byte. Four of four.

The posting path is pure Java 17, and OpenJML proves its rules. Double-entry balance is proved end to end, and pure predicates are proved for validation, idempotency, balances, authorization, bounds and rounding. Everything else is labelled tested-only, never proof.

Here is the proof-carrying moment: the mutation gate. We break each rule on purpose. Remove the debit-credit check, and the Java tests fail, but the OpenJML proof also turns red. Nine of nine mutants are killed, and six are caught by proofs.

On the fixed-seed smoke workload, the Java core delivers nine point seven nine times the GnuCOBOL throughput and ninety-nine point six percent lower p50 batch latency. Same workload, same machine, raw CSV.

Every intentional difference is documented: S1 authorization, S3 input bounds, and a preserved CREDCHRG reversal quirk. And the whole release is hashed into an evidence manifest.

One command, make judge, runs parity, tests, differential, proofs, mutants, benchmark and evidence checks. The product demo shows the same story live: Story, Differential, Mutation Lab, Benchmark, and Trust.

LedgerLift: proof-carrying modernization of a real COBOL ledger. Built with Sarvam Code.

## Facts used (all from committed evidence)

- Upstream: KofBank at `cf9e12b20e3c379d7560561806adc0c11536d3d4`, GPL-3.0 fork; baseline 1,627 passed / 0 failed plus concurrency 45 passed / 0 failed.
- Differential: 4 golden journals, `differential finished: 4 passed, 0 failed`.
- Java core: 120 tests.
- Proofs: OpenJML 21.0.30 with pinned Z3 4.16.0; 1 property proved, 8 tested-only; `[openjml] ESC passed`.
- Mutation gate: 9/9 killed; 9/9 tests fail; 6/9 proofs fail (C1, C4, C5, S1, S3, C8); 3 tests-only (C6 postings log, C6 audit/event, C7).
- Benchmark (smoke profile, workload `smoke-a1000-j100-p5000-s20260101`): COBOL 1,485.32 postings/s, Java 14,543.97 postings/s (9.79x); p50 29.017 ms vs 0.120 ms; peak RSS 19,760 KB vs 62,244 KB; generated `2027-01-01T14:50:48Z`.
- Evidence generated `2027-01-01T17:20:47Z`; manifest at upstream `cf9e12b2...`; `make evidence-check` OK.
- All AI-assisted work used Sarvam Code only.
