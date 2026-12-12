"""Build a signed CamFerry release without credentials in the checkout."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
LOCAL = Path.home() / ".android/camferry/release.jks"
REPO = "kitsch-9527/camferry"
CERT = "ab8869e4d7f65f6fed04affc922522fb24db8798c521b1bffbcc778dece77a88"


def credentials():
    return subprocess.check_output([
        "security", "find-generic-password", "-s", "dev.camferry.release",
        "-a", "signing", "-w"
    ]).strip()


def provision():
    # Send directly over stdin, never via shell arguments or stdout.
    for name, value in [("CAMFERRY_JKS", base64.b64encode(LOCAL.read_bytes())),
                        ("CAMFERRY_CREDENTIALS", credentials())]:
        subprocess.run(["gh", "secret", "set", name, "--repo", REPO,
                        "--env", "production"], input=value, check=True)


def version_code(version):
    if not re.fullmatch(r"[1-9][0-9]{0,2}(?:\.(?:0|[1-9][0-9]{0,2})){2}", version):
        raise ValueError("Expected X.Y.Z (1–999, 0–999, 0–999)")
    major, minor, patch = map(int, version.split("."))
    return major * 1000000 + minor * 1000 + patch


def build(version):
    code = version_code(version)
    with tempfile.TemporaryDirectory() as tmp:
        if os.environ.get("GITHUB_ACTIONS"):
            key = Path(tmp) / "release.jks"
            key.write_bytes(base64.b64decode(os.environ.pop("CAMFERRY_JKS"), validate=True))
            data = os.environ.pop("CAMFERRY_CREDENTIALS")
        else:
            key, data = LOCAL, credentials()
        fields = json.loads(base64.b64decode(data, validate=True))
        env = dict(os.environ, CAMFERRY_STORE_FILE=str(key),
                   CAMFERRY_KEY_ALIAS=fields["keyAlias"],
                   CAMFERRY_KEY_PASSWORD=fields["keyPassword"],
                   CAMFERRY_STORE_PASSWORD=fields["storePassword"])
        if os.environ.get("GITHUB_ACTIONS"):
            for value in fields.values():
                print("::add-mask::" + value, flush=True)
        subprocess.run(["./gradlew", "--no-daemon", "--no-configuration-cache",
                        "--no-build-cache", "-PcamferryVersion=" + version,
                        "-PcamferryCode=" + str(code), "-PupdateRepository=" + REPO,
                        ":app:lintRelease", ":app:assembleRelease"], env=env, check=True)


def verify(version):
    code = version_code(version)
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
    tools = sdk / "build-tools/37.0.0"
    out = ROOT / "dist" / ("v" + version)
    out.mkdir(exist_ok=True, parents=True)
    files = {"CamFerry": Path("app/build/outputs/apk/release/app-release.apk"),
             "gx85": Path("plugins/gx85/build/outputs/apk/release/gx85-provider-release.apk")}
    for name in ("sony", "ezshare"):
        files[name] = Path(f"plugins/transfer/build/outputs/apk/{name}/release/transfer-provider-{name}-release.apk")
    components = []
    with ZipFile(files["CamFerry"]) as host:
        if sorted(n for n in host.namelist() if n.endswith(".apk")) != [
                "assets/plugins/" + n + ".apk" for n in ("ezshare", "gx85", "sony")]:
            raise ValueError("Unexpected embedded APK list")
        for name, apk in files.items():
            package = "com.kitsch.gx85sync" if name == "CamFerry" else "dev.camferry.plugin." + name
            data = apk.read_bytes()
            if name != "CamFerry" and host.read("assets/plugins/" + name + ".apk") != data:
                raise ValueError("Embedded plugin mismatch: " + name)
            info = subprocess.check_output([tools / "aapt", "dump", "badging", apk], text=True)
            expected = f"package: name='{package}' versionCode='{code}' versionName='{version}'"
            if expected not in info or "sdkVersion:'26'" not in info or "application-debuggable" in info:
                raise ValueError("Bad APK metadata: " + name)
            cert = subprocess.check_output([tools / "apksigner", "verify", "--print-certs", apk], text=True)
            if re.findall(r"certificate SHA-256 digest: ([0-9a-f]+)", cert) != [CERT]:
                raise ValueError("Unexpected signing certificate: " + name)
            xml = subprocess.check_output([tools / "aapt", "dump", "xmltree", apk, "AndroidManifest.xml"], text=True)
            meta = {k: int(v, 16) for k, v in re.findall(
                r'"camferry\.(minApi|maxApi|minHost)"[^\n]*\n[^\n]*?\(type 0x10\)0x([0-9a-f]+)', xml)}
            meta.setdefault("minHost", 1)
            if not meta["minApi"] <= 1 <= meta["maxApi"] or meta["minHost"] > code:
                raise ValueError("Incompatible " + name)
            filename = f"{name}-{version}.apk"
            components.append(dict(package=package, versionCode=code, minSdk=26,
                                   asset=f"v{version}/{filename}", sha256=hashlib.sha256(data).hexdigest(), **meta))
    current = json.loads(Path("catalog/index.json").read_text())["components"]
    if any(item["versionCode"] >= code for item in current):
        raise ValueError("Release must advance the stable version")
    for (name, apk), item in zip(files.items(), components):
        (out / Path(item["asset"]).name).write_bytes(apk.read_bytes())
    (out / "SHA256SUMS").write_text("".join(
        item["sha256"] + "  " + Path(item["asset"]).name + "\n" for item in components))
    (out / "index.json").write_text(json.dumps(dict(schema=1, components=components), indent=2) + "\n")
    print("Verified four signed APKs:", out)


if __name__ == "__main__":
    os.chdir(ROOT)
    os.umask(0o077)
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["build", "provision", "verify"])
    parser.add_argument("version", nargs="?")
    args = parser.parse_args()
    if args.action == "provision":
        provision()
    elif args.action == "build":
        build(args.version)
        verify(args.version)
    else:
        verify(args.version)
