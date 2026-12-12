#!/usr/bin/env python3
"""Verify public release bytes without cookies/tokens, then retain the publication proof in Git."""
import pathlib,json,subprocess,urllib.request,hashlib,time,datetime,zipfile,tempfile,os,base64
ROOT=pathlib.Path(__file__).resolve().parents[1]
REPO='qa-automation-engineering/modelforge-qa'
TAG='v1.0.0'
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def gh(*args):return subprocess.check_output(['gh',*args],cwd=ROOT,text=True).strip()
def request(url):
 # Deliberately separate from gh: environment GH_TOKEN is never an HTTP header here.
 return urllib.request.urlopen(urllib.request.Request(url,headers={'User-Agent':'ModelForge-anonymous-release-verification','Accept':'application/vnd.github+json'}),timeout=120)
def fetch_json(url):
 with request(url) as response:return json.load(response)
def download(url,path):
 h=hashlib.sha256();size=0
 with request(url) as response,path.open('wb') as output:
  while block:=response.read(131072):
   size+=len(block);assert size<=512*1024*1024,'Download budget exceeded';h.update(block);output.write(block)
 return h.hexdigest()
def zip_inventory(path,prefix=False):
 with zipfile.ZipFile(path) as archive:
  result={}
  for name in archive.namelist():
   if name.endswith('/'):continue
   key=name.split('/',1)[1] if prefix else name;assert key and not key.startswith('/') and '..' not in pathlib.PurePosixPath(key).parts
   result[key]=hashlib.sha256(archive.read(name)).hexdigest()
  return result
def main():
 release_dir=ROOT/'target/release';manifest=json.loads((release_dir/'release-manifest.json').read_text());deadline=time.monotonic()+1200
 # Metadata polling uses the authenticated Actions identity. Actual release/source downloads below do not.
 while gh('api',f'repos/{REPO}','--jq','.private')!='false':
  if time.monotonic()>=deadline:raise RuntimeError('Repository is still private; anonymous publication gate remains open')
  print('WAITING_FOR_PUBLIC_REPOSITORY',flush=True);time.sleep(15)
 api=f'https://api.github.com/repos/{REPO}';release=fetch_json(api+'/releases/tags/'+TAG);assert not release['draft'] and not release['prerelease'] and release['target_commitish']==manifest['sourceCommit']
 ref=fetch_json(api+'/git/ref/tags/'+TAG);obj=ref['object']
 for _ in range(4):
  if obj['type']=='commit':break
  assert obj['type']=='tag';obj=fetch_json(api+'/git/tags/'+obj['sha'])['object']
 assert obj['type']=='commit' and obj['sha']==manifest['sourceCommit'],'Published tag source differs'
 assets={a['name']:a for a in release['assets']};expected={line.split('  ',1)[1]:line.split('  ',1)[0] for line in (release_dir/'SHA256SUMS').read_text().splitlines()};assert set(assets)==set(expected)|{'SHA256SUMS'}
 with tempfile.TemporaryDirectory(prefix='modelforge-anonymous-') as name:
  clean=pathlib.Path(name);download(assets['SHA256SUMS']['browser_download_url'],clean/'SHA256SUMS');assert (clean/'SHA256SUMS').read_bytes()==(release_dir/'SHA256SUMS').read_bytes()
  checks=[]
  for file,digest in sorted(expected.items()):
   actual=download(assets[file]['browser_download_url'],clean/file);assert actual==digest,'Anonymous asset hash mismatch: '+file;checks.append(dict(file=file,sha256=actual,bytes=(clean/file).stat().st_size))
  download(api+'/zipball/refs/tags/'+TAG,clean/'github-tag-source.zip');assert zip_inventory(clean/'github-tag-source.zip',True)==zip_inventory(clean/'ModelForge-source.zip'),'GitHub tag archive differs from supplied source'
  install=clean/'install';install.mkdir();zipfile.ZipFile(clean/'ModelForge-LOCAL-LITE.zip').extractall(install);env={k:v for k,v in os.environ.items() if not k.lower().endswith('_proxy') and k not in ['GH_TOKEN','GITHUB_TOKEN']};commands=[]
  for args in [['validate','--model','models/orders.json','--bindings','models/orders.bindings.json'],['generate','--model','models/orders.json','--bindings','models/orders.bindings.json','--out','suite'],['verify','--bundle','suite'],['report','--bundle','suite','--out','report.html']]:
   process=subprocess.run(['java','-Xmx512m','-jar','modelforge.jar']+args,cwd=install,env=env,capture_output=True,text=True,timeout=120);assert process.returncode==0,(args,process.stderr);commands.append(dict(command=args,exit=process.returncode))
  proof=dict(schemaVersion=1,status='PUBLICATION_VERIFIED',mandatoryCriterion=20,sourceCommit=manifest['sourceCommit'],sourceTree=manifest['sourceTree'],tag=TAG,releaseUrl=release['html_url'],releaseId=release['id'],timestamp=datetime.datetime.now(datetime.timezone.utc).isoformat(),authenticationUsedForReleaseAndSourceDownloads=False,authenticatedVisibilityPolling=True,assets=checks,checksumFileSha256=sha(clean/'SHA256SUMS'),tagSourceArchiveMatches=True,anonymousLocalLiteCleanInstall=commands,runtimeAcceptanceRun=manifest['acceptanceRun'],runtimeMandatoryCriteria='1–19 verified in ModelForge-acceptance-evidence.zip',externalIndependentHumanReview=False)
 payload=(json.dumps(proof,indent=2)+'\n').encode();(release_dir/'release-verification.json').write_bytes(payload)
 # Publication evidence necessarily follows the frozen release tag. Keep it durably in Git,
 # including on repositories whose published release assets are immutable.
 body=release_dir/'publication-commit.json';body.write_text(json.dumps(dict(message='Record anonymous ModelForge 1.0.0 publication verification',branch='main',content=base64.b64encode(payload).decode())))
 result=json.loads(gh('api','--method','PUT',f'repos/{REPO}/contents/verification/publication/v1.0.0.json','--input',str(body)));assert result['content']['sha']
 proof_url=f'https://raw.githubusercontent.com/{REPO}/{result["commit"]["sha"]}/verification/publication/v1.0.0.json'
 with request(proof_url) as response:assert response.read()==payload,'Anonymous publication proof differs'
 print('ANONYMOUS_RELEASE_SOURCE_HASHES_AND_CLEAN_INSTALL_VERIFIED',manifest['sourceCommit'],flush=True)
if __name__=='__main__':main()
