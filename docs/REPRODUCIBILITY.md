# Reproducing verification

Use Java 21. Generation and LOCAL-LITE need no Maven, Docker or network. Source compilation additionally needs Python 3 and a Java compiler; `python scripts/build.py` runs the 130 core reference, adversarial, artifact, strategy and resource checks.

## Canonical generation

```sh
python scripts/determinism.py --out target/determinism.json
```

Run once on Windows and once on Linux; pass the other result with `--compare path/to/determinism.json`. The fixed cohort is three live models × twenty seeds × six strategies: 360 generated suites per OS. Every canonical file is hashed, rather than comparing only a summary counter. Wall-clock or retained-memory exhaustion fails this test. JAR manifests can record different JDK vendors; byte equality is asserted for generated artifacts, not arbitrary independently built JARs.

## Pinned integration target

The CausalQA source is pinned to `12d10bab20a72ed58a31c5393ca6290a3f688308`. Build in a separate clean destination with `scripts/prepare_causalqa.py`; `--workspace-extension` also builds additive Models/Exploration navigation. The receipt records the original and overlaid POM hashes, unchanged Java-source hashes, build recipe, upstream tests and produced JAR hash. It is an integration build with dependency overlays, not the original upstream binary. The accepted JAR is identified in release evidence; locally built bytes must receive their own hash and conformance check.

The distributed workflow downloads this prepared JAR once and shares that exact artifact between all three domain jobs. IncidentLab is checked out at `9f957bae1b75316ca94514818f26a79b76d0eff7`; the lab verifies its revision and clean working tree before starting it.

## Distributed acceptance

See [.github/workflows/distributed.yml](../.github/workflows/distributed.yml) for the complete build and image versions. Docker must support owned PostgreSQL, Kafka and Toxiproxy containers. Do not point the lab at an existing application database.

Each domain job performs eighteen matrix comparisons (clean, four defects and an allowed change, each repeated three times), eight additional fresh defect reproductions and a multi-step reduction with fresh confirmation. All attempts, including failed and declined reduction proposals, remain in evidence. Baseline and candidate use separate owned state.

```sh
python scripts/verify_lab.py target/distributed-orders --causalqa-jar target/causalqa.jar --jar-sha256 EXACT_HASH
```

Repeat for subscriptions and banking. Verification recomputes SQL ledger/projection state, Kafka payloads, offsets, operation mapping and target decisions. It does not merely read `expectationsMet`. Do not use `--allow-partial` for final acceptance; that option exists only for explicitly incomplete smoke diagnostics.

## Packaging and reviews

`python scripts/package.py --out NEW_DIRECTORY` produces LOCAL-LITE and verifies an extracted copy using validate/generate/verify/report without build tools or proxy configuration. `--full` additionally requires successful dependency and license reports whose artifact hashes match the packaged JARs. Release SHA256SUMS covers the downloadable archives.

`scripts/audit_dependencies.py` checks embedded Maven metadata against OSV; errors are INCONCLUSIVE. `scripts/licenses.py` resolves embedded/inherited Maven license declarations. These reviews exclude JDKs, container operating systems and resources without Maven metadata. NPM production dependencies are reviewed separately. This scope is not a general security certification.

The optional `scripts/compare_methods.py` runs a frozen, paired HTTP refund experiment using an authored exhaustive catalog, stateful random generation and coverage guidance under equal maximum budgets and identical independent oracles. It records real execution and environment setup durations. Its one prepared defect and one repetition cannot support human productivity, statistical reliability or unknown-fault recall claims. Original model/binding authoring effort was not prospectively measured; no labor-savings estimate is claimed.

Historical failures stay in Actions. Final acceptance links specific successful runs and exact source/artifact identities; a later documentation-only commit must show unchanged runtime sources. There is no external independent human reviewer or blind defect custodian in this acceptance.
