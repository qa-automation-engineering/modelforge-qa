"""Build a bank runner that checks pinned binaries instead of using local Git checkouts."""

import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZipFile


INCIDENT_COMMIT = "9f957bae1b75316ca94514818f26a79b76d0eff7"
MODELFORGE_COMMIT = "5de51aa9a98f6bed513e8226bc5f43063eed2009"
CAUSALQA_COMMIT = "12d10bab20a72ed58a31c5393ca6290a3f688308"
ORIGINAL_LAB_SHA256 = "4ca6e452e842cb75b61592fa732158e1b7adba5330e5450dd8417dba51752df1"
CLASS = "io/modelforge/lab/PackagedBankingMain.class"
BANK_JARS = [
    "banking-transfer-service/target/banking-transfer-service-1.0.0-exec.jar",
    "banking-projection-service/target/banking-projection-service-1.0.0-exec.jar",
]


def digest(path):
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def require_source(path, sha):
    command = ["git", "-C", str(path)]
    head = subprocess.check_output([*command, "rev-parse", "HEAD"], timeout=15, text=True)
    changed = subprocess.check_output([*command, "status", "--porcelain"], timeout=15, text=True)
    if head.strip() != sha or changed.strip():
        raise ValueError(f"Expected source {sha} with unchanged tracked files")


def replace_once(source, old, new):
    if source.count(old) != 1:
        raise ValueError("Frozen bank runner no longer matches the expected build input")
    return source.replace(old, new)


def adapt(source):
    source = source.replace("LabCampaign", "PackagedBankingMain")
    source = replace_once(source, '"domain","limit"', '"domain","limit","receipt"')
    source = replace_once(
        source,
        '''String source=git(root,"rev-parse","HEAD"),targetSource=git(jar.getParent().resolve("causalqa"),"rev-parse","HEAD");
        if(!git(incident,"rev-parse","HEAD").equals(BankSide.SOURCE)||!git(incident,"status","--porcelain").isEmpty())throw new IllegalStateException("IncidentLab must be the unchanged frozen release");''',
        '''if(!domain.equals("banking"))throw new IllegalArgumentException("This package contains the banking profile");
        Object receipt=Json.read(Path.of(Objects.requireNonNull(opts.get("receipt"))));
        String source=verifiedCommit(receipt,"/modelForgeCommit"),targetSource=verifiedCommit(receipt,"/causalQACommit");
        if(!verifiedCommit(receipt,"/incidentLabCommit").equals(BankSide.SOURCE))throw new IllegalStateException("Unexpected bank source receipt");
        checkDigest(receipt,"/causalQASha256",jar);
        checkDigest(receipt,"/transferSha256",incident.resolve("banking-transfer-service/target/banking-transfer-service-1.0.0-exec.jar"));
        checkDigest(receipt,"/projectionSha256",incident.resolve("banking-projection-service/target/banking-projection-service-1.0.0-exec.jar"));
        checkDigest(receipt,"/modelSha256",root.resolve("models/banking-live.json"));
        checkDigest(receipt,"/bindingsSha256",root.resolve("models/banking-live.bindings.json"));''',
    )
    start = source.index("    private static String git(")
    end = source.index("\n", start)
    return source[:start] + '''    private static String verifiedCommit(Object receipt,String key){
        String value=Json.str(Json.at(receipt,key));
        if(!value.matches("[0-9a-f]{40}"))throw new IllegalArgumentException("Malformed source receipt: "+key);
        return value;
    }
    private static void checkDigest(Object receipt,String key,Path file)throws java.io.IOException{
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>268435456L)
            throw new java.io.IOException("Missing or oversized packaged file: "+file.getFileName());
        if(!Json.sha(Files.readAllBytes(file)).equals(Json.str(Json.at(receipt,key))))
            throw new java.io.IOException("Packaged digest mismatch: "+file.getFileName());
    }''' + source[end:]


def build(model_source, runtime, incident, target):
    require_source(model_source, MODELFORGE_COMMIT)
    require_source(incident, INCIDENT_COMMIT)
    lab = runtime / "lab/modelforge-lab.jar"
    if digest(lab) != ORIGINAL_LAB_SHA256:
        raise ValueError("Distribution contains an unexpected ModelForge lab JAR")
    causal_receipt = json.loads(
        (runtime / "compatibility/causalqa.build-receipt.json").read_text(encoding="utf-8")
    )
    causal_sha = digest(runtime / "causalqa.jar")
    if (causal_receipt["sourceCommit"] != CAUSALQA_COMMIT
            or causal_receipt["jarSha256"] != causal_sha):
        raise ValueError("CausalQA runtime does not match its source-build receipt")
    target.mkdir(parents=True, exist_ok=False)
    source = model_source / "lab/src/main/java/io/modelforge/lab/LabCampaign.java"
    with tempfile.TemporaryDirectory(prefix="releasegate-bank-compile-") as folder:
        scratch = Path(folder)
        java = scratch / "PackagedBankingMain.java"
        java.write_text(adapt(source.read_text(encoding="utf-8")), encoding="utf-8")
        subprocess.run(
            ["javac", "-Xlint:all", "-Werror", "-cp", str(lab), "-d", folder, str(java)],
            check=True, timeout=120,
        )
        (target / "extension.jar").parent.mkdir(exist_ok=True)
        with ZipFile(target / "extension.jar", "w") as output:
            output.write(scratch / CLASS, CLASS)
    receipt = {
        "schemaVersion": 1,
        "modelForgeCommit": MODELFORGE_COMMIT,
        "causalQACommit": CAUSALQA_COMMIT,
        "incidentLabCommit": INCIDENT_COMMIT,
        "causalQASha256": causal_sha,
        "transferSha256": digest(incident / BANK_JARS[0]),
        "projectionSha256": digest(incident / BANK_JARS[1]),
        "modelSha256": digest(runtime / "models/banking-live.json"),
        "bindingsSha256": digest(runtime / "models/banking-live.bindings.json"),
        "upstreamLabSha256": digest(lab),
        "extensionSha256": digest(target / "extension.jar"),
    }
    (target / "receipt.json").write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("model-source", "runtime", "incident", "target"):
        parser.add_argument("--" + arg, type=Path, required=True)
    args = parser.parse_args()
    build(args.model_source.resolve(), args.runtime.resolve(), args.incident.resolve(),
          args.target.resolve())
