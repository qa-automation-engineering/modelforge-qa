# Verification and acceptance

Runtime acceptance: **PASS**, recorded in [workflow 48952116033](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48952116033), source `1b69fafa59ec4b7aacfb0bbdaf08970ff92f7a55`. Final publication is verified separately in [publication/v1.0.0.json](https://github.com/qa-automation-engineering/modelforge-qa/blob/main/verification/publication/v1.0.0.json); its `PUBLICATION_VERIFIED` result closes criterion 20 after the frozen release is downloadable.

The tool is accepted by detecting prepared faulty targets and keeping their application gates blocked. A green tool acceptance job does not approve the intentionally faulty application candidate.

## Mandatory gates

| # | Criterion | Evidence / state |
| --- | --- | --- |
| 1 | Pinned CausalQA compatibility | Both export profiles, 830 actual compiler/policy checks, integration receipt and exact JAR hash |
| 2 | Executable typed model | Published schemas; 38 independent reference and 28 adversarial checks |
| 3 | Six distinct strategies | 29 strategy semantics checks, fixed witnesses and seeds |
| 4 | Determinism and resume | 360 canonical artifact sets per OS match across Windows/Linux; checkpoint tamper/replay checks |
| 5 | Enforced resource bounds | 22 resource/process checks under a 512 MiB heap; structured partial/cancelled outcomes |
| 6 | Valid fixture-v1 and workflow-v2 exports | 830 compiler/policy checks; live HTTP controls separately recorded |
| 7 | Independent oracle mapping | Clean, defective-candidate, equally defective baseline and incomplete-transport controls |
| 8 | Three live domains | PASS — orders, subscriptions and banking on real PostgreSQL/Kafka |
| 9 | Twelve prepared defects detected | PASS — all four prepared variants in each of three domains |
| 10 | Fresh repeated matrix | PASS — 54 comparisons, three fresh repeats per matrix variant |
| 11 | Additional reproductions | PASS — two additional fresh reproductions of each prepared defect |
| 12 | Actual reduction plus fresh confirmation | PASS — orders 14→12, subscriptions 20→16, banking 10→8 workflow steps; same signature in a fresh replay for each |
| 13 | Honest coverage counters | Generated/exported/executed/oracle-verified accounting; baseline-invalid 18 executed / 12 verified and transport-incomplete 0 / 0 |
| 14 | Verifiable evidence | PASS — separate raw-fact recomputation for all 78 comparisons and three reductions; 156 unique mandatory side run IDs |
| 15 | Offline LOCAL-LITE | Clean extracted validate/generate/verify/report on Linux and native Windows, exact core JAR identified |
| 16 | FULL-E2E in CI | PASS — all four final jobs succeeded; extracted FULL/LOCAL-LITE packaging verified in CI |
| 17 | Working browser workspace | Real Chromium 1366×768 and 1920×1080; integrated navigation, execution, blocked application gate and saved regression |
| 18 | Scoped dependency/license reviews | PASS in stated scope — OSV 0 findings / 43 embedded Maven dependency versions; 64 Maven license records and three MIT frontend packages resolved; NPM production audit 0 findings |
| 19 | Documentation and clean instructions | Model/binding reference, architecture, integration, limits, troubleshooting and reproducibility |
| 20 | Public repository and verified release | Publication gate — [durable anonymous verification report](https://github.com/qa-automation-engineering/modelforge-qa/blob/main/verification/publication/v1.0.0.json), checked after release publication |

## Test catalog mapping

| Catalog | Concrete evidence |
| --- | --- |
| M01–M05 | ModelVerification and AdversarialVerification: strict documents, typed simultaneous effects, independent enumerated states/histories, invalid models and diagnostics |
| M06–M08 | Six OS/model determinism reports; CLI and adversarial digest/checkpoint tamper/resume checks |
| M09–M12 | Pinned TargetConformance, workflow controls, independent runtime capture IDs, invalid-baseline control |
| M13–M16 | Raw negative-operation state checks; CampaignVerifier corruption checks; separate coverage counters and retained relevant history |
| M17–M19 | Fresh upstream minimization and replay; policy/model-prefix verification; capability and compiler/environment preflight |
| M20–M22 | ResourceVerification; credential canary; owned backend/reset identities; browser jobs, persistence and offline reports |
| M23–M24 | Three fresh repeats per matrix variant, two additional reproductions per defect, extracted packages and public release verification |

## Interpretation limits

Prepared faults are known benchmark fixtures. Their detection does not estimate recall on unknown backends. There is no external independent human reviewer or blind defect custodian. The independent raw-fact verifier is separate software in this repository, not a third-party attestation.

The paired HTTP experiment compares an authored exhaustive catalog, stateful random generation and coverage guidance on one prepared refund defect. All three execute eighteen complete cases: six confirmed signals on the faulty target and none on clean. Execution/oracle batch durations and environment setup durations are recorded per arm in the raw comparison, with one repetition. This experiment does not establish a general speed advantage. Original model/binding authoring labor was not prospectively recorded; no labor-savings claim is made.

The interpreter microbenchmark covers 1k/10k/100k interpreted transitions with two warmups and five measured runs. It is not explorer or backend throughput. Raw timings, CPU measurements, heap and peak RSS are retained in release evidence. No universal deterministic scheduling, arbitrary-application compatibility or full-space denominator is claimed for partial exploration.


## Concrete retained counterexample

Orders matrix trial 001 uses case `43240873d0a94462e26eb8cc1944eb88b66d6d1c15e3846d56d8e5181fde9250`: CREATE with units=3 and price=1, PAY, RETRY_PAY. SQL ledger facts show captured=3 on baseline and captured=6 on DOUBLE_CAPTURE. The scenario, model-to-observation mapping, original rows and broker facts are retained in the acceptance evidence under `distributed/distributed-orders/trial-001`.

The final review covers Maven metadata in the two distributed JARs and production NPM dependencies of the pinned frontend. JDKs, container operating systems and non-Maven bundled resources outside that inventory are excluded. The review is a dated dependency/license assessment, not a general security certification. Full original frontend MIT notices and integrity records accompany the release.
