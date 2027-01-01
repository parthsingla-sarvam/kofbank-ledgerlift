# Upstream

## Source repository

- Repository: https://github.com/melmonfre/kofbank
- Upstream commit: `cf9e12b20e3c379d7560561806adc0c11536d3d4`
- License: GNU GPL v3.0
- Default branch: `main`

## Private working repository

- Repository: https://github.com/parthsingla-sarvam/kofbank-ledgerlift
- Visibility: Private
- Owner: `parthsingla-sarvam` (personal account)
- No public GitHub fork was created.
- No changes were made under `sarvamai` or any other organization.

## Remotes

- `origin`: private working repository
- `upstream`: `https://github.com/melmonfre/kofbank.git`

## Why KofBank

KofBank is a real GnuCOBOL core-banking project with ledger, transaction, interest, limit, payment, reconciliation, and batch modules. It has ADRs, copybooks, and a substantial regression suite. It is small enough to understand and run locally within the hackathon window.

## Baseline environment

- Runner: GitHub Actions `ubuntu-latest`
- Compiler: GnuCOBOL 3.2.0
- Build command: `make build`
- Test command: `make test`
- Workflow: `.github/workflows/baseline.yml`

## Baseline result

- Clean upstream `main` does not build with GnuCOBOL 3.2.0 because several COBOL programs pass COMP-3 numeric fields directly to `STRING`.
- The compatibility branch moves those fields to edited display fields before `STRING`.
- With the compatibility patches, `make build` succeeds.
- Initial `make test` result: 1627 tests, 1624 passed, 3 failed (`collections.audit.create`, `collections.audit.execute`, `collections.audit.recover`).
- Root cause of the three failures: collections callers pass 12-byte `WS-BEFORE` and status fields to `COLAUD`, whose LINKAGE `LS-BEFORE`/`LS-AFTER` were `PIC X(120)`. `COLAUD` read 120 bytes from 12-byte fields, pulling adjacent working-storage into the audit line; `BAUD` then failed `WRITE` with GnuCOBOL status 71 and silently dropped the line.
- Baseline fix: `cobol/collections/COLAUD.cbl` now declares `LS-BEFORE`/`LS-AFTER` as `PIC X(12)` to match all collections callers.
- Final `make test` result: **1627 passed, 0 failed**; concurrency: **45 passed, 0 failed**.
- Baseline run: https://github.com/parthsingla-sarvam/kofbank-ledgerlift/actions/runs/52359444899

## Compatibility patches

- `cobol/boundary/BXOUTB.cbl`: move COMP-3 amounts to edited fields before `STRING`.
- `cobol/collateral/CLTCAL.cbl`: move COMP-3 and numeric fields to edited fields before `STRING`.
- `cobol/foundation/BJRN.cbl`: move COMP-3 total to an edited field before `STRING`.
- `cobol/transactions/BTXNLFC.cbl`: move COMP-3 amount to an edited field before `STRING`.
- `cobol/foundation/KFLOCK.c`: add a `_WIN32` implementation using `LockFileEx` and `UnlockFileEx`.
- `cobol/collections/COLAUD.cbl`: match `LS-BEFORE`/`LS-AFTER` to the 12-byte collections caller buffers (fixes the three collections audit baseline failures).

Each modified upstream file carries a prominent modification notice naming LedgerLift and the modification date, alongside the retained upstream copyright and license notices (GPL-3.0 section 5(a)).

## Open upstream PRs to use as defect cases

- PR #4: PIX auto-settlement of `UNKNOWN` transfers.
- PR #5: ghost account rollback on failed initial deposit.
- PR #6: credit facility headroom and active status validation.

These are not merged into the pinned upstream commit. Use them as documented defect cases in the parity and mutation reports, not as silent upstream changes.

## License compliance

- Keep GPL-3.0.
- Preserve upstream notices.
- Mark modifications.
- Publish the fork source.
