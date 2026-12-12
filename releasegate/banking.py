"""Run and independently verify banking acceptance with the frozen components."""

from datetime import datetime, timezone
from html import escape
import json
from pathlib import Path
import subprocess
import sys
import uuid
from urllib.parse import quote

from evidence import seal
from releasegate import LOCK_PATH, command, doctor


def write_json(path, value):
    pending = path.with_suffix(".tmp")
    pending.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")
    pending.replace(path)


def launch(args, log, timeout):
    with log.open("w", encoding="utf-8") as output:
        return subprocess.run(
            args, stdout=output, stderr=subprocess.STDOUT, timeout=timeout,
        ).returncode


def check_revision(path, expected):
    ok, revision = command("git", "-C", str(path), "rev-parse", "HEAD")
    if not ok or revision != expected:
        raise ValueError(f"{path.name}: expected Git revision {expected}, got {revision}")
    ok, changed = command("git", "-C", str(path), "status", "--porcelain")
    if not ok or changed:
        raise ValueError(f"{path.name}: expected an unchanged source checkout")


def require_verified(evidence, verifier_result):
    expected = {
        "status": "RAW_FACTS_RECOMPUTED", "domain": "banking",
        "comparisons": 26, "complete": True,
    }
    if any(verifier_result.get(key) != value for key, value in expected.items()):
        raise ValueError("Independent verifier did not confirm the banking matrix")
    if verifier_result.get("reduction", {}).get("freshReplay") is not True:
        raise ValueError("Independent verifier did not confirm fresh replay")
    summary = json.loads((evidence / "matrix-summary.json").read_text(encoding="utf-8"))
    results = summary["results"]
    if (summary.get("complete") is not True or summary.get("expectationsMet") is not True
            or len(results) != 26):
        raise ValueError("Incomplete banking matrix")
    variants = [
        "CLEAN", "NO_IDEMPOTENCY", "DUPLICATE_APPLY", "LOST_ACK_RETRY",
        "UNSAFE_CONCURRENCY", "ALLOWED_METADATA",
    ]
    expected_order = variants * 3 + variants[1:5] * 2
    for index, (result, variant) in enumerate(zip(results, expected_order, strict=True)):
        if (result.get("planIndex") != index or result.get("variant") != variant
                or result.get("expectationMet") is not True):
            raise ValueError(f"Banking matrix obligation failed at index {index}")
    reduction = json.loads(
        (evidence / "reduction" / "reduction.json").read_text(encoding="utf-8")
    )
    before = reduction["upstream"]["originalSteps"]
    after = reduction["upstream"]["reducedSteps"]
    if not isinstance(before, int) or not isinstance(after, int) or not 0 < after < before:
        raise ValueError("Reduction report does not contain a shorter scenario")
    return {
        "comparisons": 26,
        "regressionsDetected": 20,
        "passingControls": 6,
        "reduction": {"originalSteps": before, "reducedSteps": after,
                      "signature": reduction["signature"], "freshReplay": True},
    }


def render_report(run, result):
    details = result.get("results", {})
    rows = "".join(
        f"<tr><th>{escape(key)}</th><td>{escape(str(value))}</td></tr>"
        for key, value in details.items()
    )
    diagnostic = escape(result.get("message", ""))
    title = f'ReleaseGate {escape(result["profile"])} acceptance'
    supported = {"report.html", "loadtrace-report.html", "baseline-raw-facts.json",
                 "candidate-raw-facts.json", "matrix-summary.json", "reduction.json"}
    evidence = [path for path in sorted(run.rglob("*"))
                if path.name in supported and path.is_file() and not path.is_symlink()]
    links = "".join(
        f'<li><a href="{quote(path.relative_to(run).as_posix())}">'
        f'{escape(path.relative_to(run).as_posix())}</a></li>'
        for path in evidence[:50]
    )
    evidence_section = f"<h2>Evidence</h2><ul>{links}</ul>" if links else ""
    (run / "index.html").write_text(
        '<!doctype html><html lang="en"><meta charset="utf-8">'
        '<meta name="viewport" content="width=device-width, initial-scale=1">'
        f'<title>{title}</title>'
        '<style>body{font:16px system-ui;margin:3rem auto;max-width:60rem;padding:0 1rem}'
        'td,th{padding:.5rem;text-align:left;border-bottom:1px solid #ccc}</style>'
        f'<h1>{title}</h1><p>{escape(result["status"])}</p>'
        f'<p>{diagnostic}</p><table>{rows}</table>{evidence_section}'
        '<p><a href="run.json">Run record</a></p>',
        encoding="utf-8",
    )


def run_banking(runtime, model_source, incidentlab, run):
    lock = json.loads(LOCK_PATH.read_text(encoding="utf-8"))["components"]
    run.mkdir(parents=True, exist_ok=False)
    result = {
        "schemaVersion": 1, "runId": str(uuid.uuid4()), "profile": "incidentlab",
        "kind": "banking-acceptance", "status": "RUNNING",
        "startedAt": datetime.now(timezone.utc).isoformat(),
        "components": lock,
    }
    write_json(run / "run.json", result)
    try:
        prerequisite = doctor(runtime, "distributed")
        if prerequisite["issues"]:
            raise ValueError("; ".join(prerequisite["issues"]))
        packaged = runtime / "bank" / "receipt.json"
        if packaged.is_file():
            from hashlib import file_digest
            receipt = json.loads(packaged.read_text(encoding="utf-8"))
            expected_commits = {
                "modelForgeCommit": lock["modelforge"]["commit"],
                "incidentLabCommit": lock["incidentlab"]["commit"],
                "causalQACommit": lock["causalqa"]["commit"],
            }
            if any(receipt.get(key) != sha for key, sha in expected_commits.items()):
                raise ValueError("Packaged banking source receipts do not match the version lock")
            extension = packaged.with_name("extension.jar")
            with extension.open("rb") as binary:
                if file_digest(binary, "sha256").hexdigest() != receipt["extensionSha256"]:
                    raise ValueError("Packaged banking launcher digest mismatch")
        else:
            check_revision(model_source, lock["modelforge"]["commit"])
            check_revision(incidentlab, lock["incidentlab"]["commit"])
            check_revision(runtime / "causalqa", lock["causalqa"]["commit"])
        model_jar = runtime / lock["modelforge"]["file"]
        copied_jar = model_source / "target/modelforge.jar"
        if not copied_jar.is_file() or copied_jar.read_bytes() != model_jar.read_bytes():
            raise ValueError("The ModelForge source verifier requires the pinned JAR in target/")
        jar = runtime / lock["causalqa"]["file"]
        evidence = run / "evidence"
        lab_jar = runtime / lock["bankingLab"]["file"]
        if packaged.is_file():
            import os
            runner = ["-cp", os.pathsep.join(map(str, (extension, lab_jar))),
                      "io.modelforge.lab.PackagedBankingMain", "--receipt", str(packaged)]
        else:
            runner = ["-jar", str(lab_jar)]
        if launch([
            "java", "-Xmx768m", *runner,
            "--root", str(model_source), "--out", str(evidence), "--causalqa", str(jar),
            "--incident", str(incidentlab), "--domain", "banking",
        ], run / "campaign.log", 2700):
            raise ValueError("Banking campaign failed. See campaign.log")
        if launch([
            sys.executable, str(model_source / "scripts/verify_lab.py"), str(evidence),
            "--causalqa-jar", str(jar), "--jar-sha256", lock["causalqa"]["sha256"],
        ], run / "verifier.log", 1200):
            raise ValueError("Independent evidence verification failed. See verifier.log")
        verifier = json.loads((run / "verifier.log").read_text(encoding="utf-8").splitlines()[-1])
        result["results"] = require_verified(evidence, verifier)
        result["status"] = "PASSED"
    except (ValueError, OSError, subprocess.TimeoutExpired) as error:
        result.update(status="INCOMPLETE", message=str(error))
    finally:
        if result["status"] == "RUNNING":
            result.update(status="INCOMPLETE", message="Banking acceptance was interrupted")
        result["finishedAt"] = datetime.now(timezone.utc).isoformat()
        write_json(run / "run.json", result)
        render_report(run, result)
        seal(run)
    print(json.dumps(result, indent=2))
    return 0 if result["status"] == "PASSED" else 4
