"""Synthetic read-only UI fixture. Use adb reverse tcp:18485 tcp:18485 on a test emulator."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import argparse
import time
from xml.sax.saxutils import escape
from xml.etree import ElementTree as ET

photo = (Path(__file__).resolve().parents[1] / "gx85/sample.jpg").read_bytes()


class Handler(BaseHTTPRequestHandler):
    def respond(self, data):
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Content-Type", "image/jpeg" if data is photo else "text/xml")
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path == "/raw":
            time.sleep(self.server.delay)
            return self.respond(b"II\x2a\x00" + bytes(15996))
        if self.path == "/photo":
            time.sleep(self.server.delay)
            return self.respond(photo)
        if self.path == "/desc":
            content = """<root><device><modelName>ILCE-7S</modelName><UDN>uuid:fixture</UDN>
            <service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
            <controlURL>/cds</controlURL></service></device></root>"""
            if self.server.push:
                push = """<service><serviceType>urn:schemas-sony-com:service:XPushList:1</serviceType>
                    <controlURL>/push</controlURL></service>"""
                content = content.replace("</device>", push + "</device>")
        elif "devicemac" in self.path:
            content = "<r><mac>mock-card</mac></r>"
        elif "GetFolders" in self.path:
            content = '<r><folder type="0"><name>100_TEST</name></folder></r>'
        elif "GetFiles" in self.path:
            rows = (f'<photo type="0"><name>TEST{i:04}.JPG</name><imgURL>/photo</imgURL></photo>'
                    for i in range(self.server.photos))
            content = "<r>" + "".join(rows) + "</r>"
        else:
            return self.send_error(404)
        self.respond(content.encode())

    def do_POST(self):
        body = ET.fromstring(self.rfile.read(int(self.headers["Content-Length"])))
        if self.path == "/push" and self.server.push:
            action = self.headers["SOAPACTION"].strip('"').split("#")[-1]
            if action not in {"X_TransferStart", "X_GetPushRoot", "X_TransferProgress", "X_TransferEnd"}:
                return self.send_error(400)
            print(action, [(node.tag, node.text) for node in body.iter() if not len(node)], flush=True)
            return self.respond(f"<{action}Response/>".encode())
        if self.path != "/cds":
            return self.send_error(404)
        if body.findtext(".//ObjectID") != ("PushRoot" if self.server.push else "0"):
            return self.send_error(400)
        start = int(body.findtext(".//StartingIndex"))
        limit = int(body.findtext(".//RequestedCount"))
        rows = []
        for index in range(start, min(start + limit, self.server.photos)):
            raw = '<res protocolInfo="http-get:*:image/x-sony-arw:*" size="16000">/raw</res>' if self.server.raw else ""
            rows.append(f"""<item id="{index}"><title>DSC{index:04}.JPG</title>
                <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN">/photo</res>
                <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG" size="{len(photo)}">/photo</res>
                {raw}</item>""")
        didl = "<DIDL-Lite>" + "".join(rows) + "</DIDL-Lite>"
        self.respond(f"""<BrowseResponse><Result>{escape(didl)}</Result><NumberReturned>{len(rows)}</NumberReturned>
            <TotalMatches>{self.server.photos}</TotalMatches></BrowseResponse>""".encode())


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=18485)
    parser.add_argument("--photos", type=int, choices=range(1, 201), default=1)
    parser.add_argument("--delay", type=float, default=0)
    parser.add_argument("--sony-push", action="store_true")
    parser.add_argument("--sony-raw", action="store_true", help="Synthetic ARW header for transfer tests only")
    args = parser.parse_args()
    with ThreadingHTTPServer(("127.0.0.1", args.port), Handler) as server:
        server.push = args.sony_push
        server.raw = args.sony_raw
        server.photos = args.photos
        server.delay = args.delay
        server.serve_forever()
