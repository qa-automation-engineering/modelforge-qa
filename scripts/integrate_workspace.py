#!/usr/bin/env python3
"""Optional additive React navigation for the companion ModelForge workspace.
Apply only to an isolated CausalQA build tree, never the user's upstream working copy.
"""
import argparse,pathlib,subprocess,hashlib,json
p=argparse.ArgumentParser(description=__doc__);p.add_argument('--source',type=pathlib.Path,required=True);args=p.parse_args();root=args.source.resolve();path=root/'web-ui/src/main.tsx';text=path.read_text();before=hashlib.sha256(text.encode()).hexdigest()
old='<nav>{tabs.map(([id,label])=><button key={id} data-tab={id} className={tab===id?\'active\':\'\'} onClick={()=>setTab(id)}>{label}</button>)}</nav>'
new='<nav>{tabs.map(([id,label])=><button key={id} data-tab={id} className={tab===id?\'active\':\'\'} onClick={()=>setTab(id)}>{label}</button>)}<a className="modelforge-link" href="http://127.0.0.1:18781/#models" target="_blank" rel="noopener">Models ↗</a><a className="modelforge-link" href="http://127.0.0.1:18781/#exploration" target="_blank" rel="noopener">Exploration ↗</a></nav>'
assert text.count(old)==1,'Unsupported upstream navigation revision';path.write_text(text.replace(old,new));css=root/'causalqa-server/src/main/resources/web/styles.css';css.write_text(css.read_text()+'\n.modelforge-link{display:block;padding:12px 14px;text-decoration:none;font-size:14px;color:var(--green)}\n')
subprocess.run(['npm','ci','--ignore-scripts'],cwd=root/'web-ui',check=True);subprocess.run(['npm','run','build'],cwd=root/'web-ui',check=True)
receipt=dict(kind='ADDITIVE_COMPANION_WORKSPACE_NAVIGATION',sourceBeforeSha256=before,sourceAfterSha256=hashlib.sha256(path.read_bytes()).hexdigest(),bridge='Explicit local companion links; comparison pages are preserved',expectedModelForgeOrigin='http://127.0.0.1:18781');(root/'workspace-extension.json').write_text(json.dumps(receipt,indent=2));print(json.dumps(receipt))
