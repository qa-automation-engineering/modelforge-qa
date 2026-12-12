# Acceptance status

Version 1.0.0 is a release candidate until all twenty mandatory criteria in SPEC.md are closed by recorded results. A Maven artifact version or Git tag alone is not acceptance.

Implemented: finite typed models, six exploration strategies, deterministic RNG and replay-validated resume, strict bindings, both CausalQA export profiles, compiler/environment preflight, bounded child processes, actual coverage reconciliation, immutable corpus replay, upstream minimization with fresh environments, local Models/Exploration UI, three PostgreSQL/Kafka domain adapters, independent raw-fact verification, clean packaging and dependency/license review tooling.

The `development-completion` branch preserves development snapshots. The `acceptance-candidate` branch runs the final fixed matrix, reduction/fresh replay, Windows/Linux cohorts, browser checks and package validation. Historical failed runs remain available. Final results and source/artifact identities belong in the release acceptance evidence, not in an estimated completion percentage.
