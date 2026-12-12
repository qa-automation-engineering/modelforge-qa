#!/usr/bin/env python3
"""Paired owned-HTTP experiment; fixed authored catalog, random generation and coverage guidance.

This is an exhaustive small refund fixture, not a human productivity study or
an estimate of recall on unknown backends. All arms use the same exporter,
execution engine and independent oracle, isolating scenario selection.
"""
import argparse, pathlib, json, hashlib, subprocess, time
from workflow_fixture_checks import Subject, binding, canonical
ROOT=pathlib.Path(__file__).resolve().parents[1]
def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--jar',type=pathlib.Path,required=True);p.add_argument('--out',type=pathlib.Path,required=True);a=p.parse_args();out=a.out.resolve();out.mkdir(parents=True,exist_ok=False)
 jar=a.jar.resolve();sha=hashlib.sha256(jar.read_bytes()).hexdigest();base=['java','-Xmx512m','-jar',str(ROOT/'target/modelforge.jar')]
 # Frozen before any arm executes; these paths are authored from the documented API contract.
 catalog=[]
 for units in [1,2,3]:
  for price in [1,100]:
   path=[]
   for op,params in [('CREATE',dict(units=units,price=price)),('CONFIRM',{}),('CANCEL',{})]:
    path=path+[dict(operation=op,outcome='success',parameters=params)];catalog.append(path)
 plan=dict(schemaVersion=1,scope='OWNED_HTTP_REFUND_FIXTURE',catalog=catalog,arms=['authored-catalog','stateful-random','coverage-guided'],seed='42',budgets=dict(maxCases=18,maxTransitions=1000,generationSeconds=60,executionSeconds=600,maxHeapMiB=512),faults=['CLEAN','REFUND_SHORT'],repetitions=1)
 (out/'frozen-plan.json').write_text(canonical(plan));(out/'catalog.json').write_text(canonical(catalog));model=json.loads((ROOT/'models/orders.json').read_text());start=time.monotonic_ns();bindings=binding(model);(out/'bindings.json').write_text(canonical(bindings));binding_materialization=time.monotonic_ns()-start;rows=[]
 def run(label,args,allowed):
  t=time.monotonic_ns();r=subprocess.run(base+args,capture_output=True,text=True,timeout=660);(out/(label+'.stdout.txt')).write_text(r.stdout);(out/(label+'.stderr.txt')).write_text(r.stderr);assert r.returncode in allowed,(label,r.returncode,r.stderr);return time.monotonic_ns()-t
 for arm in plan['arms']:
  suite=out/(arm+'-suite');cmd=['generate','--model',str(ROOT/'models/orders.json'),'--bindings',str(out/'bindings.json'),'--strategy','regression-seeded' if arm=='authored-catalog' else arm,'--seed','42','--max-cases','18','--max-transitions','1000','--seconds','60','--out',str(suite)]
  if arm=='authored-catalog':cmd+=['--corpus',str(out/'catalog.json')]
  generation_ns=run(arm+'-generate',cmd,{0,3});g=json.loads((suite/'generation.json').read_text());run(arm+'-verify',['verify','--bundle',str(suite)],{0})
  if arm=='authored-catalog':
   actual=[[{k:s[k] for k in ['operation','outcome','parameters']} for s in c['path']] for c in g['cases']];assert sorted(map(canonical,actual))==sorted(map(canonical,catalog))
  for fault in plan['faults']:
   start=time.monotonic_ns();x,y=Subject('CLEAN').open(),Subject(fault).open();setup_ns=time.monotonic_ns()-start;label=arm+'-'+fault;campaign=out/(label+'-campaign')
   try:
    for name,s in [('baseline',x),('candidate',y)]: (out/(label+'-'+name+'.json')).write_text(canonical(s.environment(name)))
    elapsed=run(label,['execute','--suite',str(suite),'--causalqa-jar',str(jar),'--jar-sha256',sha,'--baseline',str(out/(label+'-baseline.json')),'--candidate',str(out/(label+'-candidate.json')),'--seconds','600','--out',str(campaign)],{0,2,3})
    index=json.loads((campaign/'execution-index.json').read_text());results=index['results'];complete=[r for r in results if r['complete']];signals=[r for r in complete if r['status']=='REGRESSION'];assert len(complete)==len(g['cases']);assert bool(signals)==(fault!='CLEAN')
    rows.append(dict(arm=arm,fault=fault,generationNanos=generation_ns,environmentSetupNanos=setup_ns,executionAndOracleNanos=elapsed,generatedCases=len(g['cases']),completeCases=len(complete),confirmedSignals=len(signals),knownFaultDetected=bool(signals),campaignManifestSha256=hashlib.sha256((campaign/'manifest.json').read_bytes()).hexdigest(),generationStopReason=g['stopReason']))
   finally:x.close();y.close()
 report=dict(status='VERIFIED',planSha256=hashlib.sha256((out/'frozen-plan.json').read_bytes()).hexdigest(),causalqaJarSha256=sha,scope=plan['scope'],rows=rows,bindingMaterializationNanos=binding_materialization,limitations=['One prepared defect, one repetition; no statistical reliability or unknown-fault recall claim.','Authored catalog is exhaustive and materialized through regression-seeded export; not a timed human coding study.','Model/binding authoring and original environment development effort were not prospectively recorded; no labor-savings estimate is made.','Generation guidance uses model coverage, not live SUT response feedback.','End-to-end execution includes independent oracle cost; separate oracle CPU is not measured.','Full 12-defect distributed acceptance is separate from this narrow scenario-selection comparison.'])
 (out/'comparison.json').write_text(json.dumps(report,indent=2));print('PAIRED_METHOD_COMPARISON_VERIFIED')
if __name__=='__main__':main()
