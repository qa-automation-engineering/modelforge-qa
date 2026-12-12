# ReleaseGate

**Verify a backend release before it ships.** ReleaseGate compares a known-good baseline and a candidate on isolated application stacks. It links failed business rules to HTTP responses, PostgreSQL rows and Kafka events, then tests latency and errors in a fresh workload.

[Download ReleaseGate 1.0.0](https://github.com/qa-automation-engineering/modelforge-qa/releases/tag/releasegate-v1.0.0) · [Русский](README_RU.md) · [Verification](VERIFICATION.md) · [Version lock](components.lock.json)

## What the demonstration shows

| Profile | Demonstration | Accepted result |
| --- | --- | --- |
| IncidentLab | Lose the response after a committed bank transfer and retry. Check the ledger and events for a second effect | 26 comparisons: 6 clean controls and 20 expected detections across four known defects. Fresh replay confirmed a reduction from 10 steps to 8 |
| OrderFlow | Create and cancel an order, then reconcile the reported refundable balance against stored data | 3 clean comparisons passed and 3 controlled defects were blocked. The report retains independent PostgreSQL and Kafka facts |
| LoadTrace | Exercise the real order-list route with identical baseline/candidate workload settings | The clean control passed. A deliberate latency increase was confirmed on a fresh pair: p99 87.77 → 1,292.79 ms against a 650 ms budget |

A clean install and the browser-to-report flow passed in Chromium on hosted Linux. The complete suite then passed from that same installed ZIP. The offline evidence manifest covers 4,375 files.

[Full installed acceptance](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48980583298) · [Browser acceptance](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48979351667)

## Architecture

```mermaid
flowchart TD
    UI["ReleaseGate workspace and CLI"] --> R["Run orchestration"]
    R --> M["ModelForge QA"]
    M --> C["CausalQA"]
    R --> A["IncidentLab and OrderFlow adapters"]
    A --> T["Isolated baseline and candidate"]
    T --> C
    T --> L["LoadTrace and k6"]
    C --> E["Offline decision and evidence"]
    L --> E
```

| Component | Responsibility |
| --- | --- |
| [ModelForge QA](https://github.com/qa-automation-engineering/modelforge-qa) | Generates and checks model-derived workflows and independent business rules |
| [CausalQA](https://github.com/qa-automation-engineering/CausalQA) | Executes comparisons, detects invariant failures, verifies saved evidence and supports reduced replay |
| [IncidentLab](https://github.com/qa-automation-engineering/qa-incidentlab) | Provides the reference banking service and known distributed reliability defects |
| [OrderFlow](https://github.com/qa-automation-engineering/OrderFlow-API-Quality-Platform) | Provides a second application with five Spring Boot services and a real order lifecycle |
| [LoadTrace QA](https://github.com/qa-automation-engineering/loadtrace-qa) | Runs the versioned k6 workload and reports latency and errors |

The ReleaseGate layer provisions the isolated stacks, pins binaries and source revisions, coordinates the profiles and retains terminal results with SHA-256 manifests. The acceptance suite passes when it correctly rejects a deliberately faulty candidate. Incomplete work has a separate status.

## Run it

Install Java 21, Python 3.12 or later, Git, Maven, Docker Engine and Compose v2. Use a Docker-capable Linux host or WSL2 with those tools available. The hosted clean-install and browser evidence covers Linux. The first installation fetches the pinned public components.

```sh
unzip ReleaseGate.zip
cd ReleaseGate
python3 bootstrap.py --install-dir ./local
python3 releasegate.py serve --install-dir ./local
```

Open the loopback URL printed by the command. Choose a profile, run it and open its report from Run history. The local evidence remains available after the services stop.

For the complete suite in CI:

```sh
python3 releasegate.py run --install-dir ./local --profile all --out ./acceptance
python3 releasegate.py verify --bundle ./acceptance
```

Open `acceptance/index.html`. Each invocation requires a fresh output directory. The full suite starts several independent stacks and can take tens of minutes. The published evidence archive can be inspected offline without starting Docker.

## Scope

Version 1.0 covers the two packaged applications with synthetic data and fixed acceptance scenarios. Comparison of new services requires an adapter and approved test data. Full deterministic scheduling of arbitrary internal JVM, PostgreSQL or Kafka events is outside this version. The LoadTrace delay is an acceptance control. Its measurements describe the specified workload and runner.

[Release notes](RELEASE_NOTES.md) · [MIT license](LICENSE)
