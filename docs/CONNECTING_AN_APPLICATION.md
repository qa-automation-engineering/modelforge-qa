# Connect your own backend

Start with a small business process that can be reset in an isolated test environment. Describe its finite values, initial state, operations, legal outcomes, effects and business invariants in a Domain Model v1 JSON file. The examples use integer minor currency units. Choose bounds that you can explain; output and retained-memory limits can stop exploration before the full space is exhausted.

Create a separate binding file. Each model operation expands to supported CausalQA workflow steps. Capture runtime identifiers rather than putting random UUIDs in the model. Bind an invariant to the actual observations it needs. Keep connection addresses and credentials out of models and bindings. The binding's model digest must match the canonical model; use the compiler's diagnostics rather than editing a saved suite's hashes.

Validate and generate:

```sh
java -jar modelforge.jar validate --model model.json --bindings bindings.json
java -jar modelforge.jar generate --model model.json --bindings bindings.json --strategy coverage-guided --seed 42 --out suite
java -jar modelforge.jar verify --bundle suite
java -jar modelforge.jar report --bundle suite --out exploration.html
```

Prepare independent baseline/candidate environment files according to the pinned CausalQA contract. Their mutable databases, queues and application state must be independent. ModelForge does not discover credentials or authorize endpoints from an imported suite.

```sh
java -jar modelforge.jar execute --suite suite --baseline baseline.env.json --candidate candidate.env.json --causalqa-jar causalqa.jar --jar-sha256 EXACT_SHA256 --out campaign
java -jar modelforge.jar coverage --campaign campaign --causalqa-jar causalqa.jar --jar-sha256 EXACT_SHA256
java -jar modelforge.jar report --campaign campaign --causalqa-jar causalqa.jar --jar-sha256 EXACT_SHA256 --out execution.html
```

Additional native/lab capabilities require a trusted compatibility lock with actual conformance results and registered binding digests. The bundled lab bindings are not universal adapters to arbitrary applications. Authoring the model, bindings, reset mechanism and independent business rules is integration work.

A confirmed regression can be retained without changing its original export:

```sh
java -jar modelforge.jar remember --campaign campaign --case CASE_ID --signature 'invariant|RULE_INSTANCE' --causalqa-jar causalqa.jar --jar-sha256 EXACT_SHA256 --out regression
java -jar modelforge.jar reproduce --entry regression/entry.json --baseline baseline.env.json --candidate candidate.env.json --causalqa-jar causalqa.jar --jar-sha256 EXACT_SHA256 --out reproduction
```

Reproduction uses the saved model, binding and scenario, validates its source evidence again and requires the same signature in a fresh run. The whole-suite gate can remain incomplete when one selected regression is reproduced; the two decisions are reported separately.

## Workspace

```sh
java -jar modelforge.jar serve --workspace workspace --models models --port 18781
```

Open http://127.0.0.1:18781. Without an execution configuration the workspace supports offline validation, generation, inspection and reports. To enable execution, pass `--config trusted.json` with `causalqaJar`, `jarSha256`, optional `baseline`/`candidate` environment-file paths and an optional `compatibilityLock` object. The imported model cannot change this configuration. Stop the process with Ctrl+C; unfinished jobs are marked INTERRUPTED after restart.
