"""Loopback workspace for starting and inspecting ReleaseGate acceptance jobs."""

from datetime import datetime, timezone
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import secrets
import subprocess
import sys
from threading import Lock, Thread
from urllib.parse import unquote, urlsplit
from uuid import UUID, uuid4

from banking import write_json


PROFILES = {"incidentlab", "orderflow", "loadtrace", "all"}


def now():
    return datetime.now(timezone.utc).isoformat()


class Workspace:
    def __init__(self, runs, runtime, model_source, incidentlab, orderflow):
        self.runs = runs
        self.layout = {
            "runtime": str(runtime), "modelSource": str(model_source),
            "incidentlab": str(incidentlab), "orderflow": str(orderflow), "runs": str(runs),
        }
        self.lock = Lock()
        self.current = None
        self.token = secrets.token_urlsafe(32)

    def history(self):
        records = []
        for record in sorted(self.runs.glob("*/job.json"), key=lambda p: p.stat().st_mtime,
                             reverse=True)[:30]:
            try:
                entry = json.loads(record.read_text(encoding="utf-8"))
            except (OSError, ValueError):
                continue
            records.append(entry)
        return records

    def start(self, profile, parent=None):
        with self.lock:
            if self.current is not None:
                raise RuntimeError("Wait for the active job to finish")
            directory = self.runs / uuid4().hex
            directory.mkdir()
            result = {
                "jobId": directory.name, "profile": profile, "status": "RUNNING",
                "startedAt": now(),
            }
            if parent:
                result["replayOf"] = parent
            write_json(directory / "workspace.json", self.layout)
            write_json(directory / "job.json", result)
            self.current = result["jobId"]
            Thread(target=self.execute, args=(directory, result), daemon=True).start()
            return result

    def execute(self, directory, result):
        profile = result["profile"]
        args = [
            sys.executable, str(Path(__file__).with_name("releasegate.py")), "run",
            "--install-dir", str(directory), "--profile", profile,
            "--out", str(directory / "result"),
        ]
        try:
            with (directory / "job.log").open("w", encoding="utf-8") as log:
                process = subprocess.run(args, stdout=log, stderr=subprocess.STDOUT, timeout=5400)
                status = json.loads((directory / "result" / "run.json").read_text(encoding="utf-8"))
            result["status"] = "PASSED" if process.returncode == 0 and status["status"] == "PASSED" else "INCOMPLETE"
            result["runId"] = status["runId"]
            result["message"] = status.get("message", "")
        except (OSError, ValueError, subprocess.SubprocessError) as error:
            result.update(status="INCOMPLETE", message=str(error))
        finally:
            result["finishedAt"] = now()
            write_json(directory / "job.json", result)
            with self.lock:
                self.current = None


def serve_workspace(runs, runtime, model_source, incidentlab, orderflow, port):
    runs.mkdir(parents=True, exist_ok=True)
    workspace = Workspace(runs, runtime, model_source, incidentlab, orderflow)
    for job in workspace.history():
        if job["status"] == "RUNNING":
            job.update(status="INCOMPLETE", message="Previous workspace process stopped",
                       finishedAt=now())
            write_json(runs / job["jobId"] / "job.json", job)

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            path = urlsplit(self.path).path
            if path == "/":
                self.send(document().replace("RELEASEGATE_TOKEN", workspace.token).encode(), "text/html")
            elif path == "/api/jobs":
                self.send_json(workspace.history())
            elif path.startswith("/runs/"):
                self.report(path)
            else:
                self.send_error(HTTPStatus.NOT_FOUND)

        def do_POST(self):
            if (
                urlsplit(self.path).path != "/api/jobs"
                or self.headers.get("Origin") != f"http://127.0.0.1:{self.server.server_port}"
                or not secrets.compare_digest(self.headers.get("X-ReleaseGate-Token", ""), workspace.token)
            ):
                self.send_error(HTTPStatus.FORBIDDEN)
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if not 0 < length <= 2048:
                    raise ValueError("Invalid request size")
                payload = json.loads(self.rfile.read(length))
                parent = payload.get("replayOf")
                if parent is not None:
                    if parent != UUID(parent).hex:
                        raise ValueError("Invalid run ID")
                    prior = json.loads((runs / parent / "job.json").read_text(encoding="utf-8"))
                    if prior["status"] == "RUNNING":
                        raise ValueError("The original run is still active")
                    profile = prior["profile"]
                else:
                    profile = payload["profile"]
                if profile not in PROFILES:
                    raise ValueError("Unknown profile")
                self.send_json(workspace.start(profile, parent), HTTPStatus.ACCEPTED)
            except (ValueError, KeyError, TypeError, OSError, AttributeError) as error:
                self.send_json({"message": str(error)}, HTTPStatus.BAD_REQUEST)
            except RuntimeError as error:
                self.send_json({"message": str(error)}, HTTPStatus.CONFLICT)

        def report(self, path):
            try:
                _, _, token, name = path.split("/", 3)
                job = UUID(token).hex
                file = unquote(name)
                root = (runs / job / "result").resolve()
                report = (root / file).resolve()
                if (token != job or not root.is_relative_to(runs)
                        or not report.is_relative_to(root) or not report.is_file()):
                    raise ValueError("Report not found")
                direct = file in {"index.html", "run.json"}
                if not direct:
                    manifest = json.loads((root / "evidence-manifest.json").read_text(encoding="utf-8"))
                    if file not in manifest["files"] or report.name not in {
                        "index.html", "run.json",
                        "report.html", "loadtrace-report.html", "baseline-raw-facts.json",
                        "candidate-raw-facts.json", "matrix-summary.json", "reduction.json",
                    }:
                        raise ValueError("Unsupported report path")
                content = report.read_bytes()
            except (ValueError, OSError, KeyError):
                self.send_error(HTTPStatus.NOT_FOUND)
                return
            self.send(content, "text/html" if file.endswith(".html") else "application/json")

        def send_json(self, value, status=HTTPStatus.OK):
            self.send(json.dumps(value).encode(), "application/json", status)

        def send(self, body, media, status=HTTPStatus.OK):
            self.send_response(status)
            self.send_header("Content-Type", media + "; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, *_):
            pass

    with ThreadingHTTPServer(("127.0.0.1", port), Handler) as server:
        print(f"ReleaseGate http://127.0.0.1:{server.server_port}", flush=True)
        server.serve_forever()


def document():
    return Path(__file__).with_name("workspace.html").read_text(encoding="utf-8")
