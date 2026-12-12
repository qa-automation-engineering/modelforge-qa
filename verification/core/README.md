# Core verification evidence

The six model/OS reports and comparison preserve the data from [core run 48945346800](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48945346800), source `618664c8e7407c2a106e3970ee23cf572a0c0a32`. They cover 360 complete canonical artifact comparisons per OS: three models, twenty seeds and six strategies. Core Java, models, schemas, UI and deterministic-generation scripts are unchanged in the subsequent accepted runtime candidate.

`target-conformance-830.json` records actual compiler/policy checks against integration JAR SHA256 `eabd8ea8a89b4c533c128a807330e054cb3d12bdf8e2cdd45a86cb4939075d8e`. This is compiler conformance, not live backend execution. Distributed facts, reproductions and reductions belong in the separate release acceptance bundle.

These reports replace development-era evidence in the current tree. Historical snapshots remain in Git history. Exact final source revisions and source-congruence checks are recorded in the release manifest.

Git normalizes repository JSON line endings to LF. The release evidence retains the original downloaded artifact files; the Windows/Linux claim compares the recorded digests of canonical generated files, not OS-specific report text line endings.
