# Implementation status

Version: 0.1.0 development checkpoint. Final 1.0 is not accepted.

Implemented: strict exact JSON, finite typed values and model effects, bounded state/history traversal, stable SplitMix64 vectors, initial strategy implementations, cancellation/checkpoint resume, explicit template bindings, CausalQA fixture/workflow export shapes, generation bundle manifests, model-path/export recomputation, hash-pinned fixture-v1 compiler/execution/evidence-gate bridge.

Executed offline checks: 38. Independent single-order reference: 19 states and 18 histories. Generated artifacts have zero claimed executed/oracle-verified coverage until separate execution evidence exists.

Unclosed mandatory scope includes full model static typing and adversarial checkpoint validation, output/memory/deadline hardening, full entity lifecycle/strategy conformance, stable workflow-v2 upstream lock, three independent domain adapters, actual coverage reconciliation, repro/minimization integration, full 78-comparison distributed acceptance campaign, UI, CI execution, security/license review and final publication.

The full requirements remain in SPEC.md. This checkpoint does not reduce or waive them. A local CausalQA JAR may be used for development only after checking its exact SHA-256; a JAR hash alone does not establish a source revision or a stable release contract. Its own acceptance is separate.

First vertical execution: one generated CREATE→CONFIRM→CANCEL case with model-derived refund assertions ran through the selected CausalQA distribution on fresh owned HTTP fixtures. CLEAN: EXPECTED_CHANGE, complete=true, releaseAllowed=true, CLI/gate exit 0. REFUND_SHORT: REGRESSION, complete=true, CLI/gate exit 2, signatures invariant|refund-exact-3 and s003-snapshot:ledger|VALUE|/refunded. Two independent baseline/candidate pairs were collected. PostgreSQL/Kafka distributed infrastructure was not involved and this is not the final 78-comparison acceptance campaign.

Development-only CausalQA artifact SHA-256: c88ba8f37cde707a0eef78129681f48c09ff91042d17b6eedb228137ecdd3fa5. Its source-to-artifact release provenance is not accepted. The upstream implementation is still changing; final workflow-v2 integration requires a committed, tested compatibility lock.
