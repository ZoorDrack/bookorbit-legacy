"""Check two demo clients sharing a single disposable file."""
from mock_server import DemoProgress, Handler, ThreadingHTTPServer
import json
from threading import Thread
from urllib.request import build_opener, ProxyHandler, Request

with ThreadingHTTPServer(('127.0.0.1', 0), Handler) as server:
    server.demo = DemoProgress(listening=True)
    Thread(target=server.serve_forever, daemon=True).start()
    opener = build_opener(ProxyHandler({}))
    headers = {'Content-Type': 'application/json'}

    def call(method, path, data=None):
        url = f'http://127.0.0.1:{server.server_port}/api/v1/{path}'
        req = Request(url, json.dumps(data).encode() if data else None, headers, method=method)
        with opener.open(req, timeout=3) as response:
            return None if response.status == 204 else json.load(response)

    login = call('POST', 'auth/login', dict(username='demo', password='demo'))
    headers['Authorization'] = 'Bearer ' + login['accessToken']
    assert call('GET', 'books/7')['files'][0]['id'] == 42
    base = call('GET', 'reading-progress?fileId=42')['items'][0]
    marker = base['narration']
    assert marker['seconds'] == 17.25 and marker['percentage'] == 75

    def move(spine, percent):
        cfi = f'epubcfi(/6/{spine}!/4/2/4/1:0)'
        change = dict(fileId=42, kind='text', percentage=percent, text=dict(cfi=cfi), editedAt=base['updatedAt'])
        return call('PUT', 'reading-progress', dict(writes=[change]))['results'][0]

    saved = move(8, 50)
    assert saved['status'] == 'saved' and saved['progress']['narration'] == marker
    conflict = move(6, 33)
    assert conflict['status'] == 'superseded' and conflict['progress']['narration'] == marker
    assert call('GET', 'books/files/42/progress')['cfi'] == 'epubcfi(/6/8!/4/2/4/1:0)'
    for duration, reached, change in [(60, 42.8, 5.6), (60, 42.8, 5.6), (125, 31, -6.2), (80, 52, 14.8)]:
        call('POST', 'books/files/42/sessions', dict(sessionId='141ddbdc-ae69-4c69-8dcb-968bf45237c1',
             startedAt='2026-01-03T00:00:00.000Z', endedAt='2026-01-03T00:03:00.000Z',
             sessionType='read', source='android', durationSeconds=duration, endProgress=reached, progressDelta=change))
    assert len(server.demo.sessions) == 1
    record = next(iter(server.demo.sessions.values()))
    assert (record['durationSeconds'], record['endProgress'], record['progressDelta']) == (125, 31, -6.2)
    assert call('GET', 'books/files/42/progress')['cfi'] == 'epubcfi(/6/8!/4/2/4/1:0)'
    print('Demo sessions OK')
    assert call('GET', 'reading-progress?fileId=42')['items'][0]['narration'] == marker
    print('Demo listening marker preserved')
    server.shutdown()
    print('Demo conflict OK')
