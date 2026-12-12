"""Render GitHub Pages links from the same stable catalog used by Android."""
import json
import os
from pathlib import Path
import re


def render(html, catalog, repo):
    html = re.sub(r'href="\.\./((?:docs|examples)/[^"]+)"',
                  lambda m: f'href="{repo}/blob/main/{m[1]}"', html)
    rows = catalog["components"]
    plugin_label = ""
    host = next((r for r in rows if r["package"] == "com.kitsch.gx85sync"), None)
    if host:
        match = re.fullmatch(r'v(\d+\.\d+\.\d+)/CamFerry-\1\.apk', host["asset"])
        if not match:
            raise ValueError("Invalid host asset")
        version = match[1]
        label = f'影渡 {version}（构建 {int(host["versionCode"])}）'
        title = f"下载影渡 {version}"
        plugin_label = f" · 插件 {version}"
        text = "Android 8.0 起。主应用已内置三个插件，可按需离线安装。"
        links = (f'<a class="button" href="{repo}/releases/download/{host["asset"]}">下载 APK ↓</a>'
                 f'<a class="button secondary" href="{repo}/releases/tag/v{version}">版本详情</a>')
    else:
        label = title = "影渡 1.0.0 · 首发筹备中"
        text = "应用与 GX85、ez Share、Sony α7S 三个插件计划以 1.0.0 首次发布。正式安装包将在这里提供。"
        links = f'<a class="button" href="{repo}">查看项目 ↗</a>'
        html = html.replace('>下载 APK ↓</button>', '>发布进度</button>').replace(
            '>↓ 下载 Android 版</button>', '>了解发布进度</button>')
    html = re.sub(r'影渡 [0-9.]+（构建 \d+）', label, html)
    html = re.sub(r' · 插件 [0-9.]+</small>', plugin_label + '</small>', html)
    html = html.replace('固件 1.30</small>', '固件 1.30' + plugin_label + '</small>')
    html = re.sub(r'(<h2 id="downloadTitle">)[^<]+', lambda m: m[1] + title, html)
    html = re.sub(r'(<p id="downloadDescription">)[^<]+', lambda m: m[1] + text, html)
    html, count = re.subn(r'<a class="button" href="\.\./dist/[^"]+" data-local-apk download>[^<]+</a>',
                          lambda _: links, html)
    if count != 1 or 'href="../' in html or label not in html:
        raise ValueError("Check site template and links")
    return html


if __name__ == "__main__":
    page = Path("site/index.html")
    page.write_text(render(page.read_text(), json.loads(Path("catalog/index.json").read_text()),
                           os.environ["REPO_URL"]))
