# ModelForge QA 1.0.0 acceptance

Runtime acceptance passed in [workflow 48952116033](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48952116033), source `1b69fafa59ec4b7aacfb0bbdaf08970ff92f7a55`. It includes 130 core checks, 830 compiler/policy checks, real HTTP controls, corpus replay, browser workflows, 78 PostgreSQL/Kafka comparisons and three actual reductions with fresh confirmation. The Windows/Linux cohort independently matched all 360 canonical artifact sets per OS.

The release assembler uses the accepted CI binaries. Subsequent documentation, notices, verification data and release automation are recorded as explicit changes from that accepted runtime revision. It recomputes raw evidence again, checks 156 unique mandatory run IDs and verifies the source archive against the final Git tree.

The final publication gate is recorded in [verification/publication/v1.0.0.json](https://github.com/qa-automation-engineering/modelforge-qa/blob/main/verification/publication/v1.0.0.json). A complete public release has `PUBLICATION_VERIFIED` there: anonymous asset checksums, the uploaded source archive versus the published tag, and a clean extracted offline run. This post-publication proof follows the frozen release tag and does not change its binaries.

See the [twenty-criterion verification table](VERIFICATION.md) and [release notes](RELEASE_NOTES.md). Historical failed attempts, corrected causes and source snapshots remain in the development history. There is no external independent human reviewer or blind defect custodian; no external certification or general reliability percentage is claimed.
