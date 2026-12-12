"""Measure a real OrderFlow read path with the published LoadTrace image."""

from contextlib import contextmanager
import json
from pathlib import Path
import socket
import subprocess
import tempfile
import time
from urllib.request import build_opener, ProxyHandler, Request
from uuid import UUID, uuid4

from banking import check_revision, render_report, write_json
from evidence import seal
from releasegate import doctor, LOCK_PATH
from .adapter import serve
from .compose_lab import Stack, unpack_source
from .packaged_inputs import copy_fixture, load_images, verified_source


# Keep the arrival rate within the initial VU pool even when the
# known delay is active. Dropped iterations still invalidate the sample.
DURATION = 20
RATE = 5
SEED = 42
MAX_P99_MS = 650
CONTROL_DELAY_SECONDS = 1.2


class OrderList:
    def __init__(self, app, delay):
        self.app = app
        self.delay = delay

    def action(self, method, path):
        if (method, path) != ("GET", "/orders"):
            raise ValueError("This workload supports only the owned order-list operation")
        orders = self.app.request("GET", "/api/orders")
        if not isinstance(orders, list):
            raise ValueError("OrderFlow did not return an order list")
        if self.delay:
            time.sleep(self.delay)
        return {"orderCount": len(orders)}


@contextmanager
def loadtrace(image, target, out):
    with socket.socket() as reservation:
        reservation.bind(("127.0.0.1", 0))
        port = reservation.getsockname()[1]
    name = "releasegate-loadtrace-" + uuid4().hex
    api = f"http://127.0.0.1:{port}"
    client = build_opener(ProxyHandler({}))

    def request(method, route, payload=None):
        data = json.dumps(payload).encode() if payload is not None else None
        req = Request(api + route, method=method, data=data,
                      headers={"Content-Type": "application/json"})
        with client.open(req, timeout=6) as response:
            return response.read(8 * 1024 * 1024)

    subprocess.run([
        "docker", "run", "--detach", "--name", name, "--network", "host",
        "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
        "--tmpfs", "/data:rw,nosuid,nodev,mode=1777",
        "--env", f"LOADTRACE_BIND=127.0.0.1:{port}",
        "--env", "LOADTRACE_TARGETS=" + json.dumps({"orderflow": {"origin": target}}),
        image,
    ], check=True, capture_output=True, timeout=180)
    try:
        until = time.monotonic() + 30
        while True:
            try:
                request("GET", "/health")
                break
            except OSError:
                if time.monotonic() > until:
                    raise
                time.sleep(0.5)
        yield request
    finally:
        with (out / "loadtrace.log").open("w", encoding="utf-8") as log:
            subprocess.run(["docker", "logs", name], stdout=log, stderr=subprocess.STDOUT,
                           check=False, timeout=15)
        subprocess.run(["docker", "rm", "--force", name], check=True,
                       capture_output=True, timeout=20)


def measure(request, scenario, revision, out):
    created = json.loads(request("POST", "/api/v1/runs", {
        "target": "orderflow", "scenario": scenario, "profile": "ramp",
        "revision": revision, "seed": SEED, "rate": RATE, "seconds": DURATION,
        "max_p99_ms": MAX_P99_MS, "max_error_percent": 0,
    }))
    run_id = UUID(created["id"]).hex
    deadline = time.monotonic() + 100
    while time.monotonic() < deadline:
        record = json.loads(request("GET", f"/api/v1/runs/{run_id}"))
        if record["state"] not in {"queued", "running"}:
            break
        time.sleep(1)
    else:
        raise ValueError("LoadTrace run did not finish in time")
    write_json(out / "loadtrace-result.json", record)
    if record["state"] != "completed":
        raise ValueError("LoadTrace did not complete successfully")
    (out / "loadtrace-report.html").write_bytes(
        request("GET", f"/api/v1/runs/{run_id}/report/html")
    )
    sample = record["overall"]
    if sample["count"] < 65 or sample["dropped"] != 0 or sample["error_percent"] != 0:
        raise ValueError(
            f"Workload coverage insufficient: samples={sample['count']}, "
            f"dropped={sample['dropped']}, errorPercent={sample['error_percent']}"
        )
    return {"id": run_id, "p95": sample["p95"], "p99": sample["p99"],
            "samples": sample["count"], "errors": sample["error_percent"],
            "sla": record["sla"]}


def run_performance(runtime, source, out):
    components = json.loads(LOCK_PATH.read_text(encoding="utf-8"))["components"]
    out.mkdir(parents=True, exist_ok=False)
    result = {
        "schemaVersion": 1, "profile": "orderflow", "runId": str(uuid4()),
        "kind": "performance-acceptance", "status": "RUNNING", "trials": [],
        "components": components,
    }
    write_json(out / "run.json", result)
    try:
        issues = doctor(runtime, "distributed")["issues"]
        if issues:
            raise ValueError("; ".join(issues))
        revision = components["orderflow"]["commit"]
        packaged = verified_source(source, revision)
        if not packaged:
            check_revision(source, revision)
        image = components["loadtrace"]["image"]
        workload = {
            "openapi": "3.1.0", "info": {"title": "OrderFlow list", "version": "1.0"},
            "paths": {"/orders": {"get": {"responses": {"200": {"description": "Order list"}}}}},
        }
        write_json(out / "workload.json", workload)
        with tempfile.TemporaryDirectory(prefix="releasegate-orderflow-perf-") as directory:
            root = Path(directory)
            if packaged:
                copy_fixture(source, root)
                loaded = load_images(source)
                backend_image, image = loaded["clean"], loaded["loadtrace"]
            else:
                unpack_source(source, root, False)
                backend_image = "releasegate-orderflow:performance-" + result["runId"]
                Stack(root, out / "orderflow", backend_image, False).build()
            for index in range(2):
                observations = {}
                for label in ("baseline", "candidate"):
                    delay = CONTROL_DELAY_SECONDS if index == 1 and label == "candidate" else 0
                    trial = out / f"{index + 1}-{label}"
                    trial.mkdir()
                    stack = Stack(root, trial / "orderflow", backend_image, False)
                    stack.configure()
                    with stack.open() as app, serve(OrderList(app, delay)) as target:
                        with loadtrace(image, target, trial) as request:
                            scenario = json.loads(request("POST", "/api/v1/import", workload))["id"]
                            # Each stack is new. Warm both sides with the same direct reads.
                            for _ in range(20):
                                app.request("GET", "/api/orders")
                            observations[label] = measure(request, scenario, revision, trial)
                baseline, candidate = observations["baseline"], observations["candidate"]
                if baseline["sla"] != "pass":
                    raise ValueError("Trusted baseline breached the workload budget")
                relative = candidate["p95"] > max(baseline["p95"] * 2, baseline["p95"] + 200)
                if index == 0:
                    if candidate["sla"] != "pass" or relative:
                        raise ValueError("Identical-version load control did not pass")
                elif candidate["sla"] != "fail" or not relative:
                    raise ValueError("Controlled latency breach was not detected")
                result["trials"].append(observations)
            for label, wait in (("confirmation-baseline", 0), ("confirmation-candidate", CONTROL_DELAY_SECONDS)):
                trial = out / label
                trial.mkdir()
                stack = Stack(root, trial / "orderflow", backend_image, False)
                stack.configure()
                with stack.open() as app, serve(OrderList(app, wait)) as target:
                    with loadtrace(image, target, trial) as request:
                        scenario = json.loads(request("POST", "/api/v1/import", workload))["id"]
                        for _ in range(20):
                            app.request("GET", "/api/orders")
                        record = measure(request, scenario, revision, trial)
                        result[label] = record
            baseline = result["confirmation-baseline"]
            candidate = result["confirmation-candidate"]
            if (baseline["sla"] != "pass" or candidate["sla"] != "fail"
                    or candidate["p95"] <= max(baseline["p95"] * 2, baseline["p95"] + 200)):
                raise ValueError("Fresh performance run did not confirm the same breach")
        result["status"] = "PASSED"
        result["results"] = {"cleanDecision": "PASS", "controlledDecision": "PERFORMANCE_FAIL",
                             "freshConfirmation": True}
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        result.update(status="INCOMPLETE", message=str(error))
    finally:
        if result["status"] == "RUNNING":
            result.update(status="INCOMPLETE", message="Performance acceptance was interrupted")
        write_json(out / "run.json", result)
        render_report(out, result)
        seal(out)
    return 0 if result["status"] == "PASSED" else 4
