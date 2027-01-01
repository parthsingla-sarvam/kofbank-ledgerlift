# AI usage and trace manifest

LedgerLift uses exactly one AI tool for all AI-assisted work: **Sarvam Code** (Sarvam Token Factory models, operated through Sarvam Code).

No other AI assistant, code generator, chatbot, or model provider was used to produce code, proofs, tests, reports, or documentation in this repository.

## What Sarvam Code was used for

- Reading the upstream COBOL posting path (`BTXNPOST`, `BGLPST`, `BTXNLFC`) and the architecture decision records.
- Mining candidate correctness and security properties for `docs/PROPERTIES.md`.
- Drafting Java 17 core code, JUnit tests, JML contracts, and harness scripts.
- Drafting documentation and reports. Every generated claim was checked against tool output and repository evidence; proofs and the mutation gate keep the claims honest.

## Trace source

Sarvam Code session traces are the only AI trace source. Session transcripts are retained by Sarvam Code's local session store; `docs/ai-traces/manifest.json` lists the LedgerLift sessions that produced this repository. Raw transcript payloads are not committed to the repository; exported copies can be attached to the submission from the session store. This file (`docs/AI_USAGE.md`) is the AI trace manifest referenced by `evidence/manifest.json` (`ai_trace_manifest`).

## Trace manifest

| Field | Value |
|---|---|
| AI tool | Sarvam Code |
| Trace source | Sarvam Code session traces only |
| Trace directory | `docs/ai-traces/` |
| Trace index | `docs/ai-traces/manifest.json` |
| Evidence manifest reference | `evidence/manifest.json` -> `ai_trace_manifest` |
| Other AI tools | None |

## Compliance rules

- Do not paste or import traces from any other AI tool. No other AI tool or model provider was used for this repository.
- Do not add an AI chatbot or AI feature to the product.
- Keep the proof boundary honest: tool results, not model claims, decide whether a property is proved or tested-only.
