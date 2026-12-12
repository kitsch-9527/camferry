"""Synthetic read-only UI fixture. Use adb reverse tcp:18485 tcp:18485 on a test emulator."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import argparse
import time
from xml.sax.saxutils import escape

photo = (Path(__file__).resolve().parents[1] / "gx85/sample.jpg").read_bytes()


class Handler(BaseHTTPRequestHandler):
    def respond(self, data):
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Content-Type", "image/jpeg" if data is photo else "text/xml")
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path == "/photo":
            time.sleep(self.server.delay)
            return self.respond(photo)
        if self.path == "/desc":
            content = """<root><device><modelName>ILCE-7S</modelName><UDN>uuid:fixture</UDN>
            <service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
            <controlURL>/cds</controlURL></service></device></root>"""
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
        if self.path != "/cds":
            return self.send_error(404)
        self.rfile.read(int(self.headers["Content-Length"]))
        didl = f"""<DIDL-Lite><item id="1"><title>DSC0001.JPG</title>
        <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG" size="{len(photo)}">/photo</res>
        </item></DIDL-Lite>"""
        self.respond(f"""<BrowseResponse><Result>{escape(didl)}</Result><NumberReturned>1</NumberReturned>
            <TotalMatches>1</TotalMatches></BrowseResponse>""".encode())


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=18485)
    parser.add_argument("--photos", type=int, choices=range(1, 30), default=1)
    parser.add_argument("--delay", type=float, default=0)
    args = parser.parse_args()
    with ThreadingHTTPServer(("127.0.0.1", args.port), Handler) as server:
        server.photos = args.photos
        server.delay = args.delay
        server.serve_forever()
