#!/usr/bin/env python3
"""Real loopback HTTP workflow checks. These are NOT PostgreSQL/Kafka acceptance."""
from pathlib import Path
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from threading import Thread,Lock
import argparse,subprocess,json,uuid,hashlib,copy
ROOT=Path(__file__).resolve().parents[1]
CANARY='MF_TEST_ONLY_AUTH_CANARY_7c9f2b'
def canonical(value):return json.dumps(value,ensure_ascii=False,sort_keys=True,separators=(',',':'))
def digest(value):return hashlib.sha256(canonical(value).encode()).hexdigest()
class Subject:
 def __init__(self,mode):self.mode=mode;self.orders={};self.lock=Lock();self.trace=[]
 def open(self):
  subject=self
  class Handler(BaseHTTPRequestHandler):
   protocol_version="HTTP/1.1"
   def log_message(self,*args):pass
   def reply(self,status,body):
    subject.trace.append({'method':self.command,'path':self.path,'status':status})
    data=canonical(body).encode();self.send_response(status);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(data)));self.end_headers();self.wfile.write(data)
   def do_POST(self):
    length=int(self.headers.get('Content-Length','0'))
    if not 0<=length<=65536:self.close_connection=True;self.reply(413,{});return
    raw=self.rfile.read(length)
    if self.headers.get('Authorization')!='Bearer '+CANARY:self.reply(401,{'error':'AUTH_HEADER_NOT_FORWARDED'});return
    if subject.mode=='ERROR':self.reply(503,{'error':'OWNED_TRANSPORT_CONTROL'});return
    body=json.loads(raw or b'{}');parts=self.path.strip('/').split('/')
    with subject.lock:
     if parts==['orders']:
      key=str(uuid.uuid4());subject.orders[key]={'id':key,'captured':0,'refunded':0,'total':body['units']*body['price'],'state':'CREATED'};self.reply(201,{'id':key});return
     if len(parts)!=3 or parts[0]!='orders' or parts[1] not in subject.orders:self.reply(404,{});return
     row=subject.orders[parts[1]]
     if parts[2]=='confirm' and row['state']=='CREATED':row['state']='ACTIVE';row['captured']=row['total']
     elif parts[2]=='cancel' and row['state']=='ACTIVE':row['state']='CANCELLED';row['refunded']=row['captured']-(1 if subject.mode=='REFUND_SHORT' else 0)
     else:self.reply(422,{});return
     self.reply(200,{'accepted':True})
   def do_GET(self):
    parts=self.path.strip('/').split('/')
    with subject.lock:
     if len(parts)!=2 or parts[0]!='orders' or parts[1] not in subject.orders:self.reply(404,{});return
     self.reply(200,copy.deepcopy(subject.orders[parts[1]]))
  class OwnedServer(ThreadingHTTPServer):
   request_queue_size=128
  self.server=OwnedServer(('127.0.0.1',0),Handler);self.thread=Thread(target=self.server.serve_forever,daemon=True);self.thread.start();return self
 def environment(self,label):return {'baseUri':f'http://127.0.0.1:{self.server.server_port}','version':label,'headers':{'Authorization':'Bearer '+CANARY}}
 def close(self):self.server.shutdown();self.server.server_close();self.thread.join(2)
def binding(model):
 obs=lambda:{'$mf':'observation','key':'snapshot','suffix':'recorded'}
 operations={}
 for name in ['create','confirm','cancel']:
  create=name=='create';action={'component':'gateway','method':'POST','path':'/orders' if create else '/orders/{{order}}/'+name,'expectStatus':201 if create else 200}
  if create:action.update({'body':{'units':{'$mf':'param','name':'units'},'price':{'$mf':'param','name':'price'}},'capture':{'id':{'path':'/body/id','type':'STRING'}}})
  operations[name]={'steps':[{'key':'action','template':action},{'key':'snapshot','template':{'component':'ledger','method':'GET','path':'/orders/{{order}}','expectStatus':200}}],'captures':{'order':{'step':'action','field':'id'}} if create else {},'normalization':[{'step':'snapshot','suffix':'recorded','rules':[{'path':'/body/id','mode':'UUID','argument':None,'candidate':None}]}]+([{'step':'action','suffix':'recorded','rules':[{'path':'/body/id','mode':'UUID','argument':None,'candidate':None}]}] if create else [])}
 return {'schemaVersion':1,'modelId':model['id'],'modelDigest':digest(model),'targetProfile':'workflow-v2','operations':operations,'oracles':{'refund-exact':{'operationBindings':list(operations),'expression':{'op':'eq','args':[{'observation':obs(),'path':'/body/refunded'},{'literal':{'$mf':'expected','path':'/refunded'}}]},'requiredObservations':[obs()]}},'requiredCapabilities':['workflow-v2']}
def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--out',type=Path,required=True);p.add_argument('--causalqa-jar',type=Path,required=True);p.add_argument('--jar-sha256',required=True);p.add_argument('--java-home',type=Path);p.add_argument('--modes',default='clean,defect,baseline-invalid,transport-incomplete');args=p.parse_args();out=args.out.resolve();out.mkdir();java=str(args.java_home/'bin/java.exe') if args.java_home else 'java';jar=ROOT/'target/modelforge.jar';assert hashlib.sha256(args.causalqa_jar.read_bytes()).hexdigest()==args.jar_sha256
 model=json.loads((ROOT/'models/orders.json').read_text());bindings=binding(model);(out/'bindings.json').write_text(canonical(bindings)+'\n');base=[java,'-Xmx512m','-jar',str(jar)]
 def run(label,argv):
  with (out/(label+'.stdout.txt')).open('w',encoding='utf-8') as stdout,(out/(label+'.stderr.txt')).open('w',encoding='utf-8') as stderr:r=subprocess.run(base+argv,cwd=ROOT,stdout=stdout,stderr=stderr,timeout=600)
  return r.returncode
 assert run('generation',['generate','--model',str(ROOT/'models/orders.json'),'--bindings',str(out/'bindings.json'),'--out',str(out/'suite')])==0
 generated=json.loads((out/'suite/generation.json').read_text());witness=max((c for c in generated['cases'] if c['path'][-1]['operation']=='CANCEL'),key=lambda c:c['path'][-1]['after']['captured'])['id'];results=[]
 choices={'clean':('CLEAN','CLEAN',0),'defect':('CLEAN','REFUND_SHORT',2),'baseline-invalid':('REFUND_SHORT','REFUND_SHORT',3),'transport-incomplete':('CLEAN','ERROR',3)}
 for mode in args.modes.split(','):
  baseline_mode,candidate_mode,expected=choices[mode];a=Subject(baseline_mode).open();b=Subject(candidate_mode).open()
  try:
   for name,subject in [('baseline',a),('candidate',b)]: (out/(mode+'-'+name+'.env.json')).write_text(canonical(subject.environment(name+'-'+mode))+'\n')
   argv=['execute','--suite',str(out/'suite'),'--causalqa-jar',str(args.causalqa_jar.resolve()),'--jar-sha256',args.jar_sha256,'--baseline',str(out/(mode+'-baseline.env.json')),'--candidate',str(out/(mode+'-candidate.env.json')),'--out',str(out/mode),'--seconds','600']
   if mode=='transport-incomplete':argv+=['--case',witness]
   code=run(mode,argv);assert code==expected,(mode,code,expected)
   summary=json.loads((out/(mode+'.stdout.txt')).read_text());coverage=summary['coverage'];recorded=[r for r in summary['results'] if r['execution']=='RECORDED']
   if mode in ['clean','defect']:assert coverage['executedCases']==18 and coverage['oracleVerifiedCases']==18
   if mode=='defect':assert sum(r['status']=='REGRESSION' for r in recorded)==6
   if mode=='baseline-invalid':assert coverage['executedCases']==18 and coverage['oracleVerifiedCases']==12 and not summary['releaseAllowed']
   if mode=='transport-incomplete':assert coverage['executedCases']==0 and coverage['oracleVerifiedCases']==0 and not summary['releaseAllowed']
   # Explicit runtime captures must differ across the two independently owned subjects.
   first=recorded[0];bundle=out/mode/first['caseId']/'causalqa-evidence'/first['bundleId'];ra=json.loads((bundle/'baseline.json').read_text());rb=json.loads((bundle/'candidate.json').read_text());ia=next((x['data']['body'].get('id') for x in ra['observations'] if isinstance(x.get('data',{}).get('body'),dict) and 'id' in x['data']['body']),None);ib=next((x['data']['body'].get('id') for x in rb['observations'] if isinstance(x.get('data',{}).get('body'),dict) and 'id' in x['data']['body']),None)
   if mode!='transport-incomplete':assert ia and ib and ia!=ib
   assert all(CANARY.encode() not in f.read_bytes() for f in (out/mode).rglob('*') if f.is_file()),'Environment credential leaked into campaign evidence or child logs'
   results.append({'mode':mode,'exit':code,'coverage':coverage,'capturedIdsIndependent':bool(ia and ib and ia!=ib),'campaignDigest':summary['campaignDigest']})
  finally:
   a.close();b.close()
   for name,subject in [('baseline',a),('candidate',b)]: (out/(mode+'-'+name+'-http-trace.json')).write_text(canonical(subject.trace)+'\n')
 report={'schemaVersion':1,'scope':'OWNED_LOOPBACK_HTTP_WORKFLOW_CONTROLS','distributedInfrastructure':False,'credentialCanaryExcludedFromCampaigns':True,'causalqaJarSha256':args.jar_sha256,'results':results,'status':'VERIFIED'};(out/'checks.json').write_text(canonical(report)+'\n');print(canonical(report))
if __name__=='__main__':main()
