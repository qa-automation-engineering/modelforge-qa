"""Combine individual ReleaseGate acceptance results without collapsing their facts."""

from pathlib import Path
import subprocess
import sys
import uuid

from banking import launch, write_json
from evidence import seal, verify


def run_suite(layout, out):
    out.mkdir(parents=True, exist_ok=False)
    result = {
        "schemaVersion": 1, "profile": "all", "runId": str(uuid.uuid4()),
        "kind": "full-acceptance", "status": "RUNNING", "profiles": {},
    }
    write_json(out / "run.json", result)
    entries = [
        ("incidentlab", "banking-acceptance", ["--model-source", layout["modelSource"],
                                                "--incidentlab", layout["incidentlab"]]),
        ("orderflow", "orderflow-acceptance", ["--source", layout["orderflow"]]),
        ("loadtrace", "performance-acceptance", ["--source", layout["orderflow"]]),
    ]
    try:
        for name, command, options in entries:
            child = out / name
            try:
                code = launch(
                    [sys.executable, str(Path(__file__).with_name("releasegate.py")), command,
                     "--runtime", layout["runtime"], "--out", str(child), *options],
                    out / f"{name}.log", 5400,
                )
                record = verify(child)
                result["profiles"][name] = {
                    "status": "PASSED" if code == 0 and record["status"] == "PASSED" else "INCOMPLETE",
                    "runId": record["runId"],
                    "report": f"{name}/index.html",
                }
            except (OSError, ValueError, KeyError, subprocess.SubprocessError) as error:
                result["profiles"][name] = {"status": "INCOMPLETE", "message": str(error)}
            write_json(out / "run.json", result)
        result["status"] = (
            "PASSED" if all(item["status"] == "PASSED" for item in result["profiles"].values())
            else "INCOMPLETE"
        )
    finally:
        if result["status"] == "RUNNING":
            result["status"] = "INCOMPLETE"
        write_json(out / "run.json", result)
        rows = []
        for name, item in result["profiles"].items():
            report = f'<a href="{name}/index.html">Report</a>' if "report" in item else ""
            rows.append(f'<li>{name}: {item["status"]} {report}</li>')
        (out / "index.html").write_text(
            '<!doctype html><meta charset="utf-8"><title>ReleaseGate full acceptance</title>'
            f'<h1>ReleaseGate full acceptance</h1><p>{result["status"]}</p><ul>'
            + "".join(rows) + '</ul><p><a href="run.json">Run record</a></p>',
            encoding="utf-8",
        )
        seal(out)
    return 0 if result["status"] == "PASSED" else 4
