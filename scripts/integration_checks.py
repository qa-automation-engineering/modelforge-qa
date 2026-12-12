#!/usr/bin/env python3
"""Real HTTP checks for immutable corpus replay and upstream minimization; not distributed acceptance."""
import argparse,pathlib,json,copy,subprocess,hashlib,threading,uuid
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from workflow_fixture_checks import Subject,binding,canonical,digest
from domain_models import operation,L,V,O,both,eq
ROOT=pathlib.Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser();p.add_argument('--jar',type=pathlib.Path,required=True);p.add_argument('--out',type=pathlib.Path,required=True);a=p.parse_args();out=a.out.resolve();out.mkdir();jar=a.jar.resolve();sha=hashlib.sha256(jar.read_bytes()).hexdigest();base=['java','-Xmx512m','-jar',str(ROOT/'target/modelforge.jar')]
model=json.loads((ROOT/'models/orders.json').read_text());model['variables']['inspected']={'type':'BOOLEAN','initial':False};model['operations'].append(operation('INSPECT',both(eq('state','CANCELLED'),O('not',V('inspected'))),{'inspected':L(True)}));bindings=binding(model);inspect=copy.deepcopy(bindings['operations']['cancel']);inspect['steps'][0]['template'].update(method='GET',path='/orders/{{order}}');bindings['operations']['inspect']=inspect;bindings['oracles']['refund-exact']['operationBindings'].append('inspect');bindings['modelDigest']=digest(model)
for n,d in [('model',model),('bindings',bindings)]: (out/(n+'.json')).write_text(canonical(d))
def run(label,args,expected):
 r=subprocess.run(base+args,capture_output=True,text=True,timeout=600);(out/(label+'.stdout.txt')).write_text(r.stdout);(out/(label+'.stderr.txt')).write_text(r.stderr);assert r.returncode==expected,(label,r.returncode,r.stderr);return r
run('generate',['generate','--model',str(out/'model.json'),'--bindings',str(out/'bindings.json'),'--out',str(out/'suite')],0);g=json.loads((out/'suite/generation.json').read_text());case=max(g['cases'],key=lambda c:len(c['path']))['id']
subjects=[]
def envs():
 x,y=Subject('CLEAN').open(),Subject('REFUND_SHORT').open();subjects.extend([x,y]);return x,y
x,y=envs()
for n,s in [('baseline',x),('candidate',y)]: (out/(n+'.json')).write_text(canonical(s.environment(n)))
common=['--causalqa-jar',str(jar),'--jar-sha256',sha]
try:
 run('execute',['execute','--suite',str(out/'suite'),'--case',case,'--baseline',str(out/'baseline.json'),'--candidate',str(out/'candidate.json'),'--out',str(out/'campaign')]+common,3)
 records=json.loads((out/'campaign/execution-index.json').read_text())['results'];record=next(r for r in records if r['caseId']==case);signature=next(s for s in record['signatures'] if s.startswith('invariant|refund-exact-3'))
 run('remember',['remember','--campaign',str(out/'campaign'),'--case',case,'--signature',signature,'--out',str(out/'entry')]+common,0)
 x.close();y.close();subjects.clear();x,y=envs()
 for n,s in [('fresh-baseline',x),('fresh-candidate',y)]: (out/(n+'.json')).write_text(canonical(s.environment(n)))
 run('reproduce',['reproduce','--entry',str(out/'entry/entry.json'),'--baseline',str(out/'fresh-baseline.json'),'--candidate',str(out/'fresh-candidate.json'),'--out',str(out/'reproduction')]+common,2)
 allocations={};counter=[0]
 class Factory(BaseHTTPRequestHandler):
  protocol_version="HTTP/1.1"
  def log_message(self,*args):pass
  def reply(self,data):
   b=canonical(data).encode();self.send_response(200);self.send_header('Content-Length',str(len(b)));self.end_headers();self.wfile.write(b)
  def do_POST(self):
   key=str(uuid.uuid4());x,y=envs();allocations[key]=(x,y);counter[0]+=1;self.reply(dict(id=key,baseline=x.environment('baseline'),candidate=y.environment('candidate')))
  def do_DELETE(self):
   x,y=allocations.pop(self.path.rsplit('/',1)[1]);x.close();y.close();self.reply(dict(closed=True))
 server=ThreadingHTTPServer(('127.0.0.1',0),Factory);thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
 try:
  r=subprocess.run(['java','-Xmx512m','-cp',str(ROOT/'target/classes')+__import__('os').pathsep+str(ROOT/'target/test-classes'),'io.modelforge.ReductionVerification',str(out/'suite'),case,signature,str(jar),sha,str(out/'reduction'),'http://127.0.0.1:'+str(server.server_port)],capture_output=True,text=True,timeout=600);(out/'reduction.stdout.txt').write_text(r.stdout);(out/'reduction.stderr.txt').write_text(r.stderr);assert r.returncode==0,r.stderr;assert counter[0]>=3
 finally:server.shutdown();server.server_close();thread.join()
 (out/'checks.json').write_text(canonical(dict(status='VERIFIED',scope='OWNED_HTTP_CORPUS_AND_REDUCTION_NOT_DISTRIBUTED',causalqaJarSha256=sha,originalCase=case,signature=signature,freshReductionAllocations=counter[0],corpusReplay=True,confirmedReduction=True)));print('CORPUS_AND_UPSTREAM_REDUCTION_VERIFIED')
finally:
 for s in subjects:
  try:s.close()
  except Exception:pass
