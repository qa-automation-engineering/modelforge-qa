# ReleaseGate 1.0.0

ReleaseGate is a reproducible release-verification lab for distributed backends. Compare a baseline and candidate, verify business invariants against HTTP, PostgreSQL and Kafka observations, and run a separately confirmed performance check.

Download **ReleaseGate.zip** for the installer, **ReleaseGate-evidence.zip** for the offline results, and **SHA256SUMS** to verify both archives. The installer provisions pinned public dependencies. Clean installation and browser operation were verified on hosted Linux with Java 21, Python 3.12, Git, Maven, Docker and Compose v2.

## Accepted results

- **IncidentLab:** 26 real comparisons, including 6 passing controls and 20 expected detections. A 10-step case was reduced to 8 steps and reproduced on fresh infrastructure.
- **OrderFlow:** 3 clean comparisons passed and 3 candidates with an intentionally incorrect refundable balance were blocked. PostgreSQL and Kafka facts were checked.
- **LoadTrace:** baseline and unchanged candidate passed. The controlled latency breach was confirmed on a fresh pair, with p99 of 87.77 ms versus 1292.79 ms against a 650 ms budget.
- **Delivery:** all profiles passed from one installed ZIP. The evidence inventory contains 4,375 verified files.

[Product guide](https://github.com/qa-automation-engineering/modelforge-qa/tree/releasegate-integration/releasegate) · [Installed acceptance](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48980583298) · [Clean-install browser check](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48979351667)
