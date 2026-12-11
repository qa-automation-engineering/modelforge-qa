# Implementation status

Version: 0.2.0 development. Final 1.0 acceptance remains open.

Implemented: strict bounded JSON and published schema validation; symbolic expression/path typing; immutable finite models and entity lifecycle; six separately verified strategies; deterministic root/case seeds; bounded state/history traversal; atomic frontier admission; replay-validated checkpoints; complete suite and export recomputation; pure target/compiler/environment preflight; explicit capability locks; bounded owned child processes; immutable campaign inventories; target-recomputed coverage reconciliation; CLI goal explanation/export/resume/ingestion/coverage; autonomous HTML report.

Executed offline checks: 130 (38 reference, 28 adversarial, 13 serialized CLI artifacts, 29 strategy checks including twenty fixed seeds, 22 resource/process checks under a 512 MiB heap). The independent order reference has 19 states and 18 histories; the independent entity lifecycle catalog has nine states.

Three live-lab model/binding pairs are present (orders, subscriptions, banking). Their existence does not establish live acceptance. Orders and banking have completed finite development traversals; subscriptions currently reaches its explicit output budget and reports PARTIAL. All three expose their actual planned coverage and zero live credit before verified ingestion.

A separate clean source build of CausalQA commit 856994d9ca5cf44231e49ddfc99733d21f191b3b succeeded. Build receipt and source-file hashes are recorded under compatibility/. Conformance and live acceptance against that exact artifact are still being run; the receipt is not a published upstream release attestation.

Earlier 0.1 development proof: one generated CREATE→CONFIRM→CANCEL case ran against fresh CLEAN and REFUND_SHORT owned HTTP fixtures. The clean pair was allowed; the defective pair exposed the refund invariant and ledger difference. Both were independently re-gated. These two pairs used an older development artifact and are not the required PostgreSQL/Kafka matrix or current-version acceptance.

Open mandatory gates: current pinned artifact conformance and real workflow execution; independent campaign tamper controls; three real distributed domain adapters; 54 fresh matrix comparisons plus 24 reproductions; minimized counterexample/fresh replay and corpus; Linux/Windows twenty-seed comparison; full resource/benchmark evidence; Models/Exploration workspace integration and browser verification; hosted FULL-E2E; dependency/license/security review; final documentation and public release/download verification. SPEC.md remains authoritative. No requirement is waived by this checkpoint.
