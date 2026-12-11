# ModelForge QA

Model-based scenario exploration for Java backend systems, with reproducible generation and CausalQA integration.

**Development 0.2.0. Final 1.0 acceptance is open.** Generated coverage and actual execution are separate. The dependency-free Java 21 core has 130 executed checks, including independent reference catalogs, serialized artifact tampering, six strategy semantics and owned-process resource guards.

```sh
python scripts/build.py
java -jar target/modelforge.jar validate --model models/orders.json --bindings models/orders.bindings.json
java -Xmx512m -jar target/modelforge.jar generate --model models/orders.json --bindings models/orders.bindings.json --out runs/orders-1
java -jar target/modelforge.jar verify --bundle runs/orders-1
java -jar target/modelforge.jar report --bundle runs/orders-1 --out runs/orders-1.html
```

Java 21 is required. Each output path must be new. A packaged core can run generation, verification and reporting without Maven, Docker, network access or an LLM. Live execution additionally requires an explicitly pinned CausalQA distribution and separately configured owned environments.

Finite typed models define operations, guards, exact effects, invariants and goals. Six strategies explore bounded states and relevant histories. Exports carry concrete observed business oracles and scoped normalization; the selected CausalQA compiler checks every exported plan before network execution. Campaign ingestion independently re-gates saved evidence, verifies provenance and derives actual coverage.

A development fixture experiment detected a short refund in a generated CREATE → CONFIRM → CANCEL history: the model required the full captured amount, while the candidate ledger refunded one minor unit less. This is an owned HTTP-fixture proof, not the pending distributed PostgreSQL/Kafka acceptance.

[Core contract and limits](docs/CORE.md) · [Implementation status](docs/IMPLEMENTATION_STATUS.md) · [Complete specification](docs/SPEC.md) · [MIT license](LICENSE)

Three distributed-lab models are included. Their live adapters, 78-comparison acceptance campaign, full replay/minimization integration, workspace UI, hosted CI and release remain mandatory open gates. Model bounds, explicit file/output guards and adapter capabilities limit every result. No complete recall on unknown applications or performance superiority is claimed.
