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


HOST = "com.kitsch.gx85sync"
PREFIX = "dev.camferry.plugin."


def plugin_info(plugin, version):
    registry = json.loads((ROOT / "plugins/independent.json").read_text())
    if (not re.fullmatch("[a-z][a-z0-9_]*", plugin) or plugin not in registry
            or plugin in ("gx85", "sony", "ezshare")):
        raise ValueError("Unknown independent plugin")
    if not re.fullmatch(r"(?:0|[1-9][0-9]{0,2})(?:[.](?:0|[1-9][0-9]{0,2})){2}", version):
        raise ValueError("Invalid plugin version")
    return registry[plugin]


def merge_catalog(current, changes):
    if current["schema"] != 1:
        raise ValueError("Unsupported schema")
    rows = {row["package"]: row for row in current["components"]}
    if len(rows) != len(current["components"]):
        raise ValueError("Duplicate package")
    for row in changes:
        key = row["package"]
        if row["versionCode"] <= rows.get(key, {}).get("versionCode", 0):
            raise ValueError("Release must advance " + key)
        rows[key] = row
    host = rows[HOST]
    for row in rows.values():
        if (row["minHost"] > host["versionCode"] or row["minApi"] > host["maxApi"]
                or row["maxApi"] < host["minApi"]):
            raise ValueError("Incompatible " + row["package"])
    return dict(current, components=list(rows.values()))


def build(version, plugin=None):
    if plugin:
        plugin_info(plugin, version)
        tasks = [f":{plugin}-provider:{task}Release" for task in ("lint", "assemble")]
    else:
        tasks = ["-PcamferryVersion=" + version, "-PcamferryCode=" + str(version_code(version)),
                 "-PupdateRepository=" + REPO, ":app:lintRelease", ":app:assembleRelease"]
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
                        "--no-build-cache", *tasks], env=env, check=True)


def verify(version, plugin=None):
    if plugin:
        spec = plugin_info(plugin, version)
        tag = f"{plugin}-v{version}"
        folder = Path(f"plugins/{plugin}/build/outputs/apk/release")
        metadata = json.loads((folder / "output-metadata.json").read_text())
        element, = metadata["elements"]
        code = element["versionCode"]
        files = {plugin: folder / f"{plugin}-provider-release.apk"}
    else:
        tag = "v" + version
        code = version_code(version)
        files = {"CamFerry": Path("app/build/outputs/apk/release/app-release.apk"),
                 "gx85": Path("plugins/gx85/build/outputs/apk/release/gx85-provider-release.apk")}
        for name in ("sony", "ezshare"):
            files[name] = Path(f"plugins/transfer/build/outputs/apk/{name}/release/transfer-provider-{name}-release.apk")
        with ZipFile(files["CamFerry"]) as host:
            embedded = sorted(n for n in host.namelist() if n.endswith(".apk"))
            if embedded != [f"assets/plugins/{n}.apk" for n in ("ezshare", "gx85", "sony")]:
                raise ValueError("Unexpected embedded APK list")
            for name, apk in files.items():
                if name != "CamFerry" and host.read(f"assets/plugins/{name}.apk") != apk.read_bytes():
                    raise ValueError("Embedded plugin mismatch: " + name)
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
    tools = sdk / "build-tools/37.0.0"
    out = ROOT / "dist" / tag
    out.mkdir(exist_ok=True, parents=True)
    components = []
    for name, apk in files.items():
        package = HOST if name == "CamFerry" else PREFIX + name
        data = apk.read_bytes()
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
        if not meta["minApi"] <= 1 <= meta["maxApi"]:
            raise ValueError("Incompatible " + name)
        filename = f"{name}-{version}.apk"
        components.append(dict(package=package, versionCode=code, minSdk=26,
                               asset=f"{tag}/{filename}", sha256=hashlib.sha256(data).hexdigest(), **meta))
        if plugin:
            components[-1]["notes"] = (
                f'{spec["brand"]} · {spec["name"]} {version}（{"、".join(spec["models"])}）。{spec["notes"]}')
    catalog = merge_catalog(json.loads(Path("catalog/index.json").read_text()), components)
    expected = {Path(row["asset"]).name for row in components}
    if any(path.name not in expected for path in out.glob("*.apk")):
        raise ValueError("Unexpected APK in output directory")
    for (name, apk), item in zip(files.items(), components):
        (out / Path(item["asset"]).name).write_bytes(apk.read_bytes())
    (out / "SHA256SUMS").write_text("".join(
        item["sha256"] + "  " + Path(item["asset"]).name + "\n" for item in components))
    (out / "index.json").write_text(json.dumps(catalog, indent=2, ensure_ascii=False) + "\n")
    print("Verified signed APKs:", out)


if __name__ == "__main__":
    os.chdir(ROOT)
    os.umask(0o077)
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["build", "provision", "verify"])
    parser.add_argument("version", nargs="?")
    parser.add_argument("--plugin", default="")
    args = parser.parse_args()
    if args.action == "provision":
        provision()
    elif args.action == "build":
        build(args.version, args.plugin)
        verify(args.version, args.plugin)
    else:
        verify(args.version, args.plugin)
