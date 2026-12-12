# Domain Model v1

The structural contract is [domain-model-v1.schema.json](../schemas/domain-model-v1.schema.json). The semantic compiler additionally checks operand types, finite domains, entity references, paths and outcome guards. See the runnable [single-order model](../models/orders.json), [distributed models](../models) and the detailed design contract in [SPEC.md](SPEC.md), sections 7–13 and 31.

A model declares `schemaVersion`, `id`, `version`, `description`, `bounds`, `variables`, `entities`, `operations`, `constraints`, `invariants`, `goals` and `coverage`. Unknown fields and duplicate JSON keys are errors. Diagnostics include a code, severity, JSON pointer and an available witness.

| Type | Definition |
| --- | --- |
| BOOLEAN | Boolean initial value |
| INTEGER | Exact signed int64, declared bounds and initial value |
| DECIMAL | Exact BigDecimal with bounded scale; no binary floating point |
| ENUM / STRING | Explicit finite values, or a bounded string alphabet and length |
| ENTITY_REF | A declared entity type and permitted slot identities |
| ARRAY | Bounded length and typed items |
| RECORD | Exact declared typed fields |

`nullable: true` admits JSON null; it does not admit missing fields. Financial lab models use integer minor currency units. Operation parameters enumerate finite `values`; the compiler bounds their Cartesian product.

Expressions have one of `{"literal": value}`, `{"var": "/state/path"}`, `{"param": "name"}` or `{"op": "name", "args": [...]}`. Supported operators are `eq`, `ne`, `lt`, `le`, `gt`, `ge`, `add`, `sub`, `mul`, `and`, `or`, `not`, `implies`, `count`, `sum`, `unique`, `contains`, `in` and `before`. `before` examines an explicitly modelled list, not physical time. The compiler checks arity and types before exploration.

An operation declares parameter definitions, a precondition, read/write sets, a binding ID and guarded outcomes. Exactly one outcome must apply for each enabled state/parameter combination. Effects map JSON pointers to expressions and are evaluated simultaneously against the old state. Constraints restrict legal successors; goals describe target states. Independent runtime assertions require explicit oracle bindings, rather than a copy of the observed candidate response.

Entity slots move FREE → LIVE → RETIRED and are not reused in a scenario. Their `$handle` is deterministic and cannot be overwritten by a model effect. A path such as `/entities/order/{target}/amount` substitutes only a validated ENTITY_REF slot. A runtime UUID is captured by the binding and remains distinct on baseline and candidate.

Bindings use the separate [bindings-v1 schema](../schemas/bindings-v1.schema.json). Their operation and oracle IDs must match the model exactly. Unsupported compiler expressions, missing captures or capabilities fail before execution. See [connecting an application](CONNECTING_AN_APPLICATION.md) for environments and transport aliases.

Validate before generation:

```sh
java -jar modelforge.jar validate --model models/orders.json --bindings models/orders.bindings.json
java -jar modelforge.jar explain --model models/orders.json --goal cancel-paid-order
```

A valid model is a checked finite specification, not proof that the specification correctly describes the business. Review it against independent examples and observed backend facts.
