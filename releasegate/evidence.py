"""Integrity manifest for a completed or incomplete ReleaseGate evidence bundle."""

import hashlib
import json
from pathlib import Path


MANIFEST = "evidence-manifest.json"


def inventory(root):
    root = root.resolve()
    files = {}
    for path in sorted(root.rglob("*")):
        if path.is_symlink():
            raise ValueError(f"Evidence bundle cannot contain symbolic links: {path.name}")
        if not path.is_file() or path == root / MANIFEST:
            continue
        with path.open("rb") as source:
            files[path.relative_to(root).as_posix()] = {
                "bytes": path.stat().st_size,
                "sha256": hashlib.file_digest(source, "sha256").hexdigest(),
            }
    return files


def seal(root):
    manifest = root / MANIFEST
    pending = manifest.with_suffix(".tmp")
    files = inventory(root)
    pending.write_text(json.dumps({"schemaVersion": 1, "files": files}, indent=2) + "\n",
                       encoding="utf-8")
    pending.replace(manifest)


def verify(root):
    manifest = json.loads((root / MANIFEST).read_text(encoding="utf-8"))
    if manifest.get("schemaVersion") != 1 or manifest.get("files") != inventory(root):
        raise ValueError("Evidence inventory or file digest differs")
    result = json.loads((root / "run.json").read_text(encoding="utf-8"))
    if result.get("status") not in {"PASSED", "INCOMPLETE"}:
        raise ValueError("Evidence does not contain a terminal status")
    return {"integrity": "VERIFIED", "runId": result["runId"], "status": result["status"],
            "files": len(manifest["files"])}
