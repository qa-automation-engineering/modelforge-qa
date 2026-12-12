#!/usr/bin/env python3
"""Audit the complete Maven dependency inventory against OSV; errors never pass the gate."""
import argparse
import hashlib
import datetime
import json
from pathlib import Path
import subprocess
import sys
import urllib.request
from urllib.parse import quote

def inventory(root):
    import zipfile
    packages=set()
    for jar in [root/'lab/target/modelforge-lab-1.0.0.jar',root/'target/causalqa.jar']:
        if not jar.is_file():raise ValueError('Missing distribution: '+jar.name)
        with zipfile.ZipFile(jar) as archive:
            for name in archive.namelist():
                if name.startswith('META-INF/maven/') and name.endswith('/pom.properties'):
                    props=dict(line.split('=',1) for line in archive.read(name).decode().splitlines() if '=' in line and not line.startswith('#'))
                    if all(k in props for k in ['groupId','artifactId','version']) and props['groupId'] not in ['io.modelforge','io.causalqa']:
                        packages.add((props['groupId']+':'+props['artifactId'],props['version']))
    if len(packages)<30:raise ValueError('Incomplete shaded distribution inventory')
    return sorted(packages)

def request_json(url, payload=None):
    data = None if payload is None else json.dumps(payload).encode("utf-8")
    request = urllib.request.Request(url, data=data,
        headers={"Content-Type": "application/json", "User-Agent": "ModelForge-security-review/1.0"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response)

def audit(root):
    packages = inventory(root)
    queries = [{"package": {"ecosystem": "Maven", "name": name}, "version": version}
               for name, version in packages]
    results = []
    for start in range(0, len(queries), 64):
        batch = queries[start:start + 64]
        response = request_json("https://api.osv.dev/v1/querybatch", {"queries": batch})
        if len(response.get("results", [])) != len(batch):
            raise ValueError("Incomplete OSV response")
        results.extend(response["results"])
    details, findings = {}, []
    for package, result in zip(packages, results):
        for vulnerability in result.get("vulns", []):
            identifier = vulnerability["id"]
            if identifier not in details:
                details[identifier] = request_json("https://api.osv.dev/v1/vulns/" + quote(identifier, safe=""))
            detail = details[identifier]
            if detail.get("withdrawn"):
                continue
            findings.append({"package": package[0], "version": package[1], "id": identifier,
                "severity": detail.get("database_specific", {}).get("severity", "UNKNOWN"),
                "summary": detail.get("summary", ""),
                "references": [r["url"] for r in detail.get("references", [])
                               if r.get("type") == "ADVISORY"]})
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip()
    return {"status": "FAIL" if findings else "PASS", "scope": "Maven metadata embedded in ModelForge lab and pinned CausalQA distributions; excludes container OS, JDK and dependencies without Maven metadata", "database": "OSV",
            "timestamp": datetime.datetime.now(datetime.timezone.utc).isoformat(),
            "revision": revision, "artifacts": [{"file":str(p.relative_to(root)),"sha256":hashlib.sha256(p.read_bytes()).hexdigest()} for p in [root/"lab/target/modelforge-lab-1.0.0.jar",root/"target/causalqa.jar"]], "packages": len(packages),
            "dependencies": [{"name": name, "version": version} for name, version in packages],
            "findings": findings, "blocking": findings}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    args = parser.parse_args()
    output = args.root / "target/security-audit.json"
    output.parent.mkdir(parents=True, exist_ok=True)
    try:
        report = audit(args.root)
    except Exception as exc:
        report = {"status": "INCONCLUSIVE", "database": "OSV",
                  "timestamp": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                  "error": type(exc).__name__ + ": " + str(exc)}
    output.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print("DEPENDENCY_AUDIT", report["status"], "packages=" + str(report.get("packages", 0)),
          "findings=" + str(len(report.get("findings", []))))
    for finding in report.get("findings", []):
        print(finding["package"], finding["version"], finding["id"], finding["severity"])
    if report["status"] == "INCONCLUSIVE":
        print(report["error"], file=sys.stderr)
        return 2
    return 0 if report["status"] == "PASS" else 1

if __name__ == "__main__":
    sys.exit(main())
