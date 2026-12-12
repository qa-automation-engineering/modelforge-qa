# ReleaseGate

**Verify a backend release on isolated stacks.** ReleaseGate runs a known-good baseline and a candidate against the same scenarios. It checks business rules using HTTP responses, PostgreSQL state and Kafka events, then applies a separate k6 performance check. The result is a release verdict with an offline report.

[Download 1.0.0](https://github.com/qa-automation-engineering/modelforge-qa/releases/tag/releasegate-v1.0.0) · [Русский](README_RU.md) · [Verification](VERIFICATION.md)

## What ReleaseGate checks

| Profile | Scenario | What the published run verified |
| --- | --- | --- |
| IncidentLab | A response is lost after a transfer commits. Retrying the request must preserve a single business effect | 26 comparisons: 6 clean controls and 20 expected detections across four deliberately introduced defects. An 8-step case reproduced the failure on fresh infrastructure after reduction from 10 steps |
| OrderFlow | A customer cancels an order. The reported refundable amount must agree with the payment state and emitted events | 6 comparisons: 3 clean controls passed and 3 intentionally incorrect candidates were blocked. PostgreSQL and Kafka facts were checked independently |
| LoadTrace | The same k6 workload exercises the order-list route on the baseline and candidate | The clean control passed. A deliberate latency regression was confirmed on a fresh pair. p99 was 87.77 ms on the baseline and 1,292.79 ms on the affected candidate against a 650 ms budget |

## Quick start

Use Linux or WSL2 with Java 21, Python 3.12+, Git, Maven, Docker Engine and Compose v2. The clean-install acceptance ran on Linux. The first installation downloads the pinned dependencies.

1. Download **ReleaseGate.zip** from the [release](https://github.com/qa-automation-engineering/modelforge-qa/releases/tag/releasegate-v1.0.0) and check its hash against **SHA256SUMS**.
2. Extract it and run the commands below.
3. Open the local URL printed by the server, select a profile and choose **Run**. Open the completed report from **Run history**.

```sh
unzip ReleaseGate.zip
cd ReleaseGate
python3 bootstrap.py --install-dir ./local
python3 releasegate.py serve --install-dir ./local
```

To run all profiles from the CLI, choose a fresh output directory. The full acceptance can take tens of minutes.

```sh
python3 releasegate.py run --install-dir ./local --profile all --out ./acceptance
python3 releasegate.py verify --bundle ./acceptance
```

Open `acceptance/index.html` to review decisions, business-rule comparisons and performance results. To inspect the published run without installing the lab, download **ReleaseGate-evidence.zip** from the release.

## Architecture

| Component | Role |
| --- | --- |
| ReleaseGate workspace and CLI | Provision isolated stacks, select profiles, coordinate runs and package the verdict and evidence |
| ModelForge QA | Generate scenarios from business models and define independent business checks |
| CausalQA | Execute and compare scenarios, check invariants, reduce and replay failures |
| IncidentLab and OrderFlow | Provide the two applications, synthetic test data and known-defect controls |
| LoadTrace QA and k6 | Measure latency and errors using a versioned workload and confirm threshold breaches |

## Verification and scope

Hosted acceptance verified a clean ZIP install, the Chromium workflow from start to report, and all three profiles from the same installation. The offline evidence manifest covers 4,375 files.

[Installed acceptance](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48980583298) · [Browser acceptance](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48979351667) · [Release notes](RELEASE_NOTES.md) · [Pinned versions](components.lock.json) · [MIT license](LICENSE)

The published profiles cover two bundled applications with synthetic data. Testing another service requires an adapter and suitable test data. The performance figures apply to the documented workload and runner. Full deterministic scheduling of internal JVM, PostgreSQL and Kafka events is outside version 1.0.
