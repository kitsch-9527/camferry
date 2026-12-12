"""Validate actual Android metadata before publishing the QA matrix."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
from zipfile import ZipFile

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
        "minHost": 1 if name == "host" else {"gx85": 6, "demo": 4, "sony": 8, "ezshare": 8}[name],
        "asset": f"{tag}/{file.name}",
        "sha256": hashlib.sha256(file.read_bytes()).hexdigest(),
    }


with ZipFile(directory / "host-10.apk") as host:
    for plugin in ("gx85", "sony", "ezshare"):
        assert host.read(f"assets/plugins/{plugin}.apk") == (directory / f"{plugin}-2.apk").read_bytes(), plugin

artifact("host", 9)
for version in (9, 10):
    components = [artifact("host", 10)] + [artifact(name, version - 8) for name in ("demo", "gx85", "sony", "ezshare")]
    catalog = {"schema": 1, "components": components}
    (directory / f"catalog-{version}.json").write_text(json.dumps(catalog, indent=2))
assert len(signers) == 1
