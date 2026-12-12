# ReleaseGate distribution verification

The installed-distribution acceptance passed on GitHub Actions on 12 December 2026. Package source: `4e5c6e83aa3f720ab786976b0e73a2fa6df6bfac`.

| Acceptance | Outcome |
| --- | --- |
| IncidentLab | 26 comparisons, 20 expected defect detections, six passing controls. Fresh replay confirmed the reduction from ten to eight steps. |
| OrderFlow | Six comparisons, three passing clean controls and three blocked defect controls. PostgreSQL and Kafka facts were verified. |
| LoadTrace | The clean control passed. A deliberately introduced latency increase was confirmed on a fresh pair. Confirmation p99 was 87.77 ms on the baseline and 1292.79 ms on the controlled candidate at a budget of 650 ms. |
| Clean installation | The user path from ZIP extraction to a completed report passed in Chromium on hosted Linux. |
| Full installed acceptance | All three profiles passed when run from the same installed package. The aggregate evidence manifest was independently rechecked for 4,375 files. |

- [Source package and Chromium acceptance](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48979351667)
- [Final installed acceptance](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48980583298)
- [Verified ZIP and raw evidence](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48980583298/artifacts/16620961895)

`ReleaseGate.zip` SHA-256: `c52ab51e58922aaf0e7a2d6d06233ea0d9cbef357d4ee4aff40399303312f580`.

The package provisions its pinned public dependencies at installation. The tested host was Linux. Source versions and the integrated CausalQA build are pinned in `components.lock.json`. This record applies to the tested distribution and its two owned application profiles.
