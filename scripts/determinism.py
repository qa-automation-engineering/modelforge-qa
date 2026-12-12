#!/usr/bin/env python3
"""Hash every canonical artifact for 20 seeds x 3 models x 6 distinct strategies."""
from pathlib import Path
import argparse,subprocess,tempfile,json,hashlib,shutil
ROOT=Path(__file__).resolve().parents[1]
SEEDS=list(range(18))+[9007199254740993,9223372036854775807]
STRATEGIES=['bounded-systematic','stateful-random','boundaries','coverage-guided','risk-weighted','regression-seeded']
CORPUS={'orders-live':[('CREATE',{'units':1,'price':1}),('PAY',{}),('RETRY_PAY',{})],'subscriptions-live':[('CREATE',{'price':1}),('ACTIVATE',{}),('RENEW',{}),('RETRY_RENEW',{})],'banking-live':[('INIT',{'funding':100000}),('TRANSFER_WITH_LOST_ACK',{}),('RETRY_SAME_KEY',{})]}
def digest(data):return hashlib.sha256(data).hexdigest()
def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--out',type=Path,required=True);p.add_argument('--java-home',type=Path);p.add_argument('--compare',type=Path);p.add_argument('--model',choices=list(CORPUS));p.add_argument('--modelforge-jar',type=Path,default=ROOT/'target/modelforge.jar');p.add_argument('--seeds',type=int,default=20,choices=range(1,21));args=p.parse_args()
 java=str(args.java_home/'bin'/('java.exe' if __import__('os').name=='nt' else 'java')) if args.java_home else 'java';rows=[]
 with tempfile.TemporaryDirectory(prefix='modelforge-determinism-') as name:
  work=Path(name)
  for model in ([args.model] if args.model else CORPUS):
   corpus=work/(model+'-corpus.json');corpus.write_text(json.dumps([[{'operation':op,'outcome':'success','parameters':parameters} for op,parameters in CORPUS[model]]]))
   for seed in SEEDS[:args.seeds]:
    for strategy in STRATEGIES:
     output=work/'suite';argv=[java,'-Xmx512m','-jar',str(args.modelforge_jar.resolve()),'generate','--model',str(ROOT/'models'/f'{model}.json'),'--bindings',str(ROOT/'models'/f'{model}.bindings.json'),'--strategy',strategy,'--seed',str(seed),'--max-cases','100','--max-transitions','1000','--seconds','60','--out',str(output)]
     if strategy=='regression-seeded':argv+=['--corpus',str(corpus)]
     result=subprocess.run(argv,capture_output=True,timeout=90);assert result.returncode in (0,3),(model,seed,strategy,result.returncode,result.stderr.decode())
     generation=json.loads((output/'generation.json').read_text());assert generation['stopReason'] not in ['TIME_BUDGET','MEMORY_BUDGET','WORK_BUDGET'],(model,seed,strategy,generation['stopReason'])
     verify=subprocess.run([java,'-Xmx512m','-jar',str(args.modelforge_jar.resolve()),'verify','--bundle',str(output)],capture_output=True,timeout=90);assert verify.returncode==0,(model,seed,strategy,verify.stderr.decode())
     inventory={str(f.relative_to(output)).replace('\\','/'):digest(f.read_bytes()) for f in sorted(output.rglob('*')) if f.is_file()};encoded=json.dumps(inventory,sort_keys=True,separators=(',',':')).encode();rows.append({'model':model,'seed':str(seed),'strategy':strategy,'status':generation['status'],'stopReason':generation['stopReason'],'cases':len(generation['cases']),'canonicalArtifactsSha256':digest(encoded),'files':len(inventory)});shutil.rmtree(output)
 result={'schemaVersion':1,'generatorVersion':'1.0.0','rngVersion':'mf-rng-v1','models':1 if args.model else 3,'seedsPerModel':args.seeds,'strategies':STRATEGIES,'checks':rows};text=json.dumps(result,sort_keys=True,separators=(',',':'))+'\n';args.out.parent.mkdir(parents=True,exist_ok=True);args.out.write_text(text,encoding='utf-8')
 if args.compare:assert json.loads(args.compare.read_text())==result,'Canonical generation artifacts differ across the compared environments'
 print(json.dumps({'status':'VERIFIED','runs':len(rows),'reportSha256':digest(text.encode())}))
if __name__=='__main__':main()
