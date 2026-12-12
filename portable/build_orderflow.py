"""Build two frozen OrderFlow images, retaining only runtime provisioning files."""

import argparse
import gzip
import json
from pathlib import Path
import shutil
import subprocess
import tempfile

from banking import check_revision
from orderflow.compose_lab import Stack, unpack_source
from orderflow.packaged_inputs import digest, RECEIPT


REVISION = "0a6aadf72c0a0473d7bbb0a157579594dc70b7d3"
LOADTRACE = ("ghcr.io/qa-automation-engineering/loadtrace-qa@sha256:"
             "ac134e28343d08273744381726ebb40f43767b8a6781ca820aaca05f363541b5")
FILES = (
    "docker-compose.yml", "infrastructure/kafka/init.sh", "infrastructure/nginx/default.conf",
    "infrastructure/postgres/init.sh", "scripts/init-env.sh", "LICENSE",
)
DIRECTORIES = ("infrastructure/wiremock/mappings", "infrastructure/wiremock/notification-mappings")


def build(source, out):
    check_revision(source, REVISION)
    out.mkdir(parents=True, exist_ok=False)
    fixture = out / "fixture"
    for name in FILES:
        dest = fixture / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source / name, dest)
    for name in DIRECTORIES:
        shutil.copytree(source / name, fixture / name)
    images = {}
    with tempfile.TemporaryDirectory(prefix="releasegate-orderflow-build-") as folder:
        temporary = Path(folder)
        for label in ("clean", "defect"):
            root = temporary / label
            root.mkdir()
            unpack_source(source, root, label == "defect")
            tag = f"releasegate-orderflow-package:{REVISION[:8]}-{label}"
            Stack(root, out / label, tag, label == "defect").build()
            image_id = subprocess.check_output(
                ["docker", "image", "inspect", tag, "--format", "{{.Id}}"], text=True, timeout=30,
            ).strip()
            images[label] = {"tag": tag, "id": image_id}
        subprocess.run(["docker", "pull", LOADTRACE], timeout=300, check=True)
        tag = "releasegate-loadtrace-package:1.0.1"
        subprocess.run(["docker", "tag", LOADTRACE, tag], timeout=30, check=True)
        image_id = subprocess.check_output(
            ["docker", "image", "inspect", LOADTRACE, "--format", "{{.Id}}"],
            text=True, timeout=30,
        ).strip()
        images["loadtrace"] = {"tag": tag, "id": image_id, "origin": LOADTRACE}
        raw = temporary / "images.tar"
        subprocess.run(["docker", "save", "--output", str(raw),
                        *(record["tag"] for record in images.values())], timeout=300, check=True)
        with raw.open("rb") as incoming, gzip.open(out / "images.tar.gz", "wb", compresslevel=3) as stream:
            shutil.copyfileobj(incoming, stream)
    receipt = {
        "schemaVersion": 1, "sourceCommit": REVISION, "images": images,
        "archiveSha256": digest(out / "images.tar.gz"),
        "fixtures": {path.relative_to(fixture).as_posix(): digest(path)
                     for path in sorted(fixture.rglob("*")) if path.is_file()},
    }
    (out / RECEIPT).write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    build(args.source.resolve(), args.out.resolve())
