# Known differences between upstream COBOL and Java

This file records every intentional behavior difference between the pinned upstream KofBank COBOL posting path and the Java 17 core. Default policy is behavior parity. Any intentional fix is isolated, documented, and tested.

## Intentional hardening

### Authorization guard (S1)

- Upstream: `BGLPST` does not enforce operator authorization. It relies on the surrounding transaction and control-plane layers.
- Java: the posting boundary requires an operator and an allowed role before any state mutation.
- Old output: a posting can succeed without an explicit operator/role check at `BGLPST`.
- New output: an unauthorized request is rejected with rc `20` and leaves ledger state unchanged.
- Reason: security hardening for the modernized boundary.
- Test: `AuthorizationGuardTest` (to be added with the guard).

### Null and overflow guards (S3)

- Upstream: COBOL copybook fields are fixed-width and bounded by `PIC S9(15)V99`.
- Java: null journals, null chart-of-accounts sets, null postings, and `long` overflow are rejected explicitly.
- Old output: not applicable at the COBOL boundary.
- New output: rc `20` with `JOURNAL REQUIRED`, `CHART OF ACCOUNTS REQUIRED`, `POSTING REQUIRED`, or `AMOUNT OVERFLOW`.
- Reason: input safety at the Java boundary.
- Test: `PostingValidatorTest`.

## Preserved upstream quirks

### CREDCHRG and CREDREF ignore reversal

- Upstream `BTXNPOST` ignores `WS-REV` for `CREDCHRG` and `CREDREF`, so a reversal posts in the same direction as the original.
- Java preserves this behavior for parity.
- Test: `TransactionPostingMapperTest`.

## Open items

- Validation error ordering: upstream `BGLPST` does not short-circuit its posting validation loop, so the last error wins. The Java `PostingValidator` currently short-circuits on the first error. Confirm whether `PostingEngine` matches upstream ordering and record the result here.
- Collections audit baseline failures (`collections.audit.create`, `collections.audit.execute`, `collections.audit.recover`) are still under triage.
