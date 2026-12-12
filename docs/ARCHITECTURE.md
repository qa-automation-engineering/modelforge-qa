# Architecture

ModelForge is a Java 21 model-based testing engine. Its core runs without network access or third-party runtime libraries. It interprets a finite business model, explores legal operation histories, and exports explicit scenarios and independent business rules to CausalQA.

```mermaid
flowchart TD
  M["Finite domain model + bindings"] --> G["Typed compiler and bounded explorer"]
  G --> S["Immutable scenario suite"]
  S --> C["Pinned CausalQA executor and analyzer"]
  C --> V["Evidence verification and coverage reconciliation"]
  V --> R["Confirmed regression corpus and fresh replay"]
```

The model compiler owns types, preconditions, simultaneous effects and finite entity lifecycles. The explorer owns six strategy implementations, a versioned random generator, bounded retained history and replay-validated checkpoints. Binding expansion owns the mapping from logical operations to concrete step IDs and invariant instances. CausalQA owns HTTP/native execution, semantic comparison, business invariant verdicts, evidence bundles and dependency-closed minimization.

`CausalBridge` preflights every generated export before execution, admits explicit capabilities, invokes only a selected hash-pinned JAR and retains all selected, unselected, failed and cancelled obligations. `CampaignVerifier` repeats model exploration/export, validates source/run identities and calls the upstream evidence gate on temporary copies. Executed pairs and oracle-verified pairs are separate counters. An invalid baseline cannot approve a candidate.

`CausalReducer` delegates to CausalQA's minimizer. An explicit lab factory creates fresh subjects outside each comparison. ModelForge admits only complete logical prefixes with valid model transitions. Invalid proposals are recorded as BLOCKED without network execution. A fresh comparison must confirm the same observed signature before a reduction is confirmed. Budget exhaustion never proves global minimality.

The distributed lab is a separate application. PostgreSQL transactions and outboxes run in authoritative service JVMs; separate projection JVMs consume actual Kafka records. Banking runs the frozen IncidentLab release unchanged. Commands use generated parameters and order. The independent Python verifier recomputes observed business state from SQL rows, broker payloads, offsets and recorded transport attempts. It does not trust a saved PASS flag or normalized-state field.

The local Models/Exploration workspace uses loopback HTTP, exact Host/Origin checks, a session nonce for mutations and one generation/execution worker. Jobs persist their terminal or interrupted status. Imported documents cannot choose commands, executable paths, server destinations or credentials. JSON editors send raw strings so the browser cannot round int64 seeds or model values. The optional CausalQA React extension adds explicit companion navigation; existing comparison pages are preserved.

## Compatibility and distribution

The standalone core and LOCAL-LITE package require Java 21. FULL adds an isolated CausalQA integration build, exact artifact/recipe identities, dependency notices and the acceptance lab. The integration recipe keeps upstream Java sources unchanged and records a dependency-management overlay. It is labelled as an integration build, not the upstream published binary. The Docker transport overlay preserves the pinned docker-java API and replaces relocated Apache HTTP libraries; its Maven recipe is shipped.

ModelForge does not infer a complete business specification from OpenAPI, determinize arbitrary JVM/SQL/Kafka scheduling, or prove an infinite system correct. Distributed race/ack-loss operations are explicit owned-lab capabilities. A partial exploration has an unknown full denominator.
