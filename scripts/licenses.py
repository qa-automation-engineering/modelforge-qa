#!/usr/bin/env python3
"""Inventory embedded Maven licenses, resolving inherited licenses from the local Maven cache."""
import argparse,pathlib,json,zipfile,xml.etree.ElementTree as ET
NS={'m':'http://maven.apache.org/POM/4.0.0'}
def licenses(data,seen=None):
 seen=set() if seen is None else seen
 root=ET.fromstring(data);found=[{'name':e.findtext('m:name',namespaces=NS),'url':e.findtext('m:url',namespaces=NS)} for e in root.findall('m:licenses/m:license',NS)]
 if found:return found
 p=root.find('m:parent',NS)
 if p is not None:
  g=p.findtext('m:groupId',namespaces=NS);a=p.findtext('m:artifactId',namespaces=NS);v=p.findtext('m:version',namespaces=NS);key=(g,a,v)
  if key not in seen and all(key) and '${' not in v:
   seen.add(key);file=pathlib.Path.home()/'.m2/repository'/g.replace('.','/')/a/v/(a+'-'+v+'.pom')
   if file.is_file():return licenses(file.read_bytes(),seen)
 return []
def main():
 p=argparse.ArgumentParser();p.add_argument('--out',type=pathlib.Path,required=True);p.add_argument('jars',nargs='+',type=pathlib.Path);args=p.parse_args();rows=[]
 for jar in args.jars:
  with zipfile.ZipFile(jar) as z:
   for name in sorted(z.namelist()):
    if name.startswith('META-INF/maven/') and name.endswith('/pom.xml'):
     parts=name.split('/');group,artifact=parts[-3:-1];text=z.read(name);doc=ET.fromstring(text);version=doc.findtext('m:version',namespaces=NS) or doc.findtext('m:parent/m:version',namespaces=NS);props_name=name[:-7]+'pom.properties'
     if props_name in z.namelist():
      props=dict(line.split('=',1) for line in z.read(props_name).decode().splitlines() if '=' in line and not line.startswith('#'));version=props.get('version',version)
     items=licenses(text)
     if not items and group in ['io.modelforge','io.causalqa']:items=[dict(name='MIT License',url='https://github.com/qa-automation-engineering/'+('CausalQA/blob/12d10bab20a72ed58a31c5393ca6290a3f688308/LICENSE' if group=='io.causalqa' else 'modelforge-qa/blob/main/LICENSE'),basis='Repository-level license, not inferred from missing POM metadata')]
     rows.append(dict(distribution=jar.name,groupId=group,artifactId=artifact,declaredVersion=version,licenses=items,status='RESOLVED' if items else 'REVIEW_REQUIRED'))
 args.out.parent.mkdir(parents=True,exist_ok=True);args.out.write_text(json.dumps(dict(scope='Embedded Maven POM licenses; excludes JDK/container OS and non-Maven bundled resources',components=rows,unresolved=sum(not r['licenses'] for r in rows)),indent=2));print('LICENSE_INVENTORY',len(rows),'unresolved',sum(not r['licenses'] for r in rows))
if __name__=='__main__':main()
