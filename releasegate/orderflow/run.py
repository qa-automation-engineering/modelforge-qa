"""Run the OrderFlow refund comparison on isolated real stacks."""

from contextlib import ExitStack
import json
import subprocess
from pathlib import Path
import tempfile
from uuid import UUID, uuid4

from banking import check_revision, launch, render_report, write_json
from evidence import seal
from releasegate import doctor, LOCK_PATH
from .adapter import serve
from .compose_lab import Stack, unpack_source
from .write_model import build
from .packaged_inputs import copy_fixture, load_images, verified_source


def verify_facts(facts):
    order = str(UUID(facts["orderId"]))
    if facts["payment"] != {"captured": 123, "refunded": 123, "status": "REFUNDED"}:
        raise ValueError("Persisted payment does not show exact capture and refund")
    for kind in ("PAYMENT_CAPTURED", "PAYMENT_REFUNDED"):
        if not any(order in json.dumps(event) and kind in json.dumps(event) for event in facts["events"]):
            raise ValueError(f"Missing correlated Kafka event {kind}")


def run_orderflow(runtime, source, out, repetitions):
    components = json.loads(LOCK_PATH.read_text(encoding="utf-8"))["components"]
    out.mkdir(parents=True, exist_ok=False)
    result = {
        "schemaVersion": 1, "profile": "orderflow", "runId": str(uuid4()),
        "kind": "orderflow-acceptance", "status": "RUNNING", "trials": [],
        "components": components,
    }
    write_json(out / "run.json", result)
    try:
        issues = doctor(runtime, "distributed")["issues"]
        if issues:
            raise ValueError("; ".join(issues))
        packaged = verified_source(source, components["orderflow"]["commit"])
        if not packaged:
            check_revision(source, components["orderflow"]["commit"])
        model, bindings = build()
        write_json(out / "model.json", model)
        write_json(out / "bindings.json", bindings)
        forge = ["java", "-Xmx512m", "-jar", str(runtime / components["modelforge"]["file"])]
        causal = ["--causalqa-jar", str(runtime / components["causalqa"]["file"]),
                  "--jar-sha256", components["causalqa"]["sha256"]]
        suite = out / "suite"
        if launch(forge + [
            "generate", "--model", str(out / "model.json"), "--bindings", str(out / "bindings.json"),
            "--out", str(suite),
        ], out / "generate.log", 60):
            raise ValueError("OrderFlow model failed generation")
        generation = json.loads((suite / "generation.json").read_text(encoding="utf-8"))
        witness = next(item["id"] for item in generation["cases"]
                       if item["path"][-1]["operation"] == "CANCEL")
        with tempfile.TemporaryDirectory(prefix="releasegate-orderflow-") as directory:
            roots = [Path(directory) / variant for variant in ("clean", "defect")]
            if packaged:
                loaded = load_images(source)
                images = [loaded["clean"], loaded["defect"]]
            else:
                images = [f"releasegate-orderflow:{variant}-{result['runId']}"
                          for variant in ("clean", "defect")]
            for index, variant in enumerate(("clean", "defect")):
                roots[index].mkdir()
                if packaged:
                    copy_fixture(source, roots[index])
                else:
                    unpack_source(source, roots[index], index == 1)
                    Stack(roots[index], out / variant, images[index], index == 1).build()
            for repeat in range(repetitions):
                for candidate in ("clean", "defect"):
                    trial = out / f"{repeat + 1}-{candidate}"
                    trial.mkdir()
                    sides = []
                    for role in ("baseline", "candidate"):
                        faulty = role == "candidate" and candidate == "defect"
                        index = int(faulty)
                        stack = Stack(roots[index], trial / role, images[index], faulty)
                        stack.configure()
                        sides.append(stack)
                    with ExitStack() as stack:
                        apps = [stack.enter_context(side.open()) for side in sides]
                        environments = []
                        for role, app in zip(("baseline", "candidate"), apps, strict=True):
                            uri = stack.enter_context(serve(app))
                            env = trial / (role + ".json")
                            write_json(env, {"version": role, "baseUri": uri})
                            environments.append(env)
                        campaign = trial / "campaign"
                        exit_code = launch(forge + [
                            "execute", "--suite", str(suite), "--case", witness, "--out", str(campaign),
                            "--baseline", str(environments[0]), "--candidate", str(environments[1]),
                            "--variant", candidate.upper(), *causal,
                        ], trial / "execution.log", 180)
                        if exit_code != 3:
                            raise ValueError(f"Selected-case campaign failed with exit {exit_code}")
                        record = json.loads((campaign / "execution-index.json").read_text(encoding="utf-8"))
                        selected = next(row for row in record["results"] if row["caseId"] == witness)
                        if not selected.get("complete"):
                            raise ValueError("OrderFlow selected comparison is incomplete")
                        if candidate == "clean":
                            expected = selected.get("releaseAllowed") is True
                        else:
                            expected = (
                                selected["status"] == "REGRESSION" and selected["releaseAllowed"] is False
                                and any("invariant|orderflow-exact-balance-" in s
                                        for s in selected["signatures"])
                            )
                        if not expected:
                            raise ValueError("OrderFlow decision did not match the predeclared expectation")
                        for role, app, side in zip(("baseline", "candidate"), apps, sides, strict=True):
                            facts = side.facts(app.order_id)
                            write_json(trial / f"{role}-raw-facts.json", facts)
                            verify_facts(facts)
                    result["trials"].append({"repeat": repeat + 1, "candidate": candidate,
                                             "status": selected["status"], "complete": True,
                                             "signatures": selected["signatures"]})
                    write_json(out / "run.json", result)
        result["status"] = "PASSED"
        result["results"] = {"comparisons": len(result["trials"]), "rawFactsVerified": True}
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        result.update(status="INCOMPLETE", message=str(error))
    finally:
        if result["status"] == "RUNNING":
            result.update(status="INCOMPLETE", message="OrderFlow acceptance was interrupted")
        write_json(out / "run.json", result)
        render_report(out, result)
        seal(out)
    return 0 if result["status"] == "PASSED" else 4
