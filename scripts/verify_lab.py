#!/usr/bin/env python3
"""Recompute owned distributed observations from JDBC rows and Kafka payloads.
This verifies recorded evidence consistency, not external authenticity.
"""
import argparse,collections,copy,hashlib,json,pathlib,subprocess,tempfile,shutil,re

def read(p):
 if p.is_symlink() or p.stat().st_size>4*1024*1024: raise ValueError('Unsafe evidence file')
 return json.loads(p.read_text(encoding='utf-8'),object_pairs_hook=unique)
def unique(pairs):
 d={}
 for k,v in pairs:
  if k in d: raise ValueError('Duplicate JSON key')
  d[k]=v
 return d
def check(value,message):
 if not value: raise ValueError(message)
def balance(rows,account):return next((r['balance_minor'] for r in rows if r['account_id']==account),0)
def recompute(raw,domain):
 sql=raw['sql']; broker=raw['kafka']; records=broker['records'];end=broker['endOffset']
 check([r['offset'] for r in records]==list(range(end)),'Missing/reordered Kafka offset')
 check(all(r['partition']==0 for r in records),'Unexpected Kafka partition')
 check(broker['position']>=end,'Incomplete Kafka capture')
 topics={r['topic'] for r in records};check(len(topics)<=1,'Mixed Kafka topics')
 outbox={r['event_id']:r for r in sql['outbox']};check(len(outbox)==len(sql['outbox']),'Duplicate outbox identity')
 for r in records:
  payload=r['value'];eid=payload['eventId'];check(eid in outbox,'Broker event absent from outbox');check(payload==json.loads(outbox[eid]['payload']),'Kafka/outbox payload mismatch');check(r['key']==eid if domain!='banking' else r['key']==payload['transferId'] or raw['history']['eventDuplicated'] and r['key']==eid,'Kafka key mismatch')
 deliveries=collections.Counter(r['value']['eventId'] for r in records)
 history=raw['history'];state=copy.deepcopy(history)
 if domain!='banking':
  a=sql['aggregate'][0] if sql['aggregate'] else {};p=sql['projection'][0] if sql['projection'] else {}
  check(len(sql['aggregate'])<=1 and len(sql['projection'])<=1,'Multiple aggregate/projection rows')
  check(all(r['kind'] in ('CAPTURE','REFUND') and r['amount']>=0 for r in sql['ledger']),'Invalid ledger fact')
  captured=sum(r['amount'] for r in sql['ledger'] if r['kind']=='CAPTURE');refunded=sum(r['amount'] for r in sql['ledger'] if r['kind']=='REFUND')
  state.update(state=a.get('state','NEW'),price=a.get('price',0),captured=captured,refunded=refunded,events=len(outbox),applications=p.get('applications',0))
  if domain=='orders':state.update(units=a.get('units',0),reserved=a.get('reserved',0))
  else:state.update(periods=a.get('periods',0),plan=a.get('plan','BASIC'),entitlement=p.get('entitlement',False))
  processed={r['event_id']:r for r in sql['processed']};check(len(processed)==len(sql['processed']),'Duplicate processed row')
  for eid,r in processed.items():check(eid in deliveries and 0<r['deliveries']<=deliveries[eid] and 0<r['applications']<=r['deliveries'],'Inconsistent projection deliveries')
  check(sum(r['applications'] for r in sql['processed'])==p.get('applications',0),'Projection count inconsistent')
  published=all(r['published'] for r in sql['outbox']);settled=published and broker['position']==end and (end==0 or p.get('broker_offset',-1)>=end-1)
  if settled:check(set(deliveries)==set(outbox) and all(processed[eid]['deliveries']==count for eid,count in deliveries.items()),'Settled projection lacks source delivery')
 else:
  transfers=sql['transfers'];ledger=sql['ledger'];atomic=len(ledger)==2*len(transfers)
  for t in transfers:
   rows=[r for r in ledger if r['transfer_id']==t['transfer_id']]
   atomic &= len(rows)==2 and sum(r['account_id']==t['source_account'] and r['delta_minor']==-t['amount_minor'] for r in rows)==1 and sum(r['account_id']==t['target_account'] and r['delta_minor']==t['amount_minor'] for r in rows)==1
  processed=sql['processed'];state.update(debit=balance(sql['accounts'],'ACCOUNT-A'),credit=balance(sql['accounts'],'ACCOUNT-B'),transfers=len(transfers),projected=sum(r['effect_count'] for r in processed),ledgerAtomic=atomic,projectedDebit=balance(sql['balances'],'ACCOUNT-A'),projectedCredit=balance(sql['balances'],'ACCOUNT-B'))
  settled=all(r['published_at'] is not None for r in sql['outbox']) and sum(r['delivery_count'] for r in processed)>=end and broker['position']==end
  for row in processed:check(row['event_id'] in deliveries and 0<row['delivery_count']<=deliveries[row['event_id']] and 0<row['effect_count']<=row['delivery_count'],'Invalid bank delivery counters')
  if settled:check({r['event_id']:r['delivery_count'] for r in processed}==dict(deliveries),'Settled bank projection delivery mismatch')
 check(settled==raw['settled'],'Settled marker differs from raw source facts')
 return state,settled

def verify_trial(trial,domain,seen):
 selection=read(trial/'selection.json');check(not list(trial.glob('*/raw/failure-*.json')),'Retained subject failure');result=read(trial/'result.json');record=result['selectedResult'];case=selection['caseId'];path=selection['modelPath']['path']
 check(record['execution']=='RECORDED' and record['complete'],'Incomplete target comparison')
 check(result['expectationMet'] is True,'Unexpected experiment outcome')
 variant=selection['variant']
 if variant in ['CLEAN','ALLOWED_METADATA']:check(record['gateExit']==0 and record['releaseAllowed'],'Clean/allowed comparison blocked')
 else:
  invariant={'DOUBLE_CAPTURE':'orders-capture-exact','DOUBLE_RENEW':'subscriptions-capture-exact','REFUND_SHORT':domain+'-refund-exact','LEAK_STOCK':'orders-reserve-release','STALE_ENTITLEMENT':'subscriptions-entitlement','DUPLICATE_APPLY':'bank-ledger-projection' if domain=='banking' else domain+'-event-dedup','NO_IDEMPOTENCY':'bank-single-effect','LOST_ACK_RETRY':'bank-single-effect','UNSAFE_CONCURRENCY':'bank-nonnegative'}[variant]
  check(record['gateExit']==2 and any(s.startswith('invariant|'+invariant+'-') for s in record['signatures']),'Intended semantic failure signature missing')
 check(record['caseId']==case==result['caseId'],'Case substituted')
 bundle=trial/'campaign'/case/'causalqa-evidence'/record['bundleId']
 verify_native_sides(trial,domain,seen,path,bundle)
 return record

def verify_native_sides(trial,domain,seen,path,bundle):
 for side in ['baseline','candidate']:
  run=read(bundle/(side+'.json'));check(run['runId'] not in seen,'Reused run');seen.add(run['runId'])
  provenance=read(trial/side/'raw/subject-provenance.json');check(provenance['ownerRunId'] not in seen,'Reused subject');seen.add(provenance['ownerRunId']);check(provenance['domain']==domain and provenance['infrastructure']=='POSTGRESQL_AND_KAFKA' and provenance['backendProcesses']==2,'Wrong subject provenance')
  rawroot=trial/side/'raw';commands=sorted(rawroot.glob('command-*.json'));check(len(commands)==len(path),'Missing/extra executed model command')
  history={k:False for k in (['paymentRetried','cancelRetried','eventDuplicated','negativeChecked'] if domain=='orders' else ['renewed','renewRetried','suspended','restored','eventDuplicated','negativeChecked'])} if domain!='banking' else dict(funding=0,state='NEW',retried=False,ackLost=False,eventDuplicated=False,negativeChecked=False)
  histories={0:copy.deepcopy(history)}
  for i,(command,step) in enumerate(zip(commands,path),1):
   cmd=read(command);check(cmd['logicalIndex']==i and cmd['modelOperation']==step['operation'] and cmd['parameters']==step['parameters'],'Model/command trace mismatch')
   facts=cmd['facts'];op=step['operation'];negative=op in ['INVALID_PAY','INVALID_RENEW','INSUFFICIENT_FUNDS']
   if negative:
    check(facts['businessStatus']==422,'Negative business outcome absent')
    fields=['aggregate','keys','ledger','outbox'] if domain!='banking' else ['accounts','transfers','ledger','outbox']
    for key in fields:
     before=facts['before'][key];after=facts['after'][key]
     if key=='outbox':
      before=[{k:v for k,v in row.items() if k not in ('published','published_at')} for row in before];after=[{k:v for k,v in row.items() if k not in ('published','published_at')} for row in after]
     check(before==after,'Rejected command has business side effects')
   if domain!='banking':
    flags={'RETRY_PAY':'paymentRetried','RETRY_CANCEL':'cancelRetried','DUPLICATE_EVENT':'eventDuplicated','INVALID_PAY':'negativeChecked','INVALID_RENEW':'negativeChecked','RENEW':'renewed','RETRY_RENEW':'renewRetried','SUSPEND':'suspended','RESTORE':'restored'}
    if op in flags:history[flags[op]]=True
   else:
    if op=='INIT':history.update(funding=step['parameters']['funding'],state='FUNDED')
    elif op in ['TRANSFER','TRANSFER_WITH_LOST_ACK']:history['state']='TRANSFERRED'
    elif op=='CONCURRENT_DEBITS':
     history['state']='CONCURRENT';attempts=facts['transport']['attempts'];check(len(attempts)==100 and len({r['requestKey'] for r in attempts})==100,'Concurrent requests not independently recorded')
    flag={'RETRY_SAME_KEY':'retried','TRANSFER_WITH_LOST_ACK':'ackLost','DUPLICATE_EVENT':'eventDuplicated','INSUFFICIENT_FUNDS':'negativeChecked'}.get(op)
    if flag:history[flag]=True
    if op=='TRANSFER_WITH_LOST_ACK':check(all(facts['transport'][k] is True for k in ['commitObservedBeforeCut','responseHeldBeforeCut','transportFailure']),'Post-COMMIT loss not demonstrated')
   histories[i]=copy.deepcopy(history)
  snapshots=sorted(rawroot.glob('snapshot-*.json'));check(snapshots and not list(rawroot.glob('failure-*.json')),'Missing observations or retained lab failure')
  observations=[o for o in run['observations'] if o['step'].endswith('-snapshot')];check(len(observations)==len(path),'Target missing model observations')
  for snapshot in snapshots:
   snap=read(snapshot);raw=snap['facts'];index=snap['logicalIndex'];check(0<index<=len(path),'Unmapped snapshot');check(raw['ownerRunId']==provenance['ownerRunId'] and raw['history']==histories[index],'History/provenance substituted');state,settled=recompute(raw,domain);check(state==snap['normalized'] and settled==snap['settled'],'Normalized business state differs from raw recomputation')
  for i,obs in enumerate(observations,1):
   # Exporter names are verified by CausalQA campaign verifier; find by recorded observation body.
   body=obs['data']['body'];matching=[read(p) for p in snapshots if read(p)['logicalIndex']==i and read(p)['settled']]
   check(matching and any(s['normalized']==body['state'] for s in matching),'Target observation detached from JDBC/Kafka capture')


def observation_dependencies(value):
 if isinstance(value,dict):
  own={value['observation']} if isinstance(value.get('observation'),str) else set()
  for v in value.values():own|=observation_dependencies(v)
  return own
 if isinstance(value,list):
  result=set()
  for v in value:result|=observation_dependencies(v)
  return result
 return set()
def verify_reduction(root,domain,seen,jar,sha):
 reduction=root/'reduction';summary=read(reduction/'reduction.json');check(summary['status']=='CONFIRMED_REDUCTION' and summary['verifiedSignature'] is True,'Unconfirmed reduction')
 check(summary['upstream']['reducedSteps']<summary['upstream']['originalSteps'],'No actual scenario reduction');case=summary['originalCaseId'];suite=root/'suite';cases=read(suite/'generation.json')['cases'];logical=next(c['path'] for c in cases if c['id']==case);source=read(suite/'cases'/case/'scenario.json');policy=read(suite/'cases'/case/'policy.json')
 manifest=read(reduction/'manifest.json');actual={str(p.relative_to(reduction)).replace('\\','/') for p in reduction.rglob('*') if p.is_file()};check(actual==set(manifest['files'])|{'manifest.json'},'Reduction inventory changed')
 for name,record in manifest['files'].items():
  file=reduction/name;check(not file.is_symlink() and file.stat().st_size==record['bytes'] and hashlib.sha256(file.read_bytes()).hexdigest()==record['sha256'],'Reduction file integrity changed')
 live=0;fresh=False
 for trial in summary['trials']:
  path=reduction/trial['directory'];check(path.resolve().is_relative_to(reduction.resolve()),'Unsafe reduction path')
  if trial.get('networkAdmitted') is False:
   check(read(path/'admission.json')['networkAdmitted'] is False,'Invalid blocked admission');continue
  count=trial['logicalOperations'];wire=read(path/'workflow.json');expected=copy.deepcopy(source);expected['steps']=expected['steps'][:count*2];check(wire==expected and read(path/'model-path.json')==logical[:count],'Reduced path is not a whole legal source prefix')
  observations={step['id']+':recorded' for step in wire['steps']};expected_policy=copy.deepcopy(policy);expected_policy['normalization']={k:v for k,v in policy['normalization'].items() if k in observations};expected_policy['invariants']=[i for i in policy['invariants'] if observation_dependencies(i['expression'])|set(i['requiredObservations'])<=observations];check(read(path/'policy.json')==expected_policy,'Reduction changed retained policy or normalization')
  bundle=path/'causalqa-evidence'/trial['bundleId'];verify_native_sides(path,domain,seen,logical[:count],bundle)
  check(re.fullmatch(r'[a-f0-9-]{36}',trial['bundleId']),'Unsafe reduced bundle identity')
  with tempfile.TemporaryDirectory(prefix='mf-reduction-gate-') as name:
   temporary=pathlib.Path(name);shutil.copytree(bundle,temporary/trial['bundleId']);process=subprocess.run(['java','-Xmx512m','-jar',str(jar.resolve()),'gate','--id',trial['bundleId'],'--store',str(temporary)],capture_output=True,text=True,timeout=60)
  gate=json.loads(process.stdout);comparison=read(bundle/'comparison.json');check(gate['status']==comparison['status'] and gate['signatures']==comparison['signatures'],'Reduced evidence does not independently recompute');live+=1
  if trial['directory']=='fresh-replay':check(process.returncode==2 and comparison['complete'] and summary['signature'] in comparison['signatures'],'Fresh reduced signature not reproduced');fresh=True
 check(live>=2 and fresh,'Missing independent reduction trial or fresh replay')
 return dict(liveTrials=live,freshReplay=True)

def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('evidence',type=pathlib.Path);p.add_argument('--causalqa-jar',type=pathlib.Path,required=True);p.add_argument('--jar-sha256',required=True);p.add_argument('--allow-partial',action='store_true');args=p.parse_args();root=args.evidence
 check(not list(root.rglob('*-config.json')),'Retained owned credential configuration');check(hashlib.sha256(args.causalqa_jar.read_bytes()).hexdigest()==args.jar_sha256,'Target pin mismatch');summary=read(root/'matrix-summary.json');plan=read(root/'plan.json');seen=set();count=0;indices=[]
 for trial in sorted(root.glob('trial-*')):
  record=verify_trial(trial,summary['domain'],seen);index=read(trial/'selection.json')['planIndex'];indices.append(index);check(plan[index]['variant']==read(trial/'selection.json')['variant'],'Matrix plan substitution')
  # Recompute the immutable target and suite semantics as well as native source facts.
  r=subprocess.run(['java','-Xmx512m','-jar',str(pathlib.Path(__file__).resolve().parents[1]/'target/modelforge.jar'),'verify','--bundle',str(trial/'campaign'),'--causalqa-jar',str(args.causalqa_jar.resolve()),'--jar-sha256',args.jar_sha256],capture_output=True,text=True,timeout=300)
  check(r.returncode==3,'Selected campaign must retain all NOT_SELECTED obligations');count+=1
 check(sorted(indices)==list(range(count)),'Missing or duplicated matrix obligation');check(args.allow_partial or count==26,'Incomplete distributed acceptance');reduced=None if args.allow_partial else verify_reduction(root,summary['domain'],seen,args.causalqa_jar,args.jar_sha256);print(json.dumps(dict(status='RAW_FACTS_RECOMPUTED',domain=summary['domain'],comparisons=count,complete=count==26,externalAuthenticityClaimed=False,reduction=reduced)))
if __name__=='__main__':main()
