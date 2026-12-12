#!/usr/bin/env python3
"""Build unchanged pinned CausalQA Java sources with a recorded dependency-management overlay.
The upstream repository and published release are never modified.
"""
import argparse,pathlib,subprocess,tarfile,io,hashlib,json,xml.etree.ElementTree as ET,shutil,datetime
PIN='12d10bab20a72ed58a31c5393ca6290a3f688308'
OVERRIDES=[('com.fasterxml.jackson.core','jackson-core','2.21.9'),('com.fasterxml.jackson.core','jackson-databind','2.21.9'),('com.fasterxml.jackson.core','jackson-annotations','2.21'),('at.yawk.lz4','lz4-java','1.15.0'),('com.google.guava','guava','33.8.0-jre'),('org.apache.logging.log4j','log4j-api','2.26.1')]
def sha(b):return hashlib.sha256(b).hexdigest()
def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--source',type=pathlib.Path,required=True);p.add_argument('--out',type=pathlib.Path,required=True);p.add_argument('--jar',type=pathlib.Path,required=True);p.add_argument('--maven',default='mvn');p.add_argument('--settings');p.add_argument('--workspace-extension',action='store_true');args=p.parse_args();source=args.source.resolve();out=args.out.resolve()
 assert subprocess.check_output(['git','-C',str(source),'rev-parse','HEAD'],text=True).strip()==PIN
 assert not subprocess.check_output(['git','-C',str(source),'status','--porcelain'],text=True).strip()
 out.mkdir(exist_ok=False);archive=subprocess.check_output(['git','-C',str(source),'archive',PIN]);tarfile.open(fileobj=io.BytesIO(archive)).extractall(out,filter='data')
 before={str(f.relative_to(out)):sha(f.read_bytes()) for f in out.rglob('*.java')};pom=out/'pom.xml';original=pom.read_bytes();namespace='http://maven.apache.org/POM/4.0.0';ET.register_namespace('',namespace);root=ET.fromstring(original);dm=ET.SubElement(root,'{'+namespace+'}dependencyManagement');deps=ET.SubElement(dm,'{'+namespace+'}dependencies')
 for group,artifact,version in OVERRIDES:
  d=ET.SubElement(deps,'{'+namespace+'}dependency')
  for k,v in [('groupId',group),('artifactId',artifact),('version',version)]:ET.SubElement(d,'{'+namespace+'}'+k).text=v
 props=root.find('{'+namespace+'}properties');ET.SubElement(props,'{'+namespace+'}project.build.outputTimestamp').text='2026-12-11T00:00:00Z'
 ET.ElementTree(root).write(pom,encoding='utf-8',xml_declaration=True)
 if args.workspace_extension:subprocess.run(['python',str(pathlib.Path(__file__).with_name('integrate_workspace.py')),'--source',str(out)],check=True)
 command=[args.maven,'-B']+(['-s',str(pathlib.Path(args.settings).resolve())] if args.settings else [])+['verify']
 subprocess.run(command,cwd=out,check=True)
 after={str(f.relative_to(out)):sha(f.read_bytes()) for f in out.rglob('*.java') if 'target' not in f.relative_to(out).parts};assert before==after,'Upstream Java source changed'
 jar=out/'causalqa-cli/target/causalqa-cli-1.0.0.jar';args.jar.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(jar,args.jar)
 receipt={'schemaVersion':1,'kind':'PINNED_UPSTREAM_SOURCE_WITH_DEPENDENCY_OVERLAY','sourceCommit':PIN,'sourceArchiveSha256':sha(archive),'originalParentPomSha256':sha(original),'overlayParentPomSha256':sha(pom.read_bytes()),'recipeSha256':sha(pathlib.Path(__file__).read_bytes()),'dependencyOverrides':[dict(groupId=g,artifactId=a,version=v) for g,a,v in OVERRIDES],'javaSourceHashes':before,'javaSourcesUnchanged':True,'jarSha256':sha(args.jar.read_bytes()),'upstreamPublishedBinary':False,'workspaceExtension':args.workspace_extension,'mavenVerifyPassed':True,'timestamp':datetime.datetime.now(datetime.timezone.utc).isoformat()};args.jar.with_suffix('.build-receipt.json').write_text(json.dumps(receipt,indent=2));print(json.dumps({k:v for k,v in receipt.items() if k!='javaSourceHashes'}))
if __name__=='__main__':main()
