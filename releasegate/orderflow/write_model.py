"""Generate the versioned model and bindings for the OrderFlow refund control."""

import hashlib
import json
from pathlib import Path
import sys


def canonical(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def eq(left, right):
    return {"op": "eq", "args": [left, right]}


def state_is(state):
    return eq({"var": "/state"}, {"literal": state})


def operation(name, before, after, extra_effects=None):
    effects = {"/state": {"literal": after}}
    effects.update(extra_effects or {})
    return {
        "id": name.upper(), "parameters": {}, "precondition": state_is(before),
        "outcomes": [{"id": "success", "guard": {"literal": True}, "effects": effects,
                      "result": {}, "events": []}],
        "reads": ["/state"], "writes": list(effects), "bindingId": name,
        "idempotency": {"mode": "STATE"},
    }


def step(key, method, path, *, wait_for=None):
    template = {"component": "orderflow", "method": method, "path": path, "expectStatus": 200}
    if wait_for:
        template["await"] = {
            "path": "/body/state", "equals": wait_for, "attempts": 40, "intervalMs": 150,
        }
    return {"key": key, "template": template}


def build():
    model = {
        "schemaVersion": 1, "id": "orderflow-refund", "version": "1.0",
        "description": "OrderFlow capture and cancellation with exact refundable balance",
        "bounds": {"maxEntities": 0, "maxSteps": 3, "maxStates": 4},
        "variables": {
            "state": {"type": "ENUM", "values": ["NEW", "ORDERED", "CAPTURED", "CANCELLED"],
                      "initial": "NEW"},
            "balance": {"type": "INTEGER", "min": 0, "max": 123, "initial": 0},
        },
        "entities": {},
        "operations": [
            operation("create", "NEW", "ORDERED"),
            operation("capture", "ORDERED", "CAPTURED", {"/balance": {"literal": 123}}),
            operation("cancel", "CAPTURED", "CANCELLED", {"/balance": {"literal": 0}}),
        ],
        "invariants": [{
            "id": "orderflow-exact-balance",
            "expression": {"op": "or", "args": [
                {"op": "and", "args": [
                    state_is("CAPTURED"), eq({"var": "/balance"}, {"literal": 123}),
                ]},
                {"op": "and", "args": [
                    {"op": "not", "args": [state_is("CAPTURED")]},
                    eq({"var": "/balance"}, {"literal": 0}),
                ]},
            ]},
            "oracleBindingId": "orderflow-exact-balance",
        }, {
            "id": "orderflow-order-created",
            "expression": {"op": "implies", "args": [
                state_is("ORDERED"), eq({"var": "/balance"}, {"literal": 0}),
            ]},
            "oracleBindingId": "orderflow-order-created",
        }],
        "constraints": [],
        "coverage": {"metrics": ["STATES", "TRANSITIONS", "GOALS", "ORACLES"], "historyDepth": 3},
        "goals": [{"id": "cancel-captured-order", "predicate": state_is("CANCELLED")}],
    }
    observation = {"$mf": "observation", "key": "balance", "suffix": "recorded"}
    creation = {"$mf": "observation", "key": "create", "suffix": "recorded"}
    expected = {"literal": {"$mf": "expected", "path": "/balance"}}
    bindings = {
        "schemaVersion": 1, "modelId": model["id"],
        "modelDigest": hashlib.sha256(canonical(model).encode()).hexdigest(),
        "targetProfile": "workflow-v2", "requiredCapabilities": ["workflow-v2"],
        "operations": {
            "create": {"steps": [step("create", "POST", "/order")], "captures": {}, "normalization": []},
            "capture": {"steps": [
                step("settled", "GET", "/state", wait_for="FULFILLING"),
                step("balance", "GET", "/balance"),
            ], "captures": {}, "normalization": []},
            "cancel": {"steps": [
                step("cancel", "POST", "/cancel"),
                step("settled", "GET", "/state", wait_for="CANCELLED"),
                step("balance", "GET", "/balance"),
            ], "captures": {}, "normalization": []},
        },
        "oracles": {"orderflow-exact-balance": {
            "operationBindings": ["capture", "cancel"],
            "requiredObservations": [observation],
            "expression": {"op": "and", "args": [
                eq({"observation": observation, "path": f"/body/{field}"}, expected)
                for field in ("netCaptured", "refundable")
            ]},
        }, "orderflow-order-created": {
            "operationBindings": ["create"],
            "requiredObservations": [creation],
            "expression": eq({"observation": creation, "path": "/body/created"},
                             {"literal": True}),
        }},
    }
    return model, bindings


if __name__ == "__main__":
    target = Path(sys.argv[1])
    target.mkdir(parents=True, exist_ok=True)
    for name, value in zip(("model.json", "bindings.json"), build(), strict=True):
        (target / name).write_text(canonical(value) + "\n", encoding="utf-8")
