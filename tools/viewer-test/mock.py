# A made-up MarkMySteps server for tests on this Mac: one trip under way with 24 photos, and the website when it is built (folder web).
import datetime, json, mimetypes, subprocess, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
HERE = Path(__file__).parent
U = '11111111-1111-4111-8111-111111111111'; T = '22222222-2222-4222-8222-222222222222'
mid = lambda i: '33333333-3333-4333-8333-%012d' % i
def dim(k):
    o = subprocess.run(['sips', '-g', 'pixelWidth', '-g', 'pixelHeight', str(HERE / 'pics' / ('%d.jpg' % k))], capture_output=True, text=True).stdout.split()
    return int(o[-3]) * 11, int(o[-1]) * 11
PD = [dim(k) for k in range(8)]
DAY0 = datetime.date.today() - datetime.timedelta(days=5)
iso = lambda k: (DAY0 + datetime.timedelta(days=k)).isoformat()
at = lambda i: '%sT%02d:00:00.000Z' % (iso(i // 6), 9 + i % 6)
media = [dict(id=mid(i), userId=U, immichAssetId=None, assetType='IMAGE', takenAt=at(i), takenAtLocal=at(i), latitude=40.18 + i * .01, longitude=44.51 + i * .01,
    width=PD[i % 8][0], height=PD[i % 8][1], caption='Ontbijt met uitzicht' if i == 1 else None) for i in range(24)]
user = dict(id=U, displayName='Sam Test', username='sam', hasAvatar=False)
trips = [dict(id=T, title='Rondreis Armenië', startDate=iso(0), endDate=iso(9), ownerId=U, members=[dict(userId=U, user=user, role='OWNER', canTrack=True, pending=False)], resolvedCoverId=mid(0),
    distanceKm=640, color=None, routePath=[], flightPath=[], stopPoints=[[44.51, 40.18], [44.95, 40.55]], countryCodes=['AM'], photoCount=24)]
def stop(n, name, a, b, lat, lon): return dict(id='44444444-4444-4444-8444-%012d' % n, name=name, nights=b - a, orderIndex=n, parentStopId=None, latitude=lat, longitude=lon,
    countryCode='AM', travelMode='GROUND', arrivalDate=iso(a), departureDate=iso(b))
stops = [stop(0, 'Jerevan', 0, 3, 40.18, 44.51), stop(1, 'Dilidzjan', 3, 9, 40.44, 44.67)]
import base64
b64 = lambda o: base64.urlsafe_b64encode(json.dumps(o).encode()).decode().rstrip('=')
JWT = b64(dict(alg='none')) + '.' + b64(dict(sub=U, exp=int(time.time()) + 864000)) + '.x'
class H(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def log_message(self, *a): pass
    def out(self, body, kind='application/json', code=200):
        if not isinstance(body, bytes): body = json.dumps(body).encode()
        self.send_response(code); self.send_header('Content-Type', kind); self.send_header('Content-Length', str(len(body))); self.end_headers()
        try: self.wfile.write(body)
        except BrokenPipeError: pass
    def go(self):
        self.rfile.read(int(self.headers.get('Content-Length') or 0))
        p = self.path.split('?')[0]
        if not p.startswith('/api'):
            f = HERE / 'web' / p.lstrip('/')
            if not f.is_file(): f = HERE / 'web' / 'index.html'
            return self.out(f.read_bytes(), mimetypes.guess_type(str(f))[0] or 'application/octet-stream')
        if p == '/api/share/demo/info': return self.out(dict(title='Rondreis Armenië', hasPassword=False))
        if p == '/api/share/demo/session': return self.out(dict(token='tok'))
        if p in ('/api/share/demo', '/api/share/demo/trip'): return self.out({**trips[0], 'members': [], 'stats': dict(distanceKm=640, countries=['AM'], days=10, photoCount=24, stops=2)})
        if p in ('/api/auth/login', '/api/auth/refresh'): return self.out(dict(accessToken=JWT, refreshToken='r', user=user))
        if p == '/api/users/me': return self.out(user)
        if p == '/api/trips': return self.out(trips)
        if p == f'/api/trips/{T}': return self.out(trips[0])
        if p.endswith('/stops'): return self.out(stops)
        if p.endswith('/media'): return self.out(media)
        if p.endswith('/reactions'): return self.out(dict(counts=[], mine={}, names={}))
        if p.endswith('/thumbnail'):
            i = int([x for x in p.split('/') if x.startswith('33333333')][0][-12:]); return self.out((HERE / 'pics' / ('%d.jpg' % (i % 8))).read_bytes(), 'image/jpeg')
        if p.endswith('/count'): return self.out(dict(unread=0, pending=0))
        if p.endswith('/stats'): return self.out(dict(trips=1, days=10, countries=['AM'], places=2, flights=0, distanceKm=640, photoCount=24, ownPhotoCount=24, ongoing=1))
        if p == '/api/health': return self.out(dict(ok=True))
        if p.endswith('/avatar') or p.endswith('/route'): return self.out(dict(message='Not found'), code=404)
        return self.out([])
    do_GET = do_POST = do_PUT = do_PATCH = do_DELETE = go
ThreadingHTTPServer(('127.0.0.1', int(sys.argv[1])), H).serve_forever()
