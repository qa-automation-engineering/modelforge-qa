"""Build a runtime archive from the two reviewed binary stages."""

import argparse
import hashlib
from pathlib import Path
import shutil
import tarfile
import tempfile


def copy(source, target):
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target)


def assemble(banking, orderflow, output):
    output.mkdir(parents=True, exist_ok=False)
    with tempfile.TemporaryDirectory(prefix="releasegate-kit-") as folder:
        stage = Path(folder)
        for part in ("runtime", "model", "incident", "bank"):
            directory = banking / part
            if not directory.is_dir():
                raise ValueError(f"Missing binary stage {part}")
        shutil.copytree(banking / "model", stage / "components/modelforge")
        shutil.copytree(banking / "incident", stage / "components/incidentlab")
        shutil.copytree(banking / "bank", stage / "runtime/bank")
        for name in ("modelforge.jar", "causalqa.jar", "compatibility/causalqa.build-receipt.json",
                     "LICENSE", "docs/THIRD_PARTY_NOTICES.md"):
            copy(banking / "runtime" / name, stage / "runtime" / name)
        copy(banking / "runtime/modelforge-lab.jar", stage / "runtime/lab/modelforge-lab.jar")
        image = stage / "components/orderflow"
        for name in ("images.tar.gz", "releasegate-orderflow.json"):
            copy(orderflow / name, image / name)
        shutil.copytree(orderflow / "fixture", image / "fixture")
        license_dir = banking / "licenses"
        if license_dir.exists():
            shutil.copytree(license_dir, stage / "licenses")
        description = stage / "RUNTIME.md"
        description.write_text(
            "# ReleaseGate runtime\n\n"
            "This archive contains binary components and minimal Compose fixtures. "
            "Source revisions and artifact identities are recorded in the packaged receipts. "
            "The LoadTrace image includes k6 2.4.0 and its license. "
            "The corresponding k6 source is published at https://github.com/grafana/k6/tree/v2.4.0.\n",
            encoding="utf-8",
        )
        archive_path = output / "ReleaseGate-runtime-linux-amd64.tar.gz"
        with tarfile.open(archive_path, "w:gz", compresslevel=3) as archive:
            for path in sorted(stage.iterdir()):
                archive.add(path, arcname=path.name)
    with archive_path.open("rb") as record:
        sha = hashlib.file_digest(record, "sha256").hexdigest()
    (output / "SHA256SUMS").write_text(f"{sha}  {archive_path.name}\n", encoding="ascii")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("banking", "orderflow", "output"):
        parser.add_argument("--" + arg, type=Path, required=True)
    args = parser.parse_args()
    assemble(args.banking.resolve(), args.orderflow.resolve(), args.output.resolve())
