// Fake MarkMySteps share API for looking at the share page with made-up data. Read-only, nothing real.
// Usage: PORT=3000 PHOTOS=/path/to/jpgs node share-mock.mjs
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';

const PHOTOS = process.env.PHOTOS ?? new URL('./photos/', import.meta.url).pathname;
const files = fs.readdirSync(PHOTOS).filter((f) => f.endsWith('.jpg')).sort();

const day = (d) => `2026-12-${String(d).padStart(2, '0')}`;
const stop = (id, name, lat, lon, cc, idx, from, to, extra = {}) => ({
  id, name, latitude: lat, longitude: lon, countryCode: cc, travelMode: 'DRIVE', flightNumber: null, fromAirport: null,
  toAirport: null, viaAirports: [], orderIndex: idx, arrivalDate: `${day(from)}T00:00:00.000Z`,
  departureDate: `${day(to)}T00:00:00.000Z`, parentStopId: null, dayTripDate: null, nights: to - from, notes: null,
  coverMediaId: null, ...extra,
});
const stops = [
  stop('s1', 'Rabat', 34.02, -6.84, 'ma', 0, 1, 3, { travelMode: 'FLIGHT', fromAirport: 'AMS', toAirport: 'RBA' }),
  stop('s2', 'Marrakesh', 31.63, -7.99, 'ma', 1, 3, 6),
  stop('s3', "Imi n'Ifri", 31.72, -6.97, 'ma', 2, 5, 5, { parentStopId: 's2', dayTripDate: day(5), nights: 0 }),
  stop('s4', 'Ouzoud', 32.01, -6.72, 'ma', 3, 6, 7),
  stop('s5', 'Fes', 34.03, -5.0, 'ma', 4, 7, 9),
  stop('s6', 'Granada', 37.18, -3.6, 'es', 5, 9, 12),
  stop('s7', 'Sevilla', 37.39, -5.98, 'es', 6, 12, 15),
  stop('s8', 'Barcelona', 41.39, 2.17, 'es', 7, 15, 19),
];
// Where each day's photos were taken (the stop slept at, or the day trip).
const where = { 1: 's1', 2: 's1', 3: 's2', 4: 's2', 5: 's3', 6: 's4', 7: 's5', 8: 's5', 9: 's6', 10: 's6' };
const byId = Object.fromEntries(stops.map((s) => [s.id, s]));

let seed = 7;
const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
const media = files.map((f, i) => {
  const d = 1 + Math.floor((i / files.length) * 10);
  const s = byId[where[d]];
  const hour = 8 + Math.floor((i % 9) * 1.3);
  const min = Math.floor(rnd() * 59);
  const local = `${day(d)}T${String(hour).padStart(2, '0')}:${String(min).padStart(2, '0')}:00.000Z`;
  const buf = fs.readFileSync(path.join(PHOTOS, f));
  // JPEG size from the SOF marker.
  let w = 1440, h = 1080;
  for (let o = 2; o < buf.length - 9; ) {
    if (buf[o] !== 0xff) { o++; continue; }
    const m = buf[o + 1];
    const len = buf.readUInt16BE(o + 2);
    if (m >= 0xc0 && m <= 0xc3) { h = buf.readUInt16BE(o + 5); w = buf.readUInt16BE(o + 7); break; }
    o += 2 + len;
  }
  return {
    id: `m${String(i + 1).padStart(3, '0')}`, userId: i % 4 === 3 ? 'u2' : 'u1', assetType: 'IMAGE',
    takenAt: new Date(Date.parse(local) - 3600e3).toISOString(), takenAtLocal: local,
    latitude: s.latitude + (rnd() - 0.5) * 0.08, longitude: s.longitude + (rnd() - 0.5) * 0.08, width: w, height: h,
  };
});
stops[1].coverMediaId = 'm020';
// EXTRA=n: n more photos taken after the rest, as if they just came in (for the "new photos" notification).
for (let i = 0; i < Number(process.env.EXTRA ?? 0); i++) {
  const last = media[media.length - 1 - i];
  media.push({ ...last, id: `m${String(media.length + 1).padStart(3, '0')}`, takenAt: new Date(Date.parse(media.at(-1).takenAt) + 600e3).toISOString() });
}

const line = [];
const pathStops = ['s1', 's2', 's4', 's5', 's6'].map((id) => byId[id]);
for (let i = 0; i < pathStops.length - 1; i++) {
  const a = pathStops[i], b = pathStops[i + 1];
  for (let k = 0; k <= 20; k++) {
    const t = k / 20;
    line.push([a.longitude + (b.longitude - a.longitude) * t + Math.sin(t * 9) * 0.05, a.latitude + (b.latitude - a.latitude) * t + Math.cos(t * 7) * 0.04]);
  }
}
const route = { type: 'FeatureCollection', features: [{ type: 'Feature', properties: { userId: 'u1', displayName: 'Mark', pointCount: line.length }, geometry: { type: 'LineString', coordinates: line } }] };

const trip = {
  title: 'Marokko en Spanje', description: null, color: '#c98a2d', startDate: day(1), endDate: day(19),
  members: [{ userId: 'u1', role: 'OWNER', user: { displayName: 'Mark' } }, { userId: 'u2', role: 'MEMBER', user: { displayName: 'Sanne' } }],
  resolvedCoverId: 'm012', stats: { distanceKm: 1840, countries: ['ma', 'es'], days: 19, photoCount: media.length, stops: 7 },
};
const notes = [{ id: 'n1', day: day(4), title: 'De souks', body: 'Hele ochtend verdwaald in de souks. Lekkerste muntthee ooit.', authorName: 'Mark' }];
const comments = [
  { id: 'c1', mediaId: 'm030', day: null, authorName: 'Oma', body: 'Wat prachtig!', createdAt: '2026-12-06T10:00:00Z', traveller: false },
  { id: 'c2', mediaId: null, day: day(4), authorName: 'Joost', body: 'Neem je thee mee?', createdAt: '2026-12-04T20:00:00Z', traveller: false },
];
// Who liked a photo, as the server tells a share link: travellers, and a visitor (guest) under the name she gave.
const reactions = { counts: [{ target: 'm030', kind: 'heart', count: 3 }, { target: 'm045', kind: 'heart', count: 1 }], mine: {}, names: { m030: [{ kind: 'heart', name: 'Sanne', guest: false }, { kind: 'heart', name: 'Mark', guest: false }, { kind: 'heart', name: 'Oma', guest: true }], m045: [{ kind: 'heart', name: 'Sanne', guest: false }] } };

// Other trips by slug, to see more than one followed trip (Nu onderweg, the globe): /s/noorwegen is on as well,
// /s/ijsland was last month, /s/parijs is a trip to one place. Every other slug is Marokko en Spanje.
function other(title, color, owner, from, to, places) {
  const st = places.map(([name, lat, lon, cc, a, b], i) => ({
    ...stop(`o${i}`, name, lat, lon, cc, i, 1, 1), arrivalDate: `${a}T00:00:00.000Z`, departureDate: `${b}T00:00:00.000Z`,
  }));
  const ln = [];
  for (let i = 0; i < st.length - 1; i++) {
    const a = st[i], b = st[i + 1];
    for (let k = 0; k <= 16; k++) { const t = k / 16; ln.push([a.longitude + (b.longitude - a.longitude) * t + Math.sin(t * 8) * 0.08, a.latitude + (b.latitude - a.latitude) * t]); }
  }
  return {
    trip: { title, description: null, color, startDate: from, endDate: to, members: [{ userId: 'o1', role: 'OWNER', user: { displayName: owner } }],
      resolvedCoverId: 'm030', stats: { distanceKm: 920, countries: [st[0].countryCode], days: 10, photoCount: media.length, stops: st.length } },
    stops: st,
    // The same pictures, taken at this trip's own places.
    media: media.map((m, i) => ({ ...m, latitude: st[Math.floor((i / media.length) * st.length)].latitude, longitude: st[Math.floor((i / media.length) * st.length)].longitude })),
    route: { type: 'FeatureCollection', features: [{ type: 'Feature', properties: { userId: 'o1', displayName: owner }, geometry: { type: 'LineString', coordinates: ln } }] },
  };
}
const others = {
  noorwegen: other('Noorwegen met de trein', '#3d7ea6', 'Lisa', day(6), day(16), [
    ['Oslo', 59.91, 10.75, 'no', day(6), day(8)], ['Lillehammer', 61.11, 10.47, 'no', day(8), day(10)],
    ['Ålesund', 62.47, 6.15, 'no', day(10), day(13)], ['Bergen', 60.39, 5.32, 'no', day(13), day(16)],
  ]),
  // One place only: a city trip without a line, every photo taken there.
  parijs: other('Weekend Parijs', '#b0496b', 'Sanne', day(8), day(12), [['Parijs', 48.86, 2.35, 'fr', day(8), day(12)]]),
  ijsland: other('IJsland rondje', '#5b8c5a', 'Joost', '2026-11-02', '2026-11-11', [
    ['Reykjavik', 64.15, -21.94, 'is', '2026-11-02', '2026-11-05'], ['Vik', 63.42, -19.0, 'is', '2026-11-05', '2026-11-08'], ['Akureyri', 65.68, -18.1, 'is', '2026-11-08', '2026-11-11'],
  ]),
};

const json = (res, body, status = 200) => { res.writeHead(status, { 'content-type': 'application/json' }); res.end(JSON.stringify(body)); };
http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  const p = url.pathname;
  // The app in one tap, as GET /api/app/install gives it (made-up links).
  if (p === '/api/app/install') return json(res, { android: 'https://example.invalid/markmysteps.apk', iphone: 'https://testflight.apple.com/join/EXAMPLE' });
  const thumb = p.match(/^\/api\/share\/[^/]+\/media\/m(\d+)\/thumbnail$/);
  if (thumb) {
    const f = files[(Number(thumb[1]) - 1) % files.length];
    if (!f) { res.writeHead(404); return res.end(); }
    res.writeHead(200, { 'content-type': 'image/jpeg', 'cache-control': 'max-age=3600' });
    return res.end(fs.readFileSync(path.join(PHOTOS, f)));
  }
  const m = p.match(/^\/api\/share\/([^/]+)\/(\w+)$/);
  if (m) {
    const o = others[m[1]];
    switch (m[2]) {
      case 'info': return json(res, { title: (o?.trip ?? trip).title, hasPassword: false });
      case 'session': return json(res, { token: 'tok' });
      case 'trip': return json(res, o?.trip ?? trip);
      case 'stops': return json(res, o?.stops ?? stops);
      case 'media': return json(res, o?.media ?? media);
      case 'notes': return json(res, notes);
      case 'comments': return json(res, comments);
      case 'route': return json(res, o?.route ?? route);
      case 'reactions': return json(res, reactions);
      case 'latest': return json(res, { count: media.length, latestTakenAt: media.at(-1).takenAt });
    }
  }
  if (req.method !== 'GET') {
    let raw = '';
    req.on('data', (c) => (raw += c));
    req.on('end', () => {
      console.log(req.method, p, req.headers['x-reactor'] ? `reactor=${req.headers['x-reactor']}` : '', raw);
      const mc = p.match(/^\/api\/share\/[^/]+\/(media\/(m\d+)|days\/([\d-]+))\/comments$/);
      if (req.method === 'POST' && mc) {
        const b = JSON.parse(raw || '{}');
        const c = { id: `c${Date.now()}`, mediaId: mc[2] ?? null, day: mc[3] ?? null, authorName: b.name, body: b.body, createdAt: new Date().toISOString(), traveller: false };
        comments.push(c);
        return json(res, c, 201);
      }
      const mr = p.match(/^\/api\/share\/[^/]+\/media\/(m\d+)\/reaction$/);
      if (req.method === 'PUT' && mr) {
        const b = JSON.parse(raw || '{}');
        const me = req.headers['x-reactor'];
        if (b.kind) reactions.mine[mr[1]] = b.kind; else delete reactions.mine[mr[1]];
        res.writeHead(204); return res.end();
      }
      return json(res, {}, 200);
    });
    return;
  }
  res.writeHead(404); res.end();
}).listen(Number(process.env.PORT ?? 3000), '127.0.0.1', () => console.log('share mock up'));
