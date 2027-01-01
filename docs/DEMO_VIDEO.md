# LedgerLift two-minute explainer video kit

This kit drives the Indus / Sarvam Studio **Product Explainer Video** pipeline (or a human editor). It contains the product brief, the upload list, a hook-driven 2:00 storyboard, and a voiceover script grounded in the committed benchmark, proofs, mutation gate, and evidence bundle.

## Product link

`https://github.com/parthsingla-sarvam/kofbank-ledgerlift`

Local product screens: open `demo/index.html` in a browser. The page has five views (`#story`, `#differential`, `#lab`, `#benchmark`, `#evidence`) and runs offline from `file://`.

## Screens to upload

Capture at 1920x1080 from `demo/index.html` and `reports/index.html`:

| Order | Frame | View | What it shows |
|---|---|---|---|
| 1 | `01-story.png` | `#story` | Hero, pipeline, headline metrics, risk/approach/edge cards |
| 2 | `02-differential.png` | `#differential` | Journal input and COBOL vs Java canonical output, byte-identical |
| 3 | `03-mutation-proof-red.png` | `#lab/0` | Mutation Lab: C1 double-entry removed, tests fail, OpenJML proof turns red |
| 4 | `04-mutation-tests-only.png` | `#lab/3` | Mutation Lab: C6 postings log, tests kill it, proof stays green |
| 5 | `05-benchmark.png` | `#benchmark` | 7.44x throughput, -99.4% p50 latency, table and charts |
| 6 | `06-trust.png` | `#evidence` | Proof and test coverage, mutation evidence, hashed source groups, AI trace |
| 7 | `07-evidence-dashboard.png` | `reports/index.html` | Full evidence report with charts and artifact hashes |

On Windows the frames are generated with Edge headless:

```powershell
& "C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe" --headless=new --disable-gpu --hide-scrollbars `
  --force-prefers-reduced-motion --virtual-time-budget=3000 --window-size=1920,1080 `
  --screenshot="build\demo-video\frames\03-mutation-proof-red.png" `
  "file:///C:/Users/singl/eoy/kofbank/demo/index.html#lab/0"
```

## Ready-to-paste brief for Sarvam Studio Product Explainer Video

**One-liner:** Create a 2-minute 1080p product explainer for LedgerLift, proof-carrying modernization of a real COBOL core banking ledger into pure Java 17.

**Full brief:**

> Create a crisp 2-minute 1080p product explainer for LedgerLift in a light editorial fintech style matching the uploaded screens (warm off-white background, navy ink, serif headlines, restrained green and red status accents). Open with a cold-open hook: "KofBank's COBOL ledger passes 1,627 tests. Is that enough to prove a rewrite is safe?" Reveal that the answer is no, and that LedgerLift changes the ending by making a COBOL modernization proof-carrying. Structure the film in four acts with on-screen act cards. Act 1 — Keep the floor: KofBank's real COBOL core stays intact with 1,627 tests passing and 45 concurrency checks passing. Act 2 — Replace the engine without changing the output: golden journals run through upstream COBOL and the Java 17 core and match byte-for-byte (4/4); then OpenJML verifies 27 proof obligations with zero invalid, including double-entry balance proved end-to-end. Act 3 — The proof-carrying moment: in the Mutation Lab we break every ledger rule on purpose; all 9/9 seeded mutants are killed, and 6 of them also fail the OpenJML proof, including C1 double-entry balance where the proof visibly turns red. Act 4 — Impact and trust: on the fixed-seed benchmark the Java 17 core delivers 7.44x throughput (11,205.36 vs 1,505.49 postings/s) and 99.4% lower p50 batch latency (0.182 ms vs 30.802 ms); intentional hardening S1 authorization and S3 bounds are documented, the upstream CREDCHRG/CREDREF reversal quirk is preserved, the evidence bundle is hashed, and one command — make judge — re-runs every gate. Close on the repository link https://github.com/parthsingla-sarvam/kofbank-ledgerlift and the tagline "LedgerLift: proof-carrying modernization of a real COBOL ledger." Use smooth animated recreations of the uploaded screens, large readable typography, captions, subtle electronic music, and a warm confident voiceover. Stay strictly with the figures in this brief.

## Hook-driven storyboard (2:00)

| Time | Act / hook | Visual / screen | On-screen text | Voiceover |
|---|---|---|---|---|
| 0:00-0:12 | Cold open | Frame 1 hero, slow push-in on headline | Modernize COBOL with proofs, not hope. | KofBank's COBOL ledger passes one thousand six hundred twenty-seven tests. Is that enough to prove a rewrite is safe? No. And that is exactly the point. |
| 0:12-0:28 | Act 1: Keep the floor | Pipeline card 01; terminal line `make test` -> `1627 passed, 0 failed` | The baseline stays intact. | First, we lock the floor. The real COBOL core stays intact: one thousand six hundred twenty-seven tests pass, plus forty-five concurrency checks. |
| 0:28-0:44 | Act 2: Same output, new engine | Frame 2, COBOL and Java panes side by side | Same journals. Both engines. Zero diff. | Next, we replace the engine without changing the output. Golden journals run through both COBOL and Java, and every result and balance line matches byte-for-byte. Four of four. |
| 0:44-1:00 | Act 2 payoff: the solver | Frame 6 proof pills, then back to Frame 1 proofs node | OpenJML: 27 obligations, zero invalid. | Then we bring in the proof checker. OpenJML verifies twenty-seven obligations with zero invalid — and proves double-entry balance end to end. |
| 1:00-1:18 | Act 3: The proof-carrying moment | Frame 3: select C1, run mutant; tests fail, proof turns red; quick cut to Frame 4 | 9/9 mutants killed. 6 fail the proof. | Here is the moment tests alone cannot deliver. We break every rule on purpose. All nine mutants are killed, and six also fail the OpenJML proof, including the double-entry balance check. Watch the proof turn red. |
| 1:18-1:32 | Act 4: Impact | Frame 5, animate bars 1,505 -> 11,205 | 7.44x throughput. -99.4% p50 latency. | Proof-carrying does not mean slow. On the same fixed-seed workload and the same machine, Java delivers seven point four four times the throughput and ninety-nine point four percent lower p50 batch latency. |
| 1:32-1:44 | Act 4: Trust | Frame 2 hardening cards, then Frame 6 | Deliberate differences. Hashed evidence. | Every difference is deliberate and documented: explicit authorization and input bounds, plus the preserved upstream reversal quirk. Then the whole release is sealed into a hashed evidence manifest. |
| 1:44-1:56 | Close: one command | Quick cuts across Frames 1, 2, 3, 5, 6, then Frame 7 | One command: `make judge` | One command, make judge, re-runs parity, tests, differential, proofs, mutants, benchmark, and evidence checks. Everything you just saw is verifiable in one shot. |
| 1:56-2:00 | Closing card | Repo URL + tagline on warm off-white | github.com/parthsingla-sarvam/kofbank-ledgerlift | LedgerLift: proof-carrying modernization of a real COBOL ledger. |

## Voiceover script only (~255 words)

KofBank's COBOL ledger passes one thousand six hundred twenty-seven tests. Is that enough to prove a rewrite is safe? No. And that is exactly the point.

LedgerLift makes a COBOL modernization proof-carrying.

First, we lock the floor. The real COBOL core stays intact: one thousand six hundred twenty-seven tests pass, plus forty-five concurrency checks.

Next, we replace the engine without changing the output. Golden journals run through both COBOL and Java, and every result and balance line matches byte-for-byte. Four of four.

Then we bring in the proof checker. OpenJML verifies twenty-seven obligations with zero invalid, and proves double-entry balance end to end.

Here is the moment tests alone cannot deliver. We break every rule on purpose. All nine mutants are killed, and six also fail the OpenJML proof, including the double-entry balance check. Watch the proof turn red.

Proof-carrying does not mean slow. On the same fixed-seed workload and the same machine, Java delivers seven point four four times the throughput and ninety-nine point four percent lower p50 batch latency.

Every difference is deliberate and documented: explicit authorization and input bounds, plus the preserved upstream reversal quirk. Then the whole release is sealed into a hashed evidence manifest.

One command, make judge, re-runs parity, tests, differential, proofs, mutants, benchmark, and evidence checks. Everything you just saw is verifiable in one shot.

LedgerLift: proof-carrying modernization of a real COBOL ledger.

## Facts used (from committed evidence)

- Upstream: KofBank at `cf9e12b20e3c379d7560561806adc0c11536d3d4`, GPL-3.0 fork; baseline 1,627 passed / 0 failed plus concurrency 45 passed / 0 failed.
- Differential: 4 golden journals, `differential finished: 4 passed, 0 failed`.
- Java core: 120 tests.
- Proofs: OpenJML 21.0.30 with pinned Z3 4.16.0; 27 obligations validated, 0 invalid; 9 ledger rules under JML contract (double-entry proved end-to-end, remaining rules combine proved pure predicates with named tests); `[openjml] ESC passed`.
- Mutation gate: 9/9 mutants killed; 9/9 tests fail; 6/9 also fail OpenJML proofs (C1, C4, C5, S1, S3, C8); 3 caught by tests alone (C6 postings log, C6 audit/event, C7).
- Benchmark (standard profile, workload `standard-a1000-j100-p5000-s20260101`, 1,000 accounts, 100 journals, 5,000 postings, seed 20260101): COBOL 1,505.49 postings/s, Java 11,205.36 postings/s (7.44x); p50 30.802 ms vs 0.182 ms (-99.4%); p95 42.369 ms vs 0.393 ms; p99 45.087 ms vs 0.817 ms; peak RSS 19,688 KB vs 63,668 KB; generated `2027-01-01T19:48:58Z`.
- Evidence: manifest at upstream `cf9e12b2...`; `make evidence-check` passes in CI on every push.
- All AI-assisted work used Sarvam Code only.
