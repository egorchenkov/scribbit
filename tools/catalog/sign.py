#!/usr/bin/env python3
"""Sign exactly the reviewed UTF-8 catalog. Never overwrite the APK trust anchor."""
import base64
import json
import pathlib
import subprocess

root = pathlib.Path(__file__).resolve().parents[2]
assets = root / "app/src/main/assets"
key = root / "keystore/catalog-v1.pem"
payload = (root / "tools/catalog/models.json").read_bytes()
json.loads(payload)
public = subprocess.check_output(["openssl", "pkey", "-in", key, "-pubout", "-outform", "DER"])
if public != (assets / "catalog-v1.der").read_bytes():
    raise SystemExit("Wrong catalog signing key")
signature = subprocess.check_output(["openssl", "dgst", "-sha256", "-sign", key], input=payload)
encoded = json.dumps(dict(payload=base64.b64encode(payload).decode(),
                          signature=base64.b64encode(signature).decode())) + "\n"
if len(encoded) > 65536:
    raise SystemExit("Catalog exceeds app limit")
(assets / "catalog-v1.json").write_text(encoded, encoding="ascii")
