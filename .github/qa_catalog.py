"""Validate actual Android metadata before publishing the QA matrix."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess

tag = os.environ["TAG"]
directory = Path("release")
signers = set()


def artifact(name, version):
    file = directory / f"{name}-{version}.apk"
    info = subprocess.check_output(["aapt", "dump", "badging", file], text=True)
    package = "com.kitsch.gx85sync.qa" if name == "host" else f"dev.camferry.plugin.{name}"
    assert f"name='{package}' versionCode='{version}'" in info
    assert "sdkVersion:'26'" in info
    certificate = subprocess.check_output(["apksigner", "verify", "--print-certs", file], text=True)
    signers.add(re.search(r"certificate SHA-256 digest: ([0-9a-f]+)", certificate)[1])
    return {
        "package": package.removesuffix(".qa"),
        "versionCode": version,
        "minSdk": 26,
        "minApi": 1,
        "maxApi": 1,
        "minHost": 1 if name == "host" else (6 if name == "gx85" else 4),
        "asset": f"{tag}/{file.name}",
        "sha256": hashlib.sha256(file.read_bytes()).hexdigest(),
    }


artifact("host", 6)
for version in (6, 7):
    components = [artifact("host", 7), artifact("demo", version - 5), artifact("gx85", version - 5)]
    catalog = {"schema": 1, "components": components}
    (directory / f"catalog-{version}.json").write_text(json.dumps(catalog, indent=2))
assert len(signers) == 1
