"""Ephemeral loopback HTTPS fixture for the API 19 instrumented test."""
import ssl
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer


class Probe(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200 if self.path == "/ip" or self.connection.correct_name else 421)
        self.send_header("Content-Length", "0")
        self.end_headers()


def check_name(sock, name, context):
    sock.correct_name = name == "reader.example.org"


context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
context.minimum_version = context.maximum_version = ssl.TLSVersion.TLSv1_2
context.set_ciphers("ECDHE-RSA-AES128-GCM-SHA256")
context.set_servername_callback(check_name)
context.load_cert_chain(sys.argv[1], sys.argv[2])
server = HTTPServer(("127.0.0.1", 18443), Probe)
server.socket = context.wrap_socket(server.socket, server_side=True)
server.serve_forever()
