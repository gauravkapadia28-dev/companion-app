# A-N1 handoff

Status: COMPLETE — editorial preparation only; no prerequisite handoff used.

Pointer: `docs/round-4/repairs/editorial/summary.md` contains the full totals, review-row inventory, exceptions, and proposed-ID notes.

## Task status

- `catalogue.tsv`: complete — 947 rows covering 221 FAIL, 30 MISSING, and 696 UNCERTAIN baseline rows.
- `week.tsv`: complete — all 262 rows, including 201 explicit PASS/KEEP rows.
- `cases.tsv`: complete — 172 cases with required split, legacy, directed-query, side-qualifier, and six-persona coverage.
- `copy.tsv`: complete — 15 AM4 rows, including Save/draft and skipped-answer language.
- Mechanical validation: passed with zero errors.

## Changed paths

- `docs/round-4/repairs/editorial/catalogue.tsv`
- `docs/round-4/repairs/editorial/week.tsv`
- `docs/round-4/repairs/editorial/cases.tsv`
- `docs/round-4/repairs/editorial/copy.tsv`
- `docs/round-4/repairs/editorial/summary.md`
- `docs/round-4/repairs/handoffs/A-N1.md`

No product files or audit reports were edited.

## Compatibility and observations

Original labels, assertions, qualifiers, and the 30 authored legacy IDs are preserved. REVIEW rows remain unchanged. New IDs are editorial proposals only; no API, saved-data migration, or runtime behaviour was implemented. Baseline input counts match output coverage; no runtime before/after claim is made.

## Commands and results

Local Python generation and independent TSV validation were run from the repository inputs. Validation covered UTF-8, column counts, uniqueness, coverage, source-text preservation, action rules, length limits, cross-references, and required case/copy coverage: `VALIDATION PASS`, error count 0. No Gradle, Android, device, live-service, ranking, or import/export test was run.

## Outstanding tests and dependencies

AD2/AD4 must verify old-profile resolution, import/export and saved-profile handling, presentation, ranking, selection, and eligibility. Owner review remains for the exact content and copy exceptions listed in `editorial/summary.md`. Runtime verification remains outside this editorial-only lane.
