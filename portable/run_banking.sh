#!/bin/sh
set -eu
test "$#" -eq 1
out="$1"
if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
    echo 'Acceptance requires a distribution outside any Git checkout' >&2
    exit 64
fi

launcher="bank/extension.jar:runtime/modelforge-lab.jar"
main="io.modelforge.lab.PackagedBankingMain"
python - <<'PY'
import json
from pathlib import Path
receipt = json.loads(Path("bank/receipt.json").read_text())
receipt["transferSha256"] = "0" * 64
Path("bank/invalid-receipt.json").write_text(json.dumps(receipt))
PY
if java -cp "$launcher" "$main" --root model --incident incident --causalqa runtime/causalqa.jar \
    --domain banking --receipt bank/invalid-receipt.json --out "${out}-tampered" \
    > "${out}-tampered.log" 2>&1; then
    echo 'Untrusted banking digest was accepted' >&2
    exit 4
fi
grep -F 'Packaged digest mismatch: banking-transfer-service' "${out}-tampered.log"
java -Xmx768m -cp "$launcher" "$main" --root model --incident incident \
    --causalqa runtime/causalqa.jar --domain banking --receipt bank/receipt.json --out "$out"
hash=$(sha256sum runtime/causalqa.jar | cut -d ' ' -f 1)
python model/scripts/verify_lab.py "$out" --causalqa-jar runtime/causalqa.jar --jar-sha256 "$hash"
