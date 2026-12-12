# Verification and acceptance

Status: final distributed acceptance is pending. This page must be completed from retained results before publication of 1.0.0.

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
| 8 | Three live domains | PENDING final distributed facts |
| 9 | Twelve prepared defects detected | PENDING final distributed signatures |
| 10 | Fresh repeated matrix | PENDING 54 comparisons |
| 11 | Additional reproductions | PENDING 24 comparisons |
| 12 | Actual reduction plus fresh confirmation | PENDING all three domains; unchanged-length minimization is rejected |
| 13 | Honest coverage counters | Generated/exported/executed/oracle-verified accounting; baseline-invalid 18 executed / 12 verified and transport-incomplete 0 / 0 |
| 14 | Verifiable evidence | PENDING final SQL/Kafka/transport recomputation and manifest verification |
| 15 | Offline LOCAL-LITE | Clean extracted validate/generate/verify/report on Linux and native Windows, exact core JAR identified |
| 16 | FULL-E2E in CI | PENDING complete final workflow and package artifact |
| 17 | Working browser workspace | Real Chromium 1366×768 and 1920×1080; integrated navigation, execution, blocked application gate and saved regression |
| 18 | Scoped dependency/license reviews | PENDING reports bound to final lab JAR; no external security certification |
| 19 | Documentation and clean instructions | Model/binding reference, architecture, integration, limits, troubleshooting and reproducibility |
| 20 | Public repository and verified release | PENDING anonymous source/assets/hash checks |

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
