#!/usr/bin/env python3
"""Prepare clean LOCAL-LITE/FULL distributions and verify LOCAL-LITE without Maven, Docker or network."""
import argparse,pathlib,subprocess,shutil,json,hashlib,zipfile,tempfile,os
ROOT=pathlib.Path(__file__).resolve().parents[1]
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def copy(source,dest):dest.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(source,dest)
def zip_tree(root,dest):
 with zipfile.ZipFile(dest,'w',zipfile.ZIP_DEFLATED,compresslevel=9) as z:
  for p in sorted(root.rglob('*')):
   if p.is_file():z.write(p,str(p.relative_to(root)).replace('\\','/'))
def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--out',type=pathlib.Path,required=True);p.add_argument('--full',action='store_true');p.add_argument('--conformance-dir',type=pathlib.Path,default=ROOT/'target/conformance');args=p.parse_args();out=args.out.resolve();out.mkdir(parents=True,exist_ok=False);lite=out/'LOCAL-LITE';lite.mkdir();copy(ROOT/'target/modelforge.jar',lite/'modelforge.jar');copy(ROOT/'LICENSE',lite/'LICENSE');shutil.copytree(ROOT/'models',lite/'models');shutil.copytree(ROOT/'schemas',lite/'schemas');
 for name in ['CORE.md','ARCHITECTURE.md','CONNECTING_AN_APPLICATION.md','THIRD_PARTY_NOTICES.md','MODEL_REFERENCE.md','REPRODUCIBILITY.md','SPEC.md']:copy(ROOT/'docs'/name,lite/'docs'/name)
 (lite/'start.sh').write_text('#!/bin/sh\nset -eu\ncd -- "$(dirname -- "$0")"\nif [ "$#" -gt 0 ]; then exec java -Xmx512m -jar modelforge.jar "$@"; fi\nexec java -Xmx512m -jar modelforge.jar serve --workspace data --models models --port 18781\n');(lite/'start.sh').chmod(0o755)
 (lite/'Start-ModelForge.ps1').write_text('''$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if ($args.Count -gt 0) { & java -Xmx512m -jar modelforge.jar @args }
    else { & java -Xmx512m -jar modelforge.jar serve --workspace data --models models --port 18781 }
    exit $LASTEXITCODE
} finally { Pop-Location }
''')
 (lite/'START_HERE.md').write_text('''# ModelForge QA

Install Java 21. Run `Start-ModelForge.ps1` on Windows or `sh start.sh` on Linux. Open http://127.0.0.1:18781.

This LOCAL-LITE distribution runs validation, generation, verification and reports offline. Java source compilation, Maven, Docker and a model server are not required. Real backend execution additionally requires an explicit hash-pinned CausalQA target and isolated environments. See docs/CONNECTING_AN_APPLICATION.md.

CLI example: `java -jar modelforge.jar generate --model models/orders.json --bindings models/orders.bindings.json --out example-suite`.
''')
 manifest={'schemaVersion':1,'sourceCommit':subprocess.check_output(['git','rev-parse','HEAD'],cwd=ROOT,text=True).strip(),'coreJarSha256':sha(lite/'modelforge.jar'),'requiredJava':21,'kind':'LOCAL-LITE','networkRequired':False};(lite/'distribution.json').write_text(json.dumps(manifest,indent=2));zip_tree(lite,out/'ModelForge-LOCAL-LITE.zip')
 with tempfile.TemporaryDirectory(prefix='modelforge-clean-install-') as name:
  clean=pathlib.Path(name);zipfile.ZipFile(out/'ModelForge-LOCAL-LITE.zip').extractall(clean);env={k:v for k,v in os.environ.items() if not k.lower().endswith('_proxy')};commands=[['validate','--model','models/orders.json','--bindings','models/orders.bindings.json'],['generate','--model','models/orders.json','--bindings','models/orders.bindings.json','--out','suite'],['verify','--bundle','suite'],['report','--bundle','suite','--out','report.html']];results=[]
  for command in commands:
   r=subprocess.run(['java','-Xmx512m','-jar','modelforge.jar']+command,cwd=clean,env=env,capture_output=True,text=True,timeout=120);assert r.returncode==0,(command,r.stderr);results.append({'command':command,'exit':r.returncode})
  assert (clean/'report.html').is_file();(out/'clean-install.json').write_text(json.dumps(dict(status='VERIFIED',scope='Extracted LOCAL-LITE without build tools or proxy configuration',commands=results),indent=2))
 if args.full:
  audit=json.loads((ROOT/'target/security-audit.json').read_text());licenses=json.loads((ROOT/'target/license-inventory.json').read_text());assert audit['status']=='PASS' and licenses['unresolved']==0,'FULL package requires completed dependency/license review'
  for item in audit['artifacts']:assert sha(ROOT/item['file'])==item['sha256'],'Audited artifact changed'
  full=out/'FULL';shutil.copytree(lite,full);copy(ROOT/'target/causalqa.jar',full/'causalqa.jar');copy(ROOT/'target/causalqa.build-receipt.json',full/'compatibility/causalqa.build-receipt.json');copy(ROOT/'lab/target/modelforge-lab-1.0.0.jar',full/'lab/modelforge-lab.jar');copy(ROOT/'docker-transport/pom.xml',full/'build-recipes/docker-transport/pom.xml');
  for name in ['prepare_causalqa.py','integrate_workspace.py']:copy(ROOT/'scripts'/name,full/'build-recipes'/name)
  for name in ['security-audit.json','license-inventory.json']:copy(ROOT/'target'/name,full/'verification'/name)
  (full/'start-suite.sh').write_text("""#!/bin/sh
set -eu
cd -- "$(dirname -- "$0")"
java -Xmx512m -jar causalqa.jar serve --store causalqa-evidence --port 18780 &
causal_pid=$!
trap 'kill "$causal_pid" 2>/dev/null || true' EXIT INT TERM
java -Xmx512m -jar modelforge.jar serve --workspace data --models models --port 18781
""");(full/'start-suite.sh').chmod(0o755)
  (full/'Start-Suite.ps1').write_text("$ErrorActionPreference = 'Stop'\nPush-Location $PSScriptRoot\n$causalProcess = Start-Process java -ArgumentList ('-Xmx512m -jar \"{0}\" serve --store \"{1}\" --port 18780' -f (Join-Path $PSScriptRoot 'causalqa.jar'), (Join-Path $PSScriptRoot 'causalqa-evidence')) -PassThru\ntry { & java -Xmx512m -jar modelforge.jar serve --workspace data --models models --port 18781 } finally { if (-not $causalProcess.HasExited) { Stop-Process -Id $causalProcess.Id }; Pop-Location }\n")
  conformance=args.conformance_dir/'conformance.json';contract=json.loads(conformance.read_text());assert contract['status']=='CONFORMANCE_PASSED' and contract['causalqaJarSha256']==sha(full/'causalqa.jar')
  copy(conformance,full/'compatibility/conformance.json');receipt=json.loads((full/'compatibility/causalqa.build-receipt.json').read_text());lock=dict(schemaVersion=1,causalqaSourceCommit=receipt['sourceCommit'],causalqaJarSha256=sha(full/'causalqa.jar'),adapterVersion='1.0.0',profiles={x['profile']:'CONFORMANCE_PASSED' for x in contract['models']},capabilities=['fixture-v1','workflow-v2','owned-lab-commands','postgres-facts','kafka-facts'],limits=dict(maxSteps=500),conformanceDigest=sha(conformance),labSourceCommit=manifest['sourceCommit'],bindingDigests=[x['bindingDigest'] for x in contract['models']]);(full/'compatibility/compatibility-lock.json').write_text(json.dumps(lock,indent=2))
  (full/'compatibility/api-contract.json').write_text(json.dumps(dict(causalqaVersion='1.0.0-integration',sourceCommit=receipt['sourceCommit'],javaContractSourceHashes={k:v for k,v in receipt['javaSourceHashes'].items() if any(n in k for n in ['Compiler.java','Scenario.java','HttpWorkflow.java','Policy.java','JsonContract.java','ScenarioDocument.java'])},modelSchemaSha256=sha(ROOT/'schemas/domain-model-v1.schema.json'),bindingSchemaSha256=sha(ROOT/'schemas/bindings-v1.schema.json')),indent=2))
  manifest.update(kind='FULL',networkRequired=True,networkScope='Backend execution and initial Docker image resolution; local workspace and generation remain offline',causalqaJarSha256=sha(full/'causalqa.jar'),dependencyOverlay=True);(full/'distribution.json').write_text(json.dumps(manifest,indent=2));zip_tree(full,out/'ModelForge-FULL.zip')
 source=subprocess.check_output(['git','archive','--format=zip','HEAD'],cwd=ROOT);(out/'ModelForge-source.zip').write_bytes(source);files=sorted(out.glob('*.zip'));(out/'SHA256SUMS').write_text(''.join(sha(f)+'  '+f.name+'\n' for f in files));print(json.dumps(dict(status='PACKAGE_PREPARED_AND_LITE_VERIFIED',files=[f.name for f in files],sourceCommit=manifest['sourceCommit'])))
if __name__=='__main__':main()
