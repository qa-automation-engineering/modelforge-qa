"""Provision verified runtime images and minimal Compose fixtures from a distribution."""

import hashlib
import json
from pathlib import Path
import shutil
import subprocess


RECEIPT = "releasegate-orderflow.json"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verified_source(root, revision):
    receipt = root / RECEIPT
    if not receipt.is_file():
        return False
    status = json.loads(receipt.read_text(encoding="utf-8"))
    if status.get("schemaVersion") != 1 or status.get("sourceCommit") != revision:
        raise ValueError("OrderFlow package revision does not match the version lock")
    fixture = root / "fixture"
    actual = {path.relative_to(fixture).as_posix() for path in fixture.rglob("*") if path.is_file()}
    if set(status["fixtures"]) != actual:
        raise ValueError("OrderFlow fixture inventory differs from the receipt")
    for name in sorted(actual):
        path = fixture / name
        if path.is_symlink() or not path.resolve().is_relative_to(fixture.resolve()):
            raise ValueError(f"Unsafe OrderFlow fixture path: {name}")
        if digest(path) != status["fixtures"][name]:
            raise ValueError(f"Modified OrderFlow fixture: {name}")
    images = root / "images.tar.gz"
    if not images.is_file() or images.is_symlink() or digest(images) != status["archiveSha256"]:
        raise ValueError("OrderFlow image archive differs from the receipt")
    return True


def load_images(root):
    receipt = json.loads((root / RECEIPT).read_text(encoding="utf-8"))
    subprocess.run(["docker", "load", "--input", str(root / "images.tar.gz")],
                   check=True, timeout=300, capture_output=True, text=True)
    result = {}
    for name in ("clean", "defect", "loadtrace"):
        image = receipt["images"][name]
        actual = subprocess.check_output(
            ["docker", "image", "inspect", image["tag"], "--format", "{{.Id}}"],
            timeout=30, text=True,
        ).strip()
        if image["id"] != actual:
            raise ValueError(f"OrderFlow image digest mismatch: {name}")
        result[name] = image["tag"]
    return result


def copy_fixture(source, destination):
    shutil.copytree(source / "fixture", destination, dirs_exist_ok=True)
