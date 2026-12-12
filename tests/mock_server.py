#!/usr/bin/env python3
"""Disposable development server, not a BookOrbit implementation. Local test data only."""
import argparse
import json
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

BOOK = Path(__file__).with_name('test-book.fb2').read_bytes()
PROGRESS = {'percentage': 20, 'cfi': 'epubcfi(/6/4!/4/2/4/1:0)', 'pageNumber': None, 'textUpdatedAt': None}
FILE = {'id': 42, 'format': 'fb2', 'role': 'primary', 'filename': 'test-book.fb2'}
CARD = {'id': 7, 'title': 'Тест синхронизации Legacy', 'authors': ['Тест Legacy'], 'files': [FILE]}
PREFIX = '/api/v1/'

class Handler(BaseHTTPRequestHandler):
    def respond(self, obj, code=200):
        data = json.dumps(obj, ensure_ascii=False).encode('utf-8')
        self.send_response(code)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def route(self):
        path = self.path.removeprefix(PREFIX)
        if self.command == 'POST':
            try:
                body = json.loads(self.rfile.read(int(self.headers.get('Content-Length', '0'))) or b'{}')
            except (ValueError, json.JSONDecodeError):
                return self.respond({'message': 'Invalid JSON'}, 400)
        else:
            body = {}
        if path == 'auth/login' and self.command == 'POST':
            if body != {'username': 'demo', 'password': 'demo'}:
                return self.respond({'message': 'Unauthorized'}, 401)
            return self.respond({'accessToken': 'demo-test-token', 'user': {'id': 1, 'username': 'demo'}})
        if self.headers.get('Authorization') != 'Bearer demo-test-token':
            return self.respond({'message': 'Unauthorized'}, 401)
        if path == 'libraries' and self.command == 'GET':
            return self.respond([{'id': 1, 'name': 'Тестовая библиотека'}])
        if path == 'libraries/1/books' and self.command == 'POST':
            if body.get('pagination') != {'page': 0, 'size': 50}:
                return self.respond({'message': 'Unexpected pagination'}, 400)
            return self.respond({'items': [CARD], 'total': 1, 'page': 0, 'size': 50})
        if path == 'books/7' and self.command == 'GET':
            return self.respond(CARD)
        if path == 'books/files/42/download' and getattr(self.server, 'read_only', False):
            return self.respond({'message': 'Download forbidden'}, 403)
        if path in ('books/files/42/download', 'books/files/42/serve') and self.command == 'GET':
            self.send_response(200)
            self.send_header('Content-Type', 'application/x-fictionbook+xml')
            self.send_header('Content-Length', str(len(BOOK)))
            self.end_headers()
            self.wfile.write(BOOK)
            return
        if path == 'books/files/42/progress':
            if self.command != 'GET':
                return self.respond({'message': 'Progress is read-only'}, 405)
            return self.respond(PROGRESS)
        return self.respond({'message': 'Not found'}, 404)

    do_GET = route
    do_POST = route

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--host', default='127.0.0.1')
    parser.add_argument('--port', type=int, default=8097)
    parser.add_argument('--read-only', action='store_true', help='Deny downloads but allow inline reading')
    args = parser.parse_args()
    print(f'Mock: http://{args.host}:{args.port} (demo/demo, no real data)', flush=True)
    server = ThreadingHTTPServer((args.host, args.port), Handler)
    server.read_only = args.read_only
    server.serve_forever()
