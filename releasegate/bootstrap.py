"""Install ReleaseGate's pinned public runtime into an empty working directory."""

import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
from urllib.request import urlopen
from zipfile import ZipFile
from tarfile import open as open_tar

from releasegate import doctor, LOCK_PATH


SOURCES = {
    "modelforge": "https://github.com/qa-automation-engineering/modelforge-qa.git",
    "causalqa": "https://github.com/qa-automation-engineering/CausalQA.git",
    "incidentlab": "https://github.com/qa-automation-engineering/qa-incidentlab.git",
    "orderflow": "https://github.com/qa-automation-engineering/OrderFlow-API-Quality-Platform.git",
}
ARCHIVE_URL = (
    "https://github.com/qa-automation-engineering/modelforge-qa/"
    "releases/download/v1.0.0/ModelForge-FULL.zip"
)
ARCHIVE_SHA256 = "8bfb23cae2636a59df2da9404b17be4ce26176bdfa935ae791a08e7fc4bec790"


def checkout(url, revision, path):
    path.mkdir(parents=True)
    subprocess.run(["git", "init", "--quiet"], cwd=path, check=True, timeout=30)
    subprocess.run(["git", "fetch", "--quiet", "--depth=1", url, revision],
                   cwd=path, check=True, timeout=180)
    subprocess.run(["git", "checkout", "--quiet", "--detach", "FETCH_HEAD"],
                   cwd=path, check=True, timeout=30)
    head = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=path, text=True, timeout=15)
    if head.strip() != revision:
        raise ValueError(f"{path.name}: source digest does not match the lock")


def install_runtime(root):
    packed = root / "ModelForge-FULL.zip"
    digest = hashlib.sha256()
    size = 0
    with urlopen(ARCHIVE_URL, timeout=45) as incoming, packed.open("wb") as file:
        while chunk := incoming.read(1024 * 1024):
            size += len(chunk)
            if size > 200 * 1024 * 1024:
                raise ValueError("Runtime archive went over its size budget")
            digest.update(chunk)
            file.write(chunk)
    if digest.hexdigest() != ARCHIVE_SHA256:
        raise ValueError("Runtime archive does not match the pinned SHA-256")
    with ZipFile(packed) as archive:
        archive.extractall(root / "runtime")
    packed.unlink()


def install(root):
    root.mkdir(exist_ok=False, parents=True)
    lock = json.loads(LOCK_PATH.read_text(encoding="utf-8"))["components"]
    install_runtime(root)
    runtime = root / "runtime"
    check = doctor(runtime, "distributed")
    if check["issues"]:
        raise ValueError("; ".join(check["issues"]))
    for component, url in SOURCES.items():
        path = (runtime if component == "causalqa" else root / "components") / component
        checkout(url, lock[component]["commit"], path)
    forge = root / "components/modelforge"
    (forge / "target").mkdir()
    shutil.copyfile(runtime / "modelforge.jar", forge / "target/modelforge.jar")
    incident = root / "components/incidentlab"
    subprocess.run([
        "mvn", "-B", "-ntp", "-pl", "banking-transfer-service,banking-projection-service",
        "-am", "-DskipTests", "package",
    ], cwd=incident, timeout=900, check=True)
    return {
        "runtime": str(runtime), "modelSource": str(forge), "incidentlab": str(incident),
        "orderflow": str(root / "components/orderflow"), "runs": str(root / "runs"),
    }


def install_kit(root, kit, sha256):
    with kit.open("rb") as source:
        if hashlib.file_digest(source, "sha256").hexdigest() != sha256:
            raise ValueError("Runtime kit does not match the published SHA-256")
    root.mkdir(exist_ok=False, parents=True)
    with open_tar(kit, "r:gz") as archive:
        for member in archive:
            if not (member.isfile() or member.isdir()):
                raise ValueError("Runtime kit must contain regular files and directories")
            if member.name.startswith("/") or ".." in Path(member.name).parts:
                raise ValueError("Runtime kit contains an unsafe path")
        archive.extractall(root, filter="data")
    runtime = root / "runtime"
    check = doctor(runtime, "distributed")
    if check["issues"]:
        raise ValueError("; ".join(check["issues"]))
    return {
        "runtime": str(runtime), "modelSource": str(root / "components/modelforge"),
        "incidentlab": str(root / "components/incidentlab"),
        "orderflow": str(root / "components/orderflow"), "runs": str(root / "runs"),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--install-dir", type=Path, required=True)
    parser.add_argument("--kit", type=Path)
    parser.add_argument("--kit-sha256")
    args = parser.parse_args()
    if bool(args.kit) != bool(args.kit_sha256):
        parser.error("--kit and --kit-sha256 must be specified together")
    root = args.install_dir.resolve()
    configuration = (install_kit(root, args.kit.resolve(), args.kit_sha256)
                     if args.kit else install(root))
    (root / "workspace.json").write_text(json.dumps(configuration, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
