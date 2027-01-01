# LedgerLift: proof-carrying modernization of KofBank's COBOL posting engine

**Track:** Serious business  
**Approach:** Fork an existing open-source COBOL banking repository, understand its business logic, modernize a substantial component into Java 17, formally verify correctness and security properties, and benchmark both implementations.  
**Deadline:** Working repo and 2-minute demo by 3 Jan.

## 1. Decision

Do not build a synthetic COBOL banking system. Use a real open-source COBOL banking repository, fork it, and modernize a central component.

**Primary repository:** `melmonfre/kofbank`  
**URL:** https://github.com/melmonfre/kofbank  
**License:** GNU GPL v3.0  
**Why it fits:** GnuCOBOL-based, modular COBOL core, existing tests, ADRs, copybooks, and real banking domains: ledger, transactions, interest, limits, payments, reconciliation, and end-of-day batch. It builds locally with `make build` and `make test`.

**Fallback repository:** `aws-samples/aws-mainframe-modernization-carddemo`  
**URL:** https://github.com/aws-samples/aws-mainframe-modernization-carddemo  
**License:** Apache-2.0  
**Why fallback:** Larger, well-known mainframe card demo with CICS, VSAM, and JCL. Use only if KofBank cannot be built reliably in the time available.

**Rejected repositories:** `seyhunak/mainframe-bank` and `JoseCampos777/cobol-core-banking` have no clear license. Do not fork unlicensed code for a public submission.

## 2. Repository selection scorecard

| Repository | License | Size | Fit | Decision |
|---|---|---:|---|---|
| `melmonfre/kofbank` | GPL-3.0 | 676 KB | GnuCOBOL, tests, ADRs, ledger, transactions, interest, limits, payments, batch | Primary |
| `aws-samples/aws-mainframe-modernization-carddemo` | Apache-2.0 | 5,019 KB | Mainframe card demo, CICS/VSAM/JCL, large and realistic | Fallback |
| `seyhunak/mainframe-bank` | None listed | 174 KB | Good domain shape, but no license | Reject |
| `JoseCampos777/cobol-core-banking` | None listed | Small | Interest demo, no clear license | Reject |

KofBank is recent, but it has the right ingredients for a 6-day fork-and-modernize sprint: a real COBOL core, existing regression tests, architecture decision records, and a local GnuCOBOL build.

## 3. Fork and baseline

1. Fork `melmonfre/kofbank` to your GitHub account.
2. Pin the upstream commit SHA in `docs/UPSTREAM.md`.
3. Add the original repository as the `upstream` remote.
4. Run `make build` and `make test` in an Ubuntu container with GnuCOBOL.
5. Record baseline pass/fail counts, runtime, and any environment gaps.
6. Read the ADRs that define the business contracts:
   - `adr/0003-journal-first.md`
   - `adr/0004-idempotency.md`
   - `adr/0012-transaction-lifecycle.md`
   - `adr/0016-production-boundary-contract.md`
   - `adr/0017-operations-hardening-control-plane.md`
7. Map the business logic before writing Java:
   - Transaction types in `BTXNPOST`: `DEPOSIT`, `WITHDRAW`, `TRANSFER`, `FEE`, `CREDDISB`, `CREDREPY`, `CREDFEE`, `CREDWOFF`, `CREDCHRG`, `CREDREF`, `SPLITPIX`, `PIXOUT`, `PIXIN`.
   - GL codes and double-entry mapping.
   - Journal-first persistence and recovery.
   - Idempotency and replay behavior.
   - Transaction lifecycle states: `CR`, `VA`, `AU`, `PO`, `ST`, `CP`, `RJ`, `CN`, `RT`, `RV`.
   - Limits, interest, reconciliation, and audit/event emission.
8. Keep GPL-3.0 compliance: retain the license, mark modifications, publish the fork source, and preserve upstream notices.

## 4. Modernization target

Modernize the **ledger posting path**, not the whole bank.

**P0 component:** `BTXNPOST` + `BGLPST` + the idempotency guard in `BTXNLFC`.

| Upstream file | Responsibility | Java target |
|---|---|---|
| `cobol/transactions/BTXNPOST.cbl` | Maps transaction types and reversals to double-entry postings | `TransactionPostingMapper` |
| `cobol/ledger/BGLPST.cbl` | Validates postings, checks duplicate journal, writes journal first, updates balances, appends postings log | `PostingEngine`, `LedgerState`, `Journal` |
| `cobol/transactions/BTXNLFC.cbl` | Request fingerprint, idempotency, replay, audit/event emission, mark complete or fail | `IdempotencyGuard`, `AuditSink` |
| `copybooks/BKJRNP.cpy`, `BKPSTT.cpy`, `BTXNPSP.cpy` | Record contracts | Java records and adapters |

**Java design**

- `core/`: pure Java 17 domain logic. No HTTP, no database, no clock, no randomness.
- `adapters/`: COBOL file and indexed-dataset adapters, CLI, optional HTTP service.
- `oracle/`: upstream COBOL build and differential runner.
- `harness/`: benchmark runner and mutation runner.
- `reports/`: proof results, mutation results, benchmark CSV, charts, evidence manifest.

**Substantial scope**

The component covers transaction-to-posting mapping, posting validation, double-entry balance, journal-first persistence, balance updates, idempotency, replay, audit/event emission, and file adapters. It is central to the bank and large enough to be a real modernization, not a toy function.

**P1 extensions**

- `BTXNSTT` transaction lifecycle state machine.
- `BINT` interest accrual, compounding, and fee calculation.
- `BLIM` limit check, consume, and release.

## 5. Correctness and security properties

Freeze this list before writing Java.

| ID | Priority | Property | Upstream source | Evidence |
|---|---|---|---|---|
| C1 | P0 | Double-entry balance: every accepted journal has sum of debits equal to sum of credits; otherwise rejected | `BGLPST` `VALIDATE-BALANCE` | JML/OpenJML, tests |
| C2 | P0 | Posting validation: count 1 to 50, positive amount, valid GL, valid debit/credit; invalid input leaves state unchanged | `BGLPST` `VALIDATE-POSTINGS` | JML/OpenJML, tests |
| C3 | P0 | Journal-first atomicity: journal is persisted before balances; failed post leaves no partial balance updates; replay recovers | ADR 0003, `BGLPST` | JML state transition, crash tests |
| C4 | P0 | Idempotency: same request or journal ID returns stored result and never double posts | ADR 0004, `BTXNLFC`, `BGLPST` `CHECK-DUPLICATE` | JML/OpenJML, replay tests |
| C5 | P0 | Balance update correctness: asset and liability sign rules are correct; available equals ledger minus blocked; sequence increments once per posting | `BGLPST` `UPDATE-ONE-BALANCE` | JML/OpenJML, tests |
| C6 | P0 | Posting and audit completeness: every accepted journal writes one posting line per posting and one audit/event; no posting without journal | `BGLPST` `APPEND-POSTINGS`, `BTXNLFC` `EMIT-AUDIT` and `EMIT-EVENT` | JML/OpenJML, integration tests |
| S1 | P0 | Authorization and operator identity: privileged posting requires an operator and allowed role; audit includes operator; unauthorized request leaves state unchanged | Gap in upstream `BGLPST`; add Java boundary guard | JML/OpenJML, auth tests |
| S2 | P0 | Replay and payload mismatch: same request ID with a different payload is rejected | `BTXNLFC` `WS-FMISMATCH` | JML/OpenJML, tests |
| S3 | P0 | Input safety: malformed, overflow, or out-of-range input is rejected with no state change | Copybooks and validation paths | JML/fuzz tests |
| C7 | P1 | Transaction lifecycle: only allowed state transitions are accepted; invalid transitions are rejected | `BTXNSTT`, ADR 0012 | JML/OpenJML |
| C8 | P1 | Interest correctness: accrual, compounding, fee bounds, rounding, and overflow behavior | `BINT`, `tests/test_bint.sh` | JML/OpenJML, tests |
| C9 | P1 | Limit correctness: no over-limit consumption; release floors at zero; available equals limit minus used | `BLIM`, `tests/test_blim.sh` | JML/OpenJML, tests |

**Important finding to highlight:** upstream `BGLPST` does not itself enforce operator authorization. It relies on the surrounding transaction and control-plane layers. The Java modernization adds an explicit authorization guard and proves that unauthorized requests cannot mutate state. Document this as a security hardening, not as a pre-existing upstream guarantee.

**Proof boundary and honesty**

- Verified: pure Java core logic under stated preconditions.
- Not verified: COBOL upstream, file parsing, indexed storage, CLI, HTTP, identity adapter, deployment.
- We do not claim full-system verification, RBI compliance, or zero bugs.
- Out-of-range amounts are rejected at the boundary. The verified core handles bounded retail amounts.

## 6. Formal verification plan

Use JML contracts in the Java source and OpenJML as the proof checker.

- Pin a Java LTS version supported by the pinned OpenJML release. Start with Java 17 for compatibility.
- Pin OpenJML and Z3 versions in `tools/versions.env` and the Docker image.
- Run `openjml -esc` in CI. Treat any unproven obligation as a failure.
- Run `openjml -rac` during tests to catch contract violations at runtime.
- Keep the verified core free of streams, lambdas, reflection, and `BigDecimal` where the prover struggles. Use `long` paise with explicit bounds.
- Specify rounding as a pure helper with a mathematical postcondition, then prove the calculator that calls it.
- Use arrays or simple collections in the verified model so loop invariants are tractable.

**Spec mining from the real repo**

- Feed COBOL paragraphs and ADRs to Sarvam Code and ask for candidate invariants and JML contracts.
- Human-review every proposed spec.
- Prove it, then mutation-test it.
- Reject any spec that does not match upstream behavior or documented hardening.

This is a stronger AI story than translation: the AI helps extract business contracts from a real legacy codebase, while the proof checker and mutation gate keep it honest.

**Mutation gate**

Create seeded defects and expect proofs to fail:

1. Remove the debit/credit balance check.
2. Remove the duplicate journal check.
3. Flip the asset or liability sign rule.
4. Skip the postings log append.
5. Skip the audit/event emission.
6. Allow an unauthorized operator.
7. Remove the amount bound.
8. Allow an invalid transaction state transition.
9. Change interest rounding on ties.

Record which property fails for each mutant. If a mutant survives, strengthen the spec or the code. Publish `reports/mutants.json`.

## 7. Differential testing against upstream COBOL

- Build upstream KofBank with GnuCOBOL.
- Use the existing regression suite as the first oracle: `tests/run.sh`, `tests/test_bint.sh`, `tests/test_blim.sh`, `tests/concurrency.sh`.
- Add a differential harness that runs the same journals through upstream `BTXNPOST` and `BGLPST` and through the Java posting core.
- Compare canonical JSON outputs: journal ID, postings, balance deltas, posting log lines, audit/event records, return codes.
- Classify every mismatch as either a Java bug or an intentional hardening.
- Keep `docs/KNOWN_DIFFERENCES.md` with the exact input, old output, new output, reason, and approval.
- Default to behavior parity. Any intentional fix, such as adding an authorization guard, is isolated, documented, and tested.

## 8. Benchmarking plan

**Workload**

- 100,000 accounts and 1,000,000 postings across 20,000 journals, fixed seed.
- Edge-case corpus from upstream tests: rounding ties, duplicate journals, unbalanced postings, invalid GL, invalid debit/credit, maximum amounts, malformed records, replay, and payload mismatch.
- Same input files and same output format for COBOL and Java.
- Core posting benchmark only. Measure the CLI or HTTP service separately so the comparison stays fair.

**Metrics**

- Throughput in postings per second.
- p50, p95, and p99 batch latency.
- Peak RSS.
- Startup time.
- Artifact size.
- Proof time.
- Seeded defects caught: tests only versus tests plus proofs.

**Method**

- COBOL compiled with `cobc -O2` and recorded version.
- Java run with fixed JVM flags and recorded version.
- Five warmup runs and ten measured runs.
- Report median, p95, and interquartile range. Publish raw CSV.
- Use `hyperfine` for wall time and `/usr/bin/time -v` for memory.
- Run headline numbers locally on one machine. Use CI for regression checks, not headline claims.
- State clearly that GnuCOBOL is a reproducible proxy, not IBM Enterprise COBOL on z/OS.

**README table template**

| Metric | Upstream GnuCOBOL | Java 17 core | Delta |
|---|---:|---:|---:|
| Throughput | measured | measured | measured |
| p95 batch latency | measured | measured | measured |
| Peak RSS | measured | measured | measured |
| Startup | measured | measured | measured |
| Proof time | n/a | measured | n/a |
| Seeded defects caught | tests only | tests plus proofs | measured |

Do not put a target multiplier in the README before measuring. A credible result with raw data beats a fake 100x claim.

## 9. What makes this stand out

- **Real upstream, not a synthetic problem:** fork of an existing GPL-3.0 COBOL banking project with ADRs, tests, and real business logic.
- **Proof-carrying migration bundle:** every release ships `evidence/manifest.json` with hashes of upstream commit, COBOL source, Java source, JML specs, test vectors, proof results, mutation results, benchmark CSV, tool versions, and AI trace manifest. CI fails if evidence is stale or missing.
- **Mutation-tested proofs:** show proofs turning red on seeded defects, not just green checkmarks.
- **Spec mining from ADRs and COBOL:** extract contracts from real architecture decisions and legacy code, then prove them.
- **Parity versus hardening:** preserve upstream behavior and isolate the authorization hardening as a documented, tested change.
- **Assurance benchmark:** compare tests-only versus tests-plus-proofs on the same seeded defects.
- **Upstream contribution:** offer the Java module and proof harness as a PR to KofBank. This is a strong open-source story.
- **Judge mode:** `make judge` runs all checks and prints a scorecard with links to evidence.
- **Judge's 60-second tour:** README top explains the problem, component, proofs, parity, mutation, benchmark, and limitations.
- **Transparent AI usage:** all AI-assisted work goes through Sarvam Code with Token Factory models. Keep exported traces in `docs/ai-traces/` and a manifest in `docs/AI_USAGE.md`. No other AI tools.

### Three judge-facing extras (do not add more)

1. **`make judge` scorecard:** one command runs upstream tests, Java tests, differential tests, OpenJML proofs, mutation gate, and benchmark smoke, then prints PASS/FAIL with links to evidence. Target runtime under 90 seconds.
2. **Proof-carrying evidence bundle:** `make evidence` writes `evidence/manifest.json` and a static `reports/index.html` with upstream commit, source hashes, tool versions, proof results, mutation results, benchmark CSV, and AI trace manifest. CI fails if evidence is stale.
3. **Parity versus hardening report:** `make parity-report` writes `reports/parity.md` with exact behavior differences between upstream COBOL and Java, including the authorization guard, old output, new output, reason, and test.

The mutation gate remains the headline demo moment. These three extras reinforce it; they do not replace it.

## 10. Extra features, prioritized

**P0, must ship**

- Fork, pinned upstream commit, baseline build and test run.
- Java 17 posting core and CLI.
- JML/OpenJML proofs for C1 to C6, S1 to S3.
- Differential test harness against upstream COBOL.
- Mutation gate as a headline feature.
- Benchmark harness and report.
- `make judge` scorecard.
- Proof-carrying evidence bundle (`evidence/manifest.json` and static `reports/index.html`).
- Parity versus hardening report (`reports/parity.md`).
- CI with tests, proofs, mutation check, and dependency scan.
- README, architecture doc, proof doc, benchmark doc, demo script.

**P1, strong differentiators**

- `BTXNSTT` transaction lifecycle proof.
- `BINT` interest proof.
- `BLIM` limits proof.
- GitHub Pages publishing for the static report.
- Hash-chained audit log.
- Upstream PR draft.

**P2, only if time remains**

- GraalVM native image startup benchmark.
- Sarvam Studio b-roll, only if organizers confirm it fits the AI-tool rule.
- Extra domain properties.

Cut P2 first. Never cut proofs, mutation gate, benchmarks, or demo rehearsal.

**Do not add**

- Full web app or backend dashboard.
- New authentication system.
- GraalVM native image before P0 is done.
- More COBOL domains beyond `BTXNSTT`, `BINT`, and `BLIM`.
- Blockchain, AI chatbot, or generic COBOL translator features.
- Sarvam Studio b-roll unless organizers confirm it fits the AI-tool rule.

## 11. Six-day execution plan

| Date | Goal | Done when |
|---|---|---|
| Sun 28 Dec | Fork KofBank, pin commit, run upstream tests, map business logic, write property catalog and license notes | Baseline test result recorded; `docs/UPSTREAM.md` and `docs/PROPERTIES.md` committed; GnuCOBOL runs in Docker or CI |
| Mon 29 Dec | Build Java posting core, adapters, and differential harness | Java core passes unit tests; differential harness compares upstream COBOL and Java on golden journals |
| Tue 30 Dec | Add JML contracts and OpenJML proofs; build mutation gate | P0 proofs green; seeded mutants fail proofs; proof report generated |
| Wed 31 Dec | Add CLI, integration tests, audit/event checks, authorization guard, dependency scan, CI | End-to-end posting batch runs; unauthorized and replay tests pass; CI green |
| Thu 1 Jan | Run benchmarks, generate charts, build `make judge`, evidence bundle, parity report | Raw CSV and summary committed; `make judge` passes; evidence manifest and parity report generated |
| Fri 2 Jan | Polish docs, rehearse demo, record video, test fresh clone | 2-minute video recorded; `make judge` passes from clean clone; tag `v0.1.0-hackathon` |
| Sat 3 Jan | Submit early and keep buffer | Repo link, video link, and release evidence submitted |

**Daily working loop**

- Morning: pick one issue with an explicit acceptance check.
- Build with Sarvam Code, commit small, keep traces.
- Run tests and proofs before switching tasks.
- Evening: update evidence, export traces, note blockers.
- I review the diff, the claims, and the demo narrative.

## 12. Two-minute demo script

| Time | Visual | Message |
|---|---|---|
| 0:00 to 0:15 | KofBank repo and COBOL source | “This is KofBank, an existing open-source COBOL core banking system. We forked it and modernized its ledger posting path.” |
| 0:15 to 0:35 | Run `make upstream-test` | Show the real COBOL regression suite and baseline |
| 0:35 to 0:55 | Run `make differential` | Same journals through COBOL and Java; outputs match |
| 0:55 to 1:15 | Run `make verify` | OpenJML proves double-entry, idempotency, atomicity, balance, audit, and authorization properties |
| 1:15 to 1:35 | Run `make mutant` | Remove the double-entry check; proof turns red; restore and turn green |
| 1:35 to 1:55 | `make judge` scorecard, benchmark table, evidence manifest | Same workload, same machine, raw CSV; proofs catch defects tests miss |
| 1:55 to 2:00 | Repo URL and tagline | “LedgerLift: proof-carrying modernization of a real COBOL ledger” |

Record at 1080p with captions. Use large terminal fonts. Have a backup recording. The memorable moment is the mutant proof turning red.

## 13. Repo and CI

Suggested fork structure:

```text
kofbank-ledgerlift/
  cobol/                  # upstream COBOL, untouched or minimally adapted
  copybooks/              # upstream copybooks
  tests/                  # upstream tests
  adr/                    # upstream ADRs
  java/
    core/
    adapters/
    cli/
  harness/
    differential/
    bench/
    mutants/
  reports/
  evidence/
  docs/
  .github/workflows/
  Dockerfile
  Makefile
```

Core commands:

- `make upstream-test`
- `make java-test`
- `make differential`
- `make verify`
- `make mutants`
- `make bench`
- `make evidence`
- `make parity-report`
- `make report`
- `make judge`
- `make demo`

GitHub Actions:

- `ci.yml`: build, upstream tests, Java tests, differential tests, dependency scan.
- `proofs.yml`: OpenJML proofs, mutation gate, proof report artifact.
- `bench.yml`: benchmark smoke on pull requests, full run on main or manual dispatch.
- `pages.yml`: publish the static proof and benchmark dashboard.

Keep GPL-3.0. Protect `main`. Use one issue per property. Tag the submission release.

## 14. Risks and cut lines

| Risk | Mitigation |
|---|---|
| Upstream test suite is large or slow | Run the full suite once for baseline; use targeted tests plus a smoke subset in PR CI |
| GnuCOBOL setup on Windows | Use Docker or WSL; run CI on Ubuntu |
| OpenJML proof friction | Start proofs on day 2; keep the verified core small; narrow the proof boundary rather than weaken claims |
| Benchmark noise | Local headline run plus CI regression; publish raw data and hardware |
| GPL-3.0 compliance | Keep license, mark modifications, publish fork source, preserve notices |
| Scope creep | One component, one language, P0 list frozen on day 0; only three judge-facing extras |
| AI trace compliance | Export Sarvam Code traces after every session; no other AI tools |
| Demo overrun | `make demo` under 90 seconds; script every line; rehearse twice |

If a property cannot be proved in time, move it to tests and label it as tested, not proved. Never call a test a proof.

## 15. My role and how we work

**My role:** your senior engineer and hackathon technical lead. I own architecture, property design, JML spec review, implementation drafts, benchmark methodology, CI design, README and demo narrative, red-team review of claims, and rehearsal feedback. I can draft code and docs in this workspace when you ask. I will not claim to have run tools I have not run.

**Your role:** repo owner, Sarvam Code operator, command runner, committer, video recorder, and final submitter. You make the final call on scope cuts and public claims.

**Working rhythm:** you share the repo tree or failing output, I diagnose and propose the smallest patch, you run and verify, then we update evidence and traces. We keep one task in progress at a time.

**First actions today**

1. Fork `melmonfre/kofbank`, pin the upstream commit SHA, and write `docs/UPSTREAM.md` with license, commit, and build notes.
2. Run `make build` and `make test` in an Ubuntu container with GnuCOBOL. Record baseline pass/fail counts and runtime.
3. Read ADRs 0003, 0004, 0012, and the COBOL programs `BTXNPOST`, `BGLPST`, and `BTXNLFC`. Write `docs/PROPERTIES.md` with the P0 table.
4. Confirm OpenJML runs on one trivial contract in CI before writing the full Java core.

**Assumptions:** KofBank is the primary fork; AWS CardDemo is the fallback; Java 17 plus OpenJML; GnuCOBOL in Docker; GPL-3.0 compliance; static dashboard rather than a full web app.
