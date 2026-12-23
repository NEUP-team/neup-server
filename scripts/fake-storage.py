"""scripts/test-backup.sh가 쓰는 가짜 Google Cloud 메타데이터 서버와 저장소입니다."""
import base64
import hashlib
import json
import pathlib
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse

SAVE_DIR = pathlib.Path(sys.argv[2])


class Handler(BaseHTTPRequestHandler):
    def respond(self, status, body):
        payload = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def do_GET(self):
        if self.headers.get("Metadata-Flavor") != "Google":
            return self.respond(403, {})
        self.respond(200, {"access_token": "test-token"})

    def do_POST(self):
        content = self.rfile.read(int(self.headers["Content-Length"]))
        url = urlparse(self.path)
        bucket = url.path.split("/")[5]
        if self.headers.get("Authorization") != "Bearer test-token" or bucket == "denied":
            return self.respond(403, {})
        if bucket == "broken":
            content = content[:-1]
        name = parse_qs(url.query)["name"][0]
        (SAVE_DIR / pathlib.Path(name).name).write_bytes(content)
        md5 = base64.b64encode(hashlib.md5(content).digest()).decode()
        self.respond(200, {"name": name, "md5Hash": md5})

    def log_message(self, *args):
        pass


HTTPServer(("127.0.0.1", int(sys.argv[1])), Handler).serve_forever()
