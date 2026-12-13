# ReleaseGate

**Backend release verification: business rules, data consistency and performance.**

ReleaseGate runs a baseline and candidate in isolated environments, compares HTTP responses, PostgreSQL state and Kafka events, applies k6 performance checks and produces a release decision with an offline report.

[Русский](README.ru.md) · [User guide and quick start](https://github.com/qa-automation-engineering/modelforge-qa/tree/releasegate-integration/releasegate) · [Download ReleaseGate 1.0.0](https://github.com/qa-automation-engineering/modelforge-qa/releases/tag/releasegate-v1.0.0)

## Components

| Component | Responsibility |
| --- | --- |
| ReleaseGate | Workspace, CLI, isolated environments and release decision |
| ModelForge QA | Scenario generation from business models |
| CausalQA | Execution, version comparison, failure reduction and replay |
| OrderFlow and IncidentLab | Applications for distributed-workflow verification |
| LoadTrace QA and k6 | Latency, error measurement and threshold checks |

Running ReleaseGate requires Linux or WSL2, Java 21, Python 3.12+, Maven and Docker Compose. See the [user guide](https://github.com/qa-automation-engineering/modelforge-qa/tree/releasegate-integration/releasegate) for installation and runnable examples.

## ModelForge QA — scenario engine

**Model-based regression testing for Java backend systems.** Define a finite business model, generate legal operation histories, execute them through CausalQA, and retain a reproducible counterexample when a business rule fails.

ModelForge finds gaps that a fixed happy-path test can miss: a repeated payment, a renewal after a state change, a duplicate event, or a retry after the database committed but the client lost the response.

[Download ModelForge 1.0.0](https://github.com/qa-automation-engineering/modelforge-qa/releases/tag/v1.0.0) · [Русский](README.ru.md) · [Model reference](docs/MODEL_REFERENCE.md) · [Connect an application](docs/CONNECTING_AN_APPLICATION.md) · [Verification](docs/VERIFICATION.md) · [MIT](LICENSE)

## Run locally

Java 21 is required. The LOCAL-LITE distribution runs generation, verification, reports and the browser workspace without Maven, Docker or network access.

```sh
python scripts/build.py
java -jar target/modelforge.jar serve --workspace runs/workspace --models models --port 18781
```

Open **http://127.0.0.1:18781**. Load a model, validate it, choose a strategy and seed, and generate scenarios. Execution uses a separately selected CausalQA artifact and isolated baseline/candidate environments.

For an offline CLI run:

```sh
java -jar target/modelforge.jar generate --model models/orders.json --bindings models/orders.bindings.json --out runs/orders
java -jar target/modelforge.jar verify --bundle runs/orders
java -jar target/modelforge.jar report --bundle runs/orders --out runs/orders.html
```

Output paths must be new. A successful generation command does not approve an application release.

## What the engine does

| Stage | Result |
| --- | --- |
| Compile a typed finite model | Checked operations, guards, outcomes, effects and business rules |
| Explore states and histories | Reproducible cases, explicit bounds, stop reason and planned coverage |
| Expand bindings | Concrete CausalQA scenario, policy and model-to-observation mapping |
| Execute and ingest | Independently re-gated evidence and separate executed/verified counters |
| Reduce and reproduce | Legal reduced path, fresh confirmation and immutable regression entry |

The six strategies are bounded systematic, stateful random, boundary values, coverage guided, risk weighted and regression seeded. A replay-validated checkpoint preserves the frontier and random-generator state. Imported models cannot select executables, credentials or network destinations.

ModelForge owns model exploration and traceability. **CausalQA** owns execution, semantic comparison, invariant analysis and dependency-closed minimization.

## A concrete defect

For an order with three minor currency units captured, the generated `CREATE → PAY → RETRY_PAY` history exposes a candidate that captures six. The independent `orders-capture-exact` rule fails; raw SQL ledger entries and Kafka/projection facts remain attached to the comparison. The same process covers short refunds, leaked reservations and duplicate event application.

Examples also cover subscriptions and banking transfers. Banking uses the frozen [IncidentLab 1.0.0](https://github.com/qa-automation-engineering/qa-incidentlab/releases/tag/v1.0.0) sources unchanged, with explicit owned-lab capabilities for 100 concurrent debit requests and post-COMMIT response loss.

## Verification

The dependency-free Java core has 130 checks covering independent finite reference catalogs, six strategy semantics, tampered artifacts, checkpoint replay and resource/process limits under a 512 MiB heap. Additional tests cover atomic service readiness, real TCP/Unix Docker transport, browser workflows, immutable corpus replay and upstream minimization with fresh environments.

The [1.0.0 acceptance run](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48952116033) completed **54 fresh matrix comparisons, 24 additional reproductions and a confirmed reduction in each of three domains**. All twelve prepared defect variants were detected. Orders reduced from 14 to 12 workflow steps, subscriptions from 20 to 16, and banking from 10 to 8; every reduced signature was confirmed in a fresh environment. Its independent verifier recomputes business state from SQL rows, Kafka payloads/offsets and actual transport attempts. Windows and Linux compare every canonical artifact across 20 seeds, three models and six strategies. Release evidence records the exact source revisions and artifact hashes. The publication report independently checks anonymous downloads, source/tag consistency and an extracted offline installation; see [verification](docs/VERIFICATION.md).

## Scope and limits

A model and its bindings must be authored and reviewed for the application. Exploration is finite and budgeted; partial results have an unknown full denominator. Generated, executed and oracle-verified coverage are different measures. An invalid baseline, missing evidence or unfinished obligation blocks the application gate.

The included concurrency and failure macros belong to the isolated acceptance lab. They do not provide universal deterministic scheduling for arbitrary JVM, database or Kafka systems. The FULL distribution includes an explicitly identified CausalQA integration build with dependency overlays, not a relabelled upstream release. Dependency and license review scopes are documented in the release evidence and [third-party notices](docs/THIRD_PARTY_NOTICES.md).
