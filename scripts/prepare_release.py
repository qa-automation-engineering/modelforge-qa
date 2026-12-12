#!/usr/bin/env python3
"""Assemble the 1.0 release from accepted immutable CI artifacts, without rebuilding binaries."""
import pathlib, subprocess, json, shutil, hashlib, zipfile, datetime
ROOT=pathlib.Path(__file__).resolve().parents[1]
ACCEPTED='1b69fafa59ec4b7aacfb0bbdaf08970ff92f7a55'
RUN=48952116033
CORE_RUN=48945346800
def read(p):return json.loads(p.read_text())
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def run(*args):return subprocess.check_output(args,cwd=ROOT,text=True).strip()
def write(p,d):p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(d,indent=2)+'\n')
def copy(a,b):b.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(a,b)
def main():
 source=run('git','rev-parse','HEAD');tree=run('git','rev-parse','HEAD^{tree}');assert not run('git','diff','--name-only','HEAD'),'Tracked source differs from release commit'
 changed=run('git','diff','--name-only',ACCEPTED,source).splitlines()
 allowed={'README.md','README.ru.md','.github/workflows/release.yml','scripts/prepare_release.py','scripts/verify_public_release.py','scripts/sync-package.py'}
 assert all(p.startswith(('docs/','verification/')) or p in allowed for p in changed),'Runtime source differs from accepted revision'
 inputs=ROOT/'target/release-inputs';accepted=inputs/'package/FULL';controls=inputs/'controls';core=inputs/'core';raw=inputs/'distributed'
 out=ROOT/'target/release';out.mkdir(exist_ok=False);evidence=out/'evidence';evidence.mkdir()
 receipt=read(accepted/'compatibility/causalqa.build-receipt.json');assert receipt['sourceCommit']=='12d10bab20a72ed58a31c5393ca6290a3f688308' and receipt['javaSourcesUnchanged']
 conformance=read(controls/'conformance/conformance.json');assert conformance['compiledCases']==830 and conformance['status']=='CONFORMANCE_PASSED' and conformance['causalqaJarSha256']==sha(accepted/'causalqa.jar')==receipt['jarSha256']
 assert sha(accepted/'modelforge.jar')==sha(controls/'lite-package/LOCAL-LITE/modelforge.jar')
 for name in ['workflow-controls','corpus-controls','suite-browser-checks']:
  assert read(controls/name/'checks.json')['status']=='VERIFIED',name
 assert read(inputs/'target/npm-audit.json')['metadata']['vulnerabilities']['total']==0
 for model in ['orders-live','subscriptions-live','banking-live']:
  a=read(core/f'determinism-{model}-ubuntu-latest/determinism.json');b=read(core/f'determinism-{model}-windows-latest/determinism.json');assert a==b and len(a['checks'])==120
  assert len({(x['seed'],x['strategy']) for x in a['checks']})==120
 assert read(core/'browser-evidence/checks.json')['status']=='VERIFIED'
 audit=read(accepted/'verification/security-audit.json');licenses=read(accepted/'verification/license-inventory.json');assert audit['status']=='PASS' and not audit['findings'] and licenses['unresolved']==0
 for a,b in [(accepted/'modelforge.jar',ROOT/'target/modelforge.jar'),(accepted/'causalqa.jar',ROOT/'target/causalqa.jar'),(accepted/'lab/modelforge-lab.jar',ROOT/'lab/target/modelforge-lab-1.0.0.jar'),(accepted/'compatibility/causalqa.build-receipt.json',ROOT/'target/causalqa.build-receipt.json'),(accepted/'verification/security-audit.json',ROOT/'target/security-audit.json'),(accepted/'verification/license-inventory.json',ROOT/'target/license-inventory.json')]:copy(a,b)
 for item in audit['artifacts']:assert sha(ROOT/item['file'])==item['sha256']
 summaries=[];ids=set()
 for domain in ['orders','subscriptions','banking']:
  p=raw/f'distributed-{domain}';matrix=read(p/'matrix-summary.json');plan=read(p/'plan.json');assert matrix['complete'] and matrix['expectationsMet'] and matrix['recordedComparisons']==26 and all(x['expectationMet'] for x in matrix['results'])
  assert sum(x['kind']=='MATRIX' for x in plan)==18 and sum(x['kind']=='REPRODUCE' for x in plan)==8
  reduced=read(p/'reduction/reduction.json');assert reduced['verifiedSignature'] and reduced['upstream']['reducedSteps']<reduced['upstream']['originalSteps']
  verified=run('python','scripts/verify_lab.py',str(p),'--causalqa-jar',str(ROOT/'target/causalqa.jar'),'--jar-sha256',receipt['jarSha256']);write(evidence/f'checks/{domain}.json',json.loads(verified))
  for side in ['baseline','candidate']:
   files=list(p.glob(f'trial-*/campaign/*/causalqa-evidence/*/{side}.json'));assert len(files)==26
   for file in files:
    identifier=read(file)['runId'];assert identifier not in ids;ids.add(identifier)
  summaries.append(dict(domain=domain,comparisons=26,matrix=18,reproductions=8,signature=reduced['signature'],originalSteps=reduced['upstream']['originalSteps'],reducedSteps=reduced['upstream']['reducedSteps'],freshReplay=True))
 assert len(ids)==156
 experiment=read(ROOT/'target/method-comparison/comparison.json');assert experiment['status']=='VERIFIED' and len(experiment['rows'])==6
 assert {(x['arm'],x['fault']) for x in experiment['rows']}=={(a,f) for a in ['authored-catalog','stateful-random','coverage-guided'] for f in ['CLEAN','REFUND_SHORT']}
 assert all(x['generatedCases']==18 and x['completeCases']==18 and x['confirmedSignals']==(0 if x['fault']=='CLEAN' else 6) for x in experiment['rows'])
 for folder,destination in [(raw,evidence/'distributed'),(controls,evidence/'target-and-workspace-controls'),(core,evidence/'core'),(ROOT/'target/method-comparison',evidence/'method-comparison')]:shutil.copytree(folder,destination)
 for file in ['security-audit.json','license-inventory.json']:copy(accepted/'verification'/file,evidence/'reviews'/file)
 copy(inputs/'target/npm-audit.json',evidence/'reviews/npm-audit.json');copy(accepted/'compatibility/causalqa.build-receipt.json',evidence/'reviews/causalqa.build-receipt.json')
 frontend=read(ROOT/'verification/frontend-licenses.json');assert frontend['sourceCommit']==receipt['sourceCommit'] and frontend['unresolved']==0 and len(frontend['components'])==3
 for component in frontend['components']:
  assert component['license']=='MIT' and sha(ROOT/component['licenseFile'])==component['licenseSha256'];copy(ROOT/component['licenseFile'],evidence/component['licenseFile'])
 copy(ROOT/'verification/frontend-licenses.json',evidence/'reviews/frontend-licenses.json')
 copy(ROOT/'docs/VERIFICATION.md',evidence/'VERIFICATION.md');copy(ROOT/'verification/native-windows-core.json',evidence/'native-windows-core.json');native=read(ROOT/'verification/native-windows-core.json');assert native['status']=='VERIFIED' and native['coreJarSha256']==sha(accepted/'modelforge.jar') and len(native['commands'])==4 and all(x['exit']==0 for x in native['commands'])
 for name,digest in native['inputFiles'].items():assert sha(ROOT/name)==digest
 write(evidence/'acceptance.json',dict(schemaVersion=1,runtimeAcceptance='PASS',publicationGate='PENDING_ANONYMOUS_RELEASE_VERIFICATION',publicationReport='https://github.com/qa-automation-engineering/modelforge-qa/blob/main/verification/publication/v1.0.0.json',sourceCommit=source,acceptedRuntimeCommit=ACCEPTED,acceptanceRun=RUN,coreRun=CORE_RUN,comparisons=78,matrixComparisons=54,reproductions=24,uniqueMandatoryRunIds=len(ids),domains=summaries,externalIndependentHumanReview=False))
 run('python','scripts/package.py','--out',str(out/'package'),'--full','--conformance-dir',str(controls/'conformance'))
 full=out/'package/FULL';shutil.copytree(ROOT/'docs/licenses',full/'docs/licenses');copy(ROOT/'verification/frontend-licenses.json',full/'verification/frontend-licenses.json');copy(inputs/'target/npm-audit.json',full/'verification/npm-audit.json');copy(inputs/'target/causalqa-integration/workspace-extension.json',full/'compatibility/workspace-extension.json')
 with zipfile.ZipFile(out/'package/ModelForge-FULL.zip','w',zipfile.ZIP_DEFLATED,compresslevel=9) as z:
  for file in sorted(full.rglob('*')):
   if file.is_file():z.write(file,str(file.relative_to(full)).replace('\\','/'))
 for file in (out/'package').glob('*.zip'):copy(file,out/file.name)
 with zipfile.ZipFile(out/'ModelForge-acceptance-evidence.zip','w',zipfile.ZIP_DEFLATED,compresslevel=9) as z:
  for file in sorted(evidence.rglob('*')):
   if file.is_file():z.write(file,str(file.relative_to(evidence)).replace('\\','/'))
 with zipfile.ZipFile(out/'ModelForge-source.zip') as archive:
  actual={n:hashlib.sha256(archive.read(n)).hexdigest() for n in archive.namelist() if not n.endswith('/')};expected={n:sha(ROOT/n) for n in run('git','ls-tree','-r','--name-only','HEAD').splitlines()};assert actual==expected,'Source archive differs from final source tree'
 manifest=dict(schemaVersion=1,version='1.0.0',sourceCommit=source,sourceTree=tree,acceptedRuntimeCommit=ACCEPTED,sourceCongruence=dict(status='VERIFIED',changedFiles=changed,runtimeSourcesUnchanged=True),acceptanceRun=RUN,coreRun=CORE_RUN,coreJarSha256=sha(accepted/'modelforge.jar'),causalqaJarSha256=receipt['jarSha256'],labJarSha256=sha(accepted/'lab/modelforge-lab.jar'),domains=summaries,dependencyReview=dict(status=audit['status'],packages=audit['packages'],findings=0,scope=audit['scope'],timestamp=audit['timestamp']),licenseComponents=len(licenses['components']),licenseComponentsScope='Embedded Maven components',frontendLicenseComponents=len(frontend['components']),unresolvedLicenses=0,createdAt=datetime.datetime.now(datetime.timezone.utc).isoformat())
 write(out/'release-manifest.json',manifest);files=sorted(out.glob('*.zip'))+[out/'release-manifest.json'];(out/'SHA256SUMS').write_text(''.join(sha(f)+'  '+f.name+'\n' for f in files));print('RELEASE_PREPARED_AND_ALL_RUNTIME_GATES_VERIFIED',source)
if __name__=='__main__':main()
