# ModelForge QA

Model-based scenario exploration for Java backend systems, with reproducible generation and CausalQA integration.

**Development build 0.1.0; final 1.0 acceptance is open.** The offline core has 38 executed reference checks. Its single-order reference explores 19 exact states and 18 operation histories. Generated plans are separate from real execution evidence.

Requires Java 21. Build from source without downloaded dependencies:

```sh
python scripts/build.py
java -jar target/modelforge.jar validate --model models/orders.json --bindings models/orders.bindings.json
java -Xmx512m -jar target/modelforge.jar generate --model models/orders.json --bindings models/orders.bindings.json --out runs/orders-1
java -jar target/modelforge.jar verify --bundle runs/orders-1
```

Each output directory must be new. A model's finite state changes, parameter domains, guards and atomic effects determine the generated paths. Exports contain explicit business oracles and scoped identity normalization. They require conformance with the selected CausalQA compiler before execution.

Implemented development components: strict exact JSON, finite model interpretation, six exploration strategy paths, bounded traversal, checkpoint/resume, fixture/workflow template expansion, immutable generation bundles, model-path/export recomputation, and a hash-pinned fixture-v1 execution bridge.

The first generated refund case has executed on CLEAN and REFUND_SHORT owned HTTP fixtures: clean allowed, defective refund detected. Both saved bundles were independently rechecked by the selected CausalQA evidence gate. The fixture bridge runs an explicitly selected CausalQA JAR and independently calls its evidence gate. It does not claim Kafka/PostgreSQL distributed execution. Workflow-v2's stable upstream source/artifact contract, full grammar validation, resource hardening, all three domains, the 78-comparison acceptance campaign, full feedback/coverage reconciliation, UI, CI and release remain open. See [the complete specification](docs/SPEC.md) and [implementation status](docs/IMPLEMENTATION_STATUS.md).

No product performance, complete defect recall or engineering-time savings are claimed.
