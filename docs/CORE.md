# Core and evidence contract

The executable core requires Java 21 and has no third-party runtime dependencies. The distributed acceptance lab is a separate Maven application. Generation, export, suite verification, goal explanation, checkpoint resume and the generation HTML report run without network access, Maven, Docker or CausalQA. Campaign ingestion additionally needs the explicitly selected, hash-pinned CausalQA JAR so its evidence gate can recompute the comparison offline.

## Identities and determinism

Domain Model schema is version 1. Generator/adapter version is currently 1.0.0. RNG is mf-rng-v1 (SplitMix64 with bounded unbiased integer draws). Canonical JSON uses sorted object keys, preserved array order, exact decimal numbers, normalized numeric trailing zeros and strict UTF-8. Duplicate keys, unpaired surrogates and numbers outside the declared budgets fail closed. JSON numbers are never converted through JavaScript Number.

Case ID is the SHA-256 of the canonical model digest and logical operation/outcome/parameter path. A case seed is the low positive int64 of the first eight SHA-256 bytes of `{rngVersion,rootSeed,caseId}`. Both seeds are stored in the mapping. Generation does not use timestamps, host paths or UUIDs in canonical artifacts. In contrast, actual run IDs are fresh and belong in execution evidence.

Checkpoint restoration first deterministically replays the saved logical iteration count. Frontier, RNG, admitted paths, discovered states and counters must match, even after an author recomputes file hashes. Resume uses the same logical options and allows a new wall-clock allowance. A quantitative budget stop cannot be bypassed by resuming with changed bounds.

## Strategy behavior

- Bounded systematic uses a breadth-first frontier and preserves bounded relevant history.
- Stateful random chooses one enabled transition uniformly, continues its stateful path and restarts at dead ends/depth bounds. It has no complete-space denominator.
- Boundaries selects first/second/penultimate/last ordered finite parameter values. It reports an unknown denominator for the unfiltered model.
- Coverage guided orders successors by uncovered transition (+10), newly reached goal (+20 each) and uncovered adjacent transition pair (+5), with canonical parameter tie-break. Its frontier is depth first.
- Risk weighted assigns each enabled transition its operation weight (default 1), draws from their summed integer weights with the versioned RNG, and otherwise follows the stateful random lifecycle. The weight applies per enabled transition, so a ten-class operation has ten weighted candidates.
- Regression seeded validates and admits compatible logical paths before exploration. Incompatible, empty and duplicate seeds enter quarantine with a reason; the frontier extends valid seeds by legal successors.

A case records the strategy reason. None of the random methods claims completeness or guaranteed defect discovery. The separate strategy catalog verifies all six behaviors, including twenty fixed seeds and an independently defined boundary set.

## Actual limits

Default CLI budgets remain 10,000 augmented states, 100 cases, 100 steps, 100,000 transitions, 60 seconds and a 128 MiB requested aggregate output budget. Earlier guards can stop work: one JSON file is at most 4 MiB; the current retained case profile is at most 2 MiB; the checkpoint admission estimate includes paths and escaped state keys. Such a stop is explicitly OUTPUT_BUDGET and PARTIAL. The 128 MiB setting is an upper budget, not a promise that every model can fill it.

The initial state is limited to 16 KiB, operation parameters to eight, their finite Cartesian product to 10,000, enabled successors to 10,000/32 MiB, expression depth to 32 and schema/JSON complexity to separate bounded limits. Exploration estimates a 128 MiB retained-memory ceiling and is tested with a 512 MiB JVM heap. Arbitrary dense models can stop before requested maxima; partial results have no known full denominator.

Owned child processes have bounded stdout/stderr, individual deadlines, cancellation and descendant cleanup. Preflight compiles every export and both workflow environments before any target run. The trusted compatibility lock admits extra lab/native capabilities; a downloaded model cannot authorize them itself. A source build receipt and a JAR hash describe provenance but are not signatures or external attestation.

## Immutable suites and campaigns

A suite includes model, generation, checkpoint, bindings (if exported), export index and exact scenario/policy/mapping files. Verification repeats deterministic exploration, model transition execution and template expansion; changing only hashes cannot change these semantics. Output directories must be new.

A campaign contains an immutable copy of its suite, explicit target lock, compiler outputs, every case's execution record, child logs and raw CausalQA evidence. NOT_SELECTED, CANCELLED, DEADLINE and INFRA_ERROR stay visible. A selected successful case never makes the whole suite green. The aggregate gate requires every generated obligation and a complete declared exploration; a confirmed case regression is separately preserved in its original CausalQA result even when the aggregate is incomplete.

Campaign verification first checks a closed file inventory, then model/suite identities, source and compiled scenario/policy digests, seeds, unique run pairs, oracle mapping and the target's independent evidence gate. Gate runs use temporary evidence copies so verification cannot mutate the original campaign or its SQLite catalog. Coverage only credits fully completed run pairs; oracle verification additionally requires passing baseline checks and evaluable PASS/FAIL candidate checks for every bound oracle. An oracle-verified regression remains a blocked release.

HTTP workflow evidence alone does not establish PostgreSQL/Kafka execution. The distributed lab must supply independent JDBC rows, broker payloads/offsets and actual transport attempts, with a separate verifier. Partial generation and fixture proofs do not close distributed acceptance.

## Commands currently implemented

`version`, `validate`, `explain`, `generate`, `export`, `resume`, `execute`, `ingest`, `coverage`, `verify`, `report`, `serve`, `remember`, `reproduce`.

`execute`, campaign `verify`, `ingest` and `coverage` require explicit `--causalqa-jar` and `--jar-sha256`. Workflow execution additionally requires separate `--baseline` and `--candidate` environments. Extra lab capabilities require `--compatibility-lock`. Generation reports use `report --bundle suite --out new.html`; campaign reports require the same target pin.

Exit codes: 0 fulfilled command obligations; 2 confirmed target regression with complete campaign obligations; 3 incomplete/cancelled/blocked; 4 infrastructure or damaged target evidence; 64 invalid arguments/model/suite. A successful generate or generation-only verify never approves an application release.


## Troubleshooting

| Symptom | Action |
| --- | --- |
| UnsupportedClassVersionError / Java 17 | Select Java 21 explicitly and check `java -version` in the same terminal. |
| INVALID_INPUT / exit 64 | Read the diagnostic code and JSON pointer. Validate the model and binding together; unknown keys, duplicate keys and unsupported expressions are rejected. |
| OUTPUT_EXISTS | Choose a new output directory. Original suites and evidence are immutable. |
| PARTIAL / exit 3 | Inspect the precise stop reason and counters. A requested maximum is not a guaranteed capacity; a hard retained-file guard can stop earlier. Preserve the partial result. |
| Missing capability / wrong target hash | Select the intended JAR, verify its hash and use the explicit trusted compatibility contract. Do not edit a saved lock to disguise another target. |
| INCONCLUSIVE / baseline invalid | Diagnose the baseline, required observations and process logs. A timeout or failed observation is not a passed business assertion. |
| Regression / exit 2 | Inspect the invariant instance and retained evidence. Save the confirmed counterexample, then reproduce it in fresh owned environments. |
| Interrupted workspace job | Restarting preserves the interrupted status. Inspect the retained job and choose a new run; a completed generation does not establish backend execution. |
| Owned lab operation failed | Read the raw failure marker and retained service logs. Keep the failed attempt. Correct the cause and run a separately identified acceptance campaign. |

Banking services bind with `server.port=0`; the lab resolves the actual listening socket of each owned process before health checks. Linux `/proc` or Windows `Get-NetTCPConnection` access is required for this lab feature. Other operating systems are explicitly unsupported for this banking adapter. This does not restrict offline generation on Java 21.
