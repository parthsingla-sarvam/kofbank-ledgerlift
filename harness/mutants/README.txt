# Mutation gate

`harness/mutants/run.sh` seeds the nine defects from `docs/IMPLEMENTATION_PLAN.md`
section 6 into temporary copies of the live source tree and checks whether the
Java tests, the OpenJML proof set, and the relevant upstream COBOL checks catch
each defect.

Run it directly or through the Makefile:

```sh
bash harness/mutants/run.sh
make mutants
```

## How it works

1. Copies the live repository into a temporary directory under `mktemp`.
   Nothing under the working tree is mutated.
2. Runs a baseline check on an unmutated copy: `mvn -B -q test` in `java/` and
   `bash tools/run-openjml.sh`. The harness aborts loudly if either baseline
   check fails.
3. For each seeded defect, creates a fresh temporary copy, locates the live
   anchor in the source and fails loudly if it cannot be found, applies the
   defect, then runs:
   - the Java test suite (`mvn -B -q test`),
   - the OpenJML proof set (`bash tools/run-openjml.sh`, which proves
     `proofs/ProofSuite.java`, `PostingRules.java`, and `InterestCalculator.java`),
   - the upstream COBOL BINT suite (`tests/test_bint.sh`) for the interest
     rounding defect,
   - the upstream COBOL suite (`make build` plus `tests/run.sh`) for the state
     transition defect on Linux; on Windows/MSYS2 the full suite is too slow, so
     the harness compiles and runs the upstream `BTXNSTT.cbl` module with
     `harness/mutants/btxnstt_probe.cbl` instead.
4. Writes `reports/mutants.json` as a JSON array of exactly nine entries:

```json
{
  "property": "C1 double-entry balance check removed",
  "tests_failed": true,
  "proof_failed": true,
  "killed": true
}
```

`killed` is `tests_failed || proof_failed`. The command prints both caught
counts: `tests-only caught` and `tests-plus-proofs caught`.

## Seeded defects and targets

| # | Property | Live mutation target |
|---|---|---|
| 1 | C1 double-entry balance check removed | `PostingRules.doubleEntryBalanced` returns `true` |
| 2 | C4 duplicate journal check removed | `PostingRules.duplicateCheckPasses` returns `true` |
| 3 | C5 asset/liability sign rule flipped | asset sign condition in `PostingRules.signedDelta` flips from credit to debit |
| 4 | C6 postings log append skipped | `PostingEngine.appendPostings` returns before appending |
| 5 | C6 audit/event emission skipped | `IdempotencyGuard` skips audit/event calls; `PostingEngine.emitAccepted` returns early |
| 6 | S1 unauthorized operator allowed | `PostingRules.authorized` returns `true`; `AuthorizationGuard.authorize` returns `ok` |
| 7 | S3 amount bound removed | `PostingRules.amountWithinMaximum` returns `true` |
| 8 | C7 invalid transaction state transition allowed | `TransactionLifecycle.apply` accepts invalid transitions; COBOL `BTXNSTT` `SET-INVALID` returns rc `00` |
| 9 | C8 interest rounding on ties changed | `InterestCalculator.roundHalfUp` rounds ties down; COBOL `BINT` uses `ROUNDED MODE IS NEAREST-EVEN` |

## Requirements

- JDK 17+ and Maven on `PATH` (or next to the checkout under `tools/`).
- GnuCOBOL `cobc`, plus `make` on Linux for the upstream BTXNSTT suite.
- OpenJML 21.0.30. `tools/run-openjml.sh` downloads the pinned Ubuntu release
  into `build/openjml` when no local OpenJML is configured; a Windows OpenJML at
  `../tools/openjml-win/openjml.bat` is detected automatically.
