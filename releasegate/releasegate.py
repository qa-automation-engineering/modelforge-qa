"""ReleaseGate runtime prerequisite and provenance checks."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess


LOCK_PATH = Path(__file__).with_name("components.lock.json")


def command(*args):
    """Run a bounded read-only prerequisite check."""
    binary = shutil.which(args[0])
    if not binary:
        return False, f"{args[0]} was not found on PATH"
    try:
        result = subprocess.run(
            [binary, *args[1:]], capture_output=True, text=True, timeout=10,
            check=False,
        )
    except (OSError, subprocess.TimeoutExpired) as error:
        return False, str(error)
    message = (result.stdout or result.stderr).strip().splitlines()
    return result.returncode == 0, message[0][:400] if message else ""


def validate_runtime(runtime, lock):
    issues = []
    for name, component in lock["components"].items():
        if "file" not in component:
            continue
        path = (runtime / component["file"]).resolve()
        if not path.is_relative_to(runtime) or not path.is_file():
            issues.append(f"{name}: required runtime artifact missing")
            continue
        with path.open("rb") as source:
            digest = hashlib.file_digest(source, "sha256").hexdigest()
        if digest != component["sha256"]:
            issues.append(f"{name}: SHA-256 mismatch")

    receipt_path = runtime / "compatibility" / "causalqa.build-receipt.json"
    try:
        receipt = json.loads(receipt_path.read_text(encoding="utf-8"))
        causalqa = lock["components"]["causalqa"]
        if (receipt.get("sourceCommit") != causalqa["commit"]
                or receipt.get("jarSha256") != causalqa["sha256"]):
            issues.append("causalqa: build receipt does not match the lock")
    except (OSError, ValueError, AttributeError):
        issues.append("causalqa: build receipt is missing or invalid")
    return issues


def doctor(runtime, mode):
    lock = json.loads(LOCK_PATH.read_text(encoding="utf-8"))
    issues = validate_runtime(runtime, lock)
    java_ok, java = command("java", "-version")
    if not java_ok or not re.search(r'version "21(?:[.+"-])', java):
        issues.append(f"Java 21 is required. Detected: {java}")
    if mode == "distributed":
        docker_ok, docker = command("docker", "info", "--format", "{{.ServerVersion}}")
        if not docker_ok:
            issues.append(f"Docker server is required: {docker}")
        compose_ok, compose = command("docker", "compose", "version", "--short")
        if not compose_ok:
            issues.append(f"Docker Compose is required: {compose}")
    return {
        "schemaVersion": 1,
        "mode": mode,
        "status": "BLOCKED" if issues else "PREREQUISITES_OK",
        "issues": issues,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    check = commands.add_parser("doctor", help="Validate local runtime prerequisites")
    check.add_argument("--runtime", required=True, type=Path)
    check.add_argument("--mode", choices=["http-control", "distributed"], required=True)
    banking = commands.add_parser("banking-acceptance", help="Run the full banking matrix")
    banking.add_argument("--runtime", required=True, type=Path)
    banking.add_argument("--model-source", required=True, type=Path)
    banking.add_argument("--incidentlab", required=True, type=Path)
    banking.add_argument("--out", required=True, type=Path)
    orderflow = commands.add_parser("orderflow-acceptance", help="Run the OrderFlow refund controls")
    orderflow.add_argument("--runtime", required=True, type=Path)
    orderflow.add_argument("--source", required=True, type=Path)
    orderflow.add_argument("--out", required=True, type=Path)
    orderflow.add_argument("--repetitions", type=int, choices=range(1, 4), default=3)
    performance = commands.add_parser("performance-acceptance", help="Run the LoadTrace controls")
    performance.add_argument("--runtime", required=True, type=Path)
    performance.add_argument("--source", required=True, type=Path)
    performance.add_argument("--out", required=True, type=Path)
    serve = commands.add_parser("serve", help="Open the loopback ReleaseGate workspace")
    serve.add_argument("--install-dir", type=Path)
    serve.add_argument("--runtime", type=Path)
    serve.add_argument("--model-source", type=Path)
    serve.add_argument("--incidentlab", type=Path)
    serve.add_argument("--orderflow", type=Path)
    serve.add_argument("--runs", type=Path)
    serve.add_argument("--port", type=int, default=18782)
    verify = commands.add_parser("verify", help="Check a retained evidence bundle")
    verify.add_argument("--bundle", type=Path, required=True)
    run = commands.add_parser("run", help="Run an acceptance profile in a prepared installation")
    run.add_argument("--install-dir", type=Path, required=True)
    run.add_argument("--profile", choices=["incidentlab", "orderflow", "loadtrace", "all"], required=True)
    run.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    if args.command == "banking-acceptance":
        from banking import run_banking
        return run_banking(
            args.runtime.resolve(), args.model_source.resolve(),
            args.incidentlab.resolve(), args.out.resolve(),
        )
    if args.command == "orderflow-acceptance":
        from orderflow.run import run_orderflow
        return run_orderflow(
            args.runtime.resolve(), args.source.resolve(), args.out.resolve(), args.repetitions,
        )
    if args.command == "performance-acceptance":
        from orderflow.performance import run_performance
        return run_performance(args.runtime.resolve(), args.source.resolve(), args.out.resolve())
    if args.command == "serve":
        from workspace import serve_workspace
        if args.install_dir:
            layout = json.loads((args.install_dir / "workspace.json").read_text(encoding="utf-8"))
            paths = [Path(layout[key]) for key in
                     ("runs", "runtime", "modelSource", "incidentlab", "orderflow")]
        else:
            paths = [args.runs, args.runtime, args.model_source, args.incidentlab, args.orderflow]
            if any(path is None for path in paths):
                serve.error("Provide --install-dir or every source and runtime path")
        serve_workspace(*(path.resolve() for path in paths), args.port)
        return 0
    if args.command == "verify":
        from evidence import verify as verify_bundle
        try:
            print(json.dumps(verify_bundle(args.bundle.resolve()), indent=2))
        except (OSError, ValueError, KeyError) as error:
            print(json.dumps({"integrity": "INVALID", "message": str(error)}))
            return 4
        return 0
    if args.command == "run":
        layout = json.loads((args.install_dir / "workspace.json").read_text(encoding="utf-8"))
        runtime, output = Path(layout["runtime"]).resolve(), args.out.resolve()
        if args.profile == "all":
            from suite import run_suite
            return run_suite(layout, output)
        if args.profile == "incidentlab":
            from banking import run_banking
            return run_banking(runtime, Path(layout["modelSource"]).resolve(),
                               Path(layout["incidentlab"]).resolve(), output)
        source = Path(layout["orderflow"]).resolve()
        if args.profile == "orderflow":
            from orderflow.run import run_orderflow
            return run_orderflow(runtime, source, output, 3)
        from orderflow.performance import run_performance
        return run_performance(runtime, source, output)
    result = doctor(args.runtime.resolve(), args.mode)
    print(json.dumps(result, indent=2))
    return 4 if result["issues"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
