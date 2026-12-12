# ModelForge QA 1.0.0

Model-based scenario exploration for Java backend systems, with reproducible generation and CausalQA integration.

Define a finite typed model, generate legal operation histories, execute them through the pinned CausalQA integration target, and retain a reproducible counterexample when a business invariant fails. The release includes six exploration strategies, replay-validated checkpoints, strict bindings, separate planned/executed/verified coverage, immutable regression replay and a local Models/Exploration workspace.

## Verified results

- 130 independent core/reference, adversarial, artifact, strategy and resource checks.
- 830 real compiler/policy conformance checks across fixture-v1 and workflow-v2 exports.
- 360 canonical artifact sets per OS matched across Windows and Linux: three models, twenty seeds and six strategies.
- 54 fresh distributed matrix comparisons and 24 additional reproductions across orders, subscriptions and banking; all twelve prepared defect variants detected.
- Actual reductions with fresh signature confirmation: orders 14→12 steps, subscriptions 20→16, banking 10→8.
- SQL rows, Kafka payloads/offsets and transport attempts independently recomputed; 156 unique mandatory baseline/candidate run IDs.
- Browser checks at 1366×768 and 1920×1080, real workflow controls and native Windows offline core verification.
- Scoped dependency review: zero OSV findings across 43 embedded Maven dependency versions; zero NPM production findings. License records resolve 64 Maven component entries and three MIT frontend packages.

[Runtime acceptance workflow](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48952116033) · [Detailed verification](https://github.com/qa-automation-engineering/modelforge-qa/blob/main/docs/VERIFICATION.md) · [Anonymous publication proof](https://github.com/qa-automation-engineering/modelforge-qa/blob/main/verification/publication/v1.0.0.json)

## Downloads

`ModelForge-LOCAL-LITE.zip` needs Java 21 and runs generation, verification, reports and the browser workspace without Maven, Docker or network access. Run `Start-ModelForge.ps1` on Windows or `sh start.sh` on Linux, then open http://127.0.0.1:18781.

`ModelForge-FULL.zip` adds the CausalQA integration target, the acceptance lab, compatibility contracts, build recipes and dependency/license records. Backend execution needs explicit isolated environments; the distributed lab additionally needs Docker and its images. The included CausalQA binary is an identified integration build with dependency overlays and additive companion navigation, not a relabelled upstream published binary.

`ModelForge-source.zip` contains the exact frozen release source tree. `ModelForge-acceptance-evidence.zip` retains the raw runtime proof and review records. `release-manifest.json` identifies accepted runtime and release-source revisions; `SHA256SUMS` covers the supplied archives and manifest. The separate post-publication proof verifies anonymous downloads and source/tag consistency without altering the frozen assets.

## Limits

Models and bindings require application-specific authoring and review. Exploration is bounded; a partial result has no known full-space denominator. The owned lab macros do not determinize arbitrary JVM, SQL or Kafka systems. Detection of prepared defects is not an estimate of unknown-fault recall. The paired small HTTP comparison establishes no general speed advantage; original model/binding authoring labor was not prospectively measured. There is no external independent human reviewer or blind defect custodian, and the scoped reviews are not a security certification.
