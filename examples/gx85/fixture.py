"""Synthetic GX85 fixture for the Android Emulator. Requires Python 3.9+."""

import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import re
import socketserver
from threading import Thread
from time import sleep
from xml.etree import ElementTree
from xml.sax.saxutils import escape


def description():
    return b"""<root xmlns="urn:schemas-upnp-org:device-1-0"
  xmlns:pana="urn:schemas-panasonic-com:pana">
  <device>
    <deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>
    <friendlyName>CamFerry GX85 Fixture</friendlyName>
    <manufacturer>Panasonic</manufacturer>
    <modelName>LUMIX</modelName>
    <modelNumber>DMC-GX85</modelNumber>
    <UDN>uuid:camferry-gx85-fixture</UDN>
    <pana:X_FirmVersion>1.30</pana:X_FirmVersion>
    <pana:X_CamCategory>MirrorlessILC</pana:X_CamCategory>
    <serviceList><service>
      <serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
      <controlURL>/Server0/CDS_control</controlURL>
    </service></serviceList>
  </device>
</root>"""


def browse_response(base_url, media_ids, total_count):
    items = "".join(
        f"""<item id="{media_id}" parentID="0" restricted="1">
  <dc:title>Fixture {media_id}</dc:title>
  <upnp:class>object.item.imageItem</upnp:class>
  <res protocolInfo="http-get:*:application/octet-stream;PANASONIC.COM_PN=CAM_RAW_JPG">{base_url}/DO{media_id}.JPG</res>
  <res protocolInfo="http-get:*:image/jpeg;PANASONIC.COM_PN=CAM_TN">{base_url}/T{media_id}.JPG</res>
</item>"""
        for media_id in media_ids
    )
    didl = f"""<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"
  xmlns:dc="http://purl.org/dc/elements/1.1/"
  xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">{items}</DIDL-Lite>"""
    return f"""<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
<u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
  <Result>{escape(didl)}</Result>
  <NumberReturned>{len(media_ids)}</NumberReturned>
  <TotalMatches>{total_count}</TotalMatches>
  <UpdateID>0</UpdateID>
</u:BrowseResponse></s:Body></s:Envelope>""".encode()


def run(args):
    base_url = f"http://{args.camera_host}:60606"
    thumbnails = Path(__file__).with_name("sample.jpg").read_bytes()
    original = args.photo.read_bytes() if args.photo else thumbnails
    media_ids = range(1730687, 1730687 + args.photos)

    class CameraHandler(BaseHTTPRequestHandler):
        def reply(self, payload, mime):
            self.send_response(200)
            self.send_header("Content-Type", mime)
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)

        def do_GET(self):
            if self.path.endswith("/Server0/ddd"):
                self.reply(description(), "text/xml")
                return
            resource = re.fullmatch(r"/(DO|T)([0-9]{1,12})\.JPG", self.path)
            if resource is None or int(resource[2]) not in media_ids:
                self.send_error(404)
                return
            if resource[1] == "DO":
                sleep(args.download_delay)
                self.reply(original, "image/jpeg")
                return
            self.reply(thumbnails, "image/jpeg")

        def do_POST(self):
            if self.path != "/Server0/CDS_control":
                self.send_error(404)
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if not 0 < length <= 16384:
                    raise ValueError("invalid SOAP body size")
                envelope = ElementTree.fromstring(self.rfile.read(length))
                parameters = {node.tag.rsplit("}", 1)[-1]: node.text for node in envelope.iter()}
                if parameters["ObjectID"] != "0" or parameters["BrowseFlag"] != "BrowseDirectChildren":
                    raise ValueError("unsupported operation")
                start = int(parameters["StartingIndex"])
                count = int(parameters["RequestedCount"])
                if start < 0 or count < 0:
                    raise ValueError("invalid page")
            except (ElementTree.ParseError, KeyError, ValueError, TypeError):
                self.send_error(400, "Invalid Browse request")
                return
            page = media_ids[start : start + (count or len(media_ids))]
            self.reply(browse_response(base_url, page, len(media_ids)), "text/xml")

    class DiscoveryHandler(socketserver.BaseRequestHandler):
        def handle(self):
            request, sock = self.request
            if not request.startswith(b"M-SEARCH"):
                return
            reply = (
                "HTTP/1.1 200 OK\r\n"
                "ST: urn:schemas-upnp-org:device:MediaServer:1\r\n"
                f"LOCATION: {base_url}/Server0/ddd\r\n"
                "USN: uuid:camferry-gx85-fixture\r\n\r\n"
            )
            sock.sendto(reply.encode(), self.client_address)

    with socketserver.UDPServer(("127.0.0.1", 1900), DiscoveryHandler) as discovery:
        worker = Thread(target=discovery.serve_forever, daemon=True)
        worker.start()
        try:
            with ThreadingHTTPServer(("127.0.0.1", 60606), CameraHandler) as camera:
                print(f"GX85 fixture ready for the emulator at {base_url}", flush=True)
                camera.serve_forever()
        finally:
            discovery.shutdown()
            worker.join()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--camera-host", default="10.0.2.2")
    parser.add_argument("--photos", type=int, default=12)
    parser.add_argument("--download-delay", type=float, default=0.8, metavar="SECONDS")
    parser.add_argument("--photo", type=Path, help="Optional JPEG used for original downloads")
    options = parser.parse_args()
    if options.photos < 1 or options.download_delay < 0:
        parser.error("Specify at least one photo and a non-negative download delay.")
    run(options)
