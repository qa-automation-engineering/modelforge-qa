#!/usr/bin/env python3
"""Create a bounded source+history transfer; does not modify any destination."""
from pathlib import Path
import subprocess,base64,gzip,json,hashlib
root=Path(__file__).resolve().parents[1]
sha=subprocess.check_output(['git','rev-parse','HEAD'],cwd=root,text=True).strip()
bundle=root/'target/continuation.bundle';bundle.unlink(missing_ok=True);subprocess.run(['git','bundle','create',str(bundle),'main'],cwd=root,check=True)
paths=subprocess.check_output(['git','ls-files','-z'],cwd=root).decode().split('\0');files={name:base64.b64encode((root/name).read_bytes()).decode() for name in paths if name}
jar=root/'target/modelforge.jar';payload={'sourceCommit':sha,'files':files,'jar':base64.b64encode(jar.read_bytes()).decode(),'jarSha256':hashlib.sha256(jar.read_bytes()).hexdigest(),'gitBundle':base64.b64encode(bundle.read_bytes()).decode()}
encoded=base64.b64encode(gzip.compress(json.dumps(payload,separators=(',',':')).encode(),mtime=0)).decode();(root/'target/source-sync-v3.b64').write_text(encoded);print(json.dumps({'sourceCommit':sha,'characters':len(encoded),'jarSha256':payload['jarSha256'],'files':len(files)}))
