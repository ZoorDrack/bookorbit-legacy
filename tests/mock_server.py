#!/usr/bin/env python3
"""Disposable development server, not a BookOrbit implementation. Local test data only."""
import argparse
from uuid import UUID
from datetime import datetime, timezone, timedelta
from threading import Lock
import json
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

BOOK = Path(__file__).with_name('test-book.fb2').read_bytes()
PROGRESS = {'percentage': 20, 'cfi': 'epubcfi(/6/4!/4/2/4/1:0)', 'pageNumber': None, 'textUpdatedAt': None}
FILE = {'id': 42, 'format': 'fb2', 'role': 'primary', 'filename': 'test-book.fb2'}
CARD = {'id': 7, 'title': 'Тест синхронизации Legacy', 'authors': ['Тест Legacy'], 'files': [FILE]}
PREFIX = '/api/v1/'

class DemoProgress:
    """One disposable user and file. No persistence or connection to a real server."""
    def __init__(self, listening=False):
        self.lock = Lock()
        self.stamp = '2025-01-01T00:00:00.000Z'
        self.percent = PROGRESS['percentage']
        self.cfi = PROGRESS['cfi']
        self.narration = dict(seconds=None, fragment=None, sectionIndex=None, percentage=None, updatedAt=None)
        if listening:
            self.narration.update(seconds=17.25, fragment='part#sentence', sectionIndex=0, percentage=75,
                                  updatedAt='2024-12-31T23:59:59.000Z')
        self.sessions = {}

    def record(self, body):
        required = {'sessionId', 'startedAt', 'endedAt', 'durationSeconds', 'sessionType', 'source'}
        if set(body) == required | {'endProgress', 'progressDelta'}:
            reached, change = body['endProgress'], body['progressDelta']
            if (type(reached) not in (int, float) or type(change) not in (int, float)
                    or not 0 <= reached <= 100 or not -100 <= change <= 100
                    or not -0.0001 <= reached - change <= 100.0001):
                raise ValueError()
        elif set(body) != required:
            raise ValueError()
        key = str(UUID(body['sessionId']))
        start, end = [datetime.fromisoformat(body[k].replace('Z', '+00:00')) for k in ('startedAt', 'endedAt')]
        seconds = body['durationSeconds']
        if (body['source'] != 'android' or body['sessionType'] != 'read' or type(seconds) is not int
                or not 10 <= seconds <= (end-start).total_seconds()):
            raise ValueError()
        previous = self.sessions.get(key)
        if previous is None or seconds > previous['durationSeconds']:
            self.sessions[key] = body

    def entry(self):
        return dict(fileId=42, percentage=self.percent, updatedAt=self.stamp,
                    text=dict(cfi=self.cfi, page=None, updatedAt=self.stamp),
                    narration=self.narration.copy(),
                    kobo=dict(source=None, type=None, value=None, contentPercent=None), koreader=None)

    def save(self, body):
        write, = body['writes']
        if (set(write) != {'fileId', 'kind', 'percentage', 'text', 'editedAt'} or
                write['fileId'] != 42 or write['kind'] != 'text' or set(write['text']) != {'cfi'} or
                not write['text']['cfi'].startswith('epubcfi(') or not 0 < write['percentage'] <= 100):
            raise ValueError()
        status = 'superseded'
        if write['editedAt'] >= self.stamp:
            stamp = datetime.fromisoformat(self.stamp.replace('Z', '+00:00'))
            now = max(datetime.now(timezone.utc), stamp + timedelta(milliseconds=1))
            self.stamp = now.isoformat(timespec='milliseconds').replace('+00:00', 'Z')
            self.percent = write['percentage']
            self.cfi = write['text']['cfi']
            status = 'saved'
        return dict(results=[dict(fileId=42, status=status, progress=self.entry())])


class Handler(BaseHTTPRequestHandler):
    def respond(self, obj, code=200):
        data = json.dumps(obj, ensure_ascii=False).encode('utf-8')
        self.send_response(code)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def cookie_session(self, letter, login):
        reply = {'accessToken': 'demo-test-token'}
        if login:
            reply['user'] = {'id': 1}
        data = json.dumps(reply).encode()
        self.send_response(200)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(data)))
        self.send_header('Set-Cookie', 'refresh_token=' + letter * 64 + '; Path=/api/v1/auth; HttpOnly; Max-Age=3600')
        if login:
            self.send_header('Set-Cookie', 'unrelated=unused; Path=/; Max-Age=3600')
        self.end_headers()
        self.wfile.write(data)

    def route(self):
        path = self.path.removeprefix(PREFIX)
        if self.command in ('POST', 'PUT'):
            try:
                body = json.loads(self.rfile.read(int(self.headers.get('Content-Length', '0'))) or b'{}')
            except (ValueError, json.JSONDecodeError):
                return self.respond({'message': 'Invalid JSON'}, 400)
        else:
            body = {}
        if path == 'auth/login' and self.command == 'POST':
            native = isinstance(body, dict) and body.get('clientKind') == 'native'
            if native:
                body.pop('clientKind')
                body.pop('deviceLabel', None)
            if getattr(self.server, 'expire_login', False) and body == {'username':'cookie','password':'demo'}:
                return self.cookie_session('c', True)
            if body != {'username': 'demo', 'password': 'demo'}:
                return self.respond({'message': 'Unauthorized'}, 401)
            if getattr(self.server, 'expire_login', False):
                if not native:
                    return self.respond({'message': 'Expected native login'}, 400)
                return self.respond({'accessToken': 'expired-demo', 'refreshToken': 'a' * 64, 'user': {'id': 1}})
            return self.respond({'accessToken': 'demo-test-token', 'user': {'id': 1, 'username': 'demo'}})
        if path == 'auth/refresh' and self.command == 'POST' and getattr(self.server, 'expire_login', False):
            if body == {} and not self.headers.get('Authorization'):
                cookie = self.headers.get('Cookie', '')
                if not cookie:
                    print('Demo cookie missing from refresh', flush=True)
                for before, after in [('c','d'), ('d','e')]:
                    if 'refresh_token=' + before * 64 in cookie and 'unrelated' not in cookie:
                        return self.cookie_session(after, False)
            if body not in ({'refreshToken': 'a' * 64}, {'refreshToken': 'b' * 64}) or self.headers.get('Cookie') or self.headers.get('Authorization'):
                return self.respond({'message': 'Invalid refresh'}, 401)
            return self.respond({'accessToken': 'demo-test-token',
                                 'refreshToken': ('b' if body['refreshToken'].startswith('a') else 'a') * 64})
        if path == 'auth/logout' and self.command == 'POST':
            return self.respond({})
        if self.headers.get('Authorization') != 'Bearer demo-test-token':
            return self.respond({'message': 'Unauthorized'}, 401)
        if getattr(self.server, 'shelves', False):
            if path == 'user-statistics/summary' and self.command == 'GET':
                return self.respond(dict(trackedBooks=17, startedBooks=14, inProgressBooks=2,
                                         completedBooks=12, meanProgressPercent=76.2))
            if path == 'user-statistics/daily-reading?days=366' and self.command == 'GET':
                today = datetime.now(timezone.utc).date()
                return self.respond([dict(day=str(today - timedelta(days=ago)), readingSeconds=seconds,
                                          eventsCount=count, progressDelta=0)
                                     for ago, seconds, count in [(50, 1800, 1), (12, 3600, 2),
                                                                 (5, 1200, 1), (3, 3120, 3),
                                                                 (2, 2580, 2), (1, 1500, 1)]])
            if path == 'dashboard/scrollers/continue-reading?limit=50' and self.command == 'GET':
                second = dict(id=8, title='Дорога к маяку', authors=['Андрей Ветров'],
                              files=[dict(FILE, id=43)], readingProgress=61.25)
                other = dict(id=9, title='Только EPUB', authors=[],
                             files=[dict(FILE, id=44, format='epub')], readingProgress=15)
                completed = [dict(CARD, id=10, files=[dict(FILE, id=45)], readingProgress=100),
                             dict(CARD, id=11, files=[dict(FILE, id=46)], readingProgress=99.95),
                             dict(CARD, id=12, files=[dict(FILE, id=47)], readingProgress=98,
                                  readStatus={'status': 'read'})]
                cards = [dict(CARD, title='Тихая бухта', authors=['Анна Волина'],
                              readingProgress=37.5), second, other] + completed
                return self.respond(dict(books=cards, total=len(cards)))
            if path == 'libraries' and self.command == 'GET':
                return self.respond([{'id': i+1, 'name': name, 'bookCount': count}
                                     for i, (name, count) in enumerate([
                                         ('Домашняя библиотека', 51), ('Путешествия', 28),
                                         ('Наука и природа', 124), ('Рассказы', 12),
                                         ('Детская полка', 32), ('Новые поступления', 0)])])
            if path == 'libraries/1/books' and self.command == 'POST':
                titles = [('Тихая бухта', 'Анна Волина'), ('Дорога к маяку', 'Андрей Ветров'),
                          ('Звёзды над перевалом', 'Ирина Белова'), ('Долгая зима на острове', 'Виктор Лесной'),
                          ('Письма из старого города', 'Елена Озёрная'), ('По ту сторону реки', 'Лев Морев'),
                          ('Атлас ночного неба', 'Софья Лунина'), ('Между двумя берегами', 'Анна Волина')]
                page = body['pagination']['page']
                rows = [dict(CARD, id=7+i, title=titles[i%8][0], authors=[{'name': titles[i%8][1]}])
                        for i in range(50*page, min(50*(page+1), 51))]
                return self.respond({'items': rows, 'total': 51, 'page': page, 'size': 50})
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
        demo = getattr(self.server, 'demo', None)
        if demo and path == 'books/files/42/sessions' and self.command == 'POST':
            with demo.lock:
                try:
                    demo.record(body)
                except (KeyError, TypeError, ValueError, AttributeError):
                    return self.respond({'message': 'Invalid session'}, 400)
            self.send_response(204)
            self.end_headers()
            return
        if demo and path == 'reading-progress?fileId=42' and self.command == 'GET':
            with demo.lock:
                return self.respond(dict(items=[demo.entry()]))
        if demo and path == 'reading-progress' and self.command == 'PUT':
            with demo.lock:
                try:
                    return self.respond(demo.save(body))
                except (KeyError, TypeError, ValueError, AttributeError):
                    return self.respond({'message': 'Invalid write'}, 400)
        if path == 'books/files/42/progress':
            if self.command != 'GET':
                return self.respond({'message': 'Progress is read-only'}, 405)
            if demo:
                with demo.lock:
                    return self.respond(dict(percentage=demo.percent, cfi=demo.cfi, updatedAt=demo.stamp,
                                             pageNumber=None, textUpdatedAt=demo.stamp))
            return self.respond(PROGRESS)
        return self.respond({'message': 'Not found'}, 404)

    do_GET = route
    do_POST = route
    do_PUT = route

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--host', default='127.0.0.1')
    parser.add_argument('--port', type=int, default=8097)
    parser.add_argument('--read-only', action='store_true', help='Deny downloads but allow inline reading')
    parser.add_argument('--sync', action='store_true', help='Enable in-memory reading-progress for demo file 42')
    parser.add_argument('--listening', action='store_true', help='Add an independent narration marker to --sync')
    parser.add_argument('--shelves', action='store_true', help='Use synthetic rows for KitKat UI tests')
    parser.add_argument('--expire-login', action='store_true', help='Require a native refresh after login')
    args = parser.parse_args()
    if args.listening and not args.sync:
        parser.error('--listening requires --sync')
    print(f'Mock: http://{args.host}:{args.port} (demo/demo, no real data)', flush=True)
    server = ThreadingHTTPServer((args.host, args.port), Handler)
    server.read_only = args.read_only
    server.shelves = args.shelves
    server.expire_login = args.expire_login
    if args.sync:
        server.demo = DemoProgress(listening=args.listening)
    server.serve_forever()
