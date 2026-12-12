"""Build the ReleaseGate source distribution from an explicit runtime allowlist."""

import argparse
import hashlib
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


FILES = (
    "README.md", "LICENSE", "components.lock.json", "releasegate.py", "banking.py",
    "evidence.py", "suite.py", "bootstrap.py", "workspace.py", "workspace.html",
    "orderflow/__init__.py", "orderflow/adapter.py", "orderflow/compose_lab.py",
    "orderflow/write_model.py", "orderflow/packaged_inputs.py", "orderflow/run.py", "orderflow/performance.py",
)


def make_package(out):
    root = Path(__file__).resolve().parent
    out.mkdir(parents=True, exist_ok=False)
    archive_path = out / "ReleaseGate.zip"
    with ZipFile(archive_path, "w", compression=ZIP_DEFLATED) as archive:
        for name in sorted(FILES):
            info = ZipInfo(f"ReleaseGate/{name}", date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            archive.writestr(info, (root / name).read_bytes())
    with ZipFile(archive_path) as archive:
        if archive.testzip() is not None:
            raise ValueError("A packaged file failed ZIP integrity verification")
    digest = hashlib.sha256(archive_path.read_bytes()).hexdigest()
    (out / "SHA256SUMS").write_text(f"{digest}  {archive_path.name}\n", encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    make_package(parser.parse_args().out)
