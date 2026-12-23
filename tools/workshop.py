"""Konwerter modeli z Blockbench (.bbmodel) do modeli wbudowanych pluginu.

Laczy drobne kosci (kazda kosc to osobna encja w grze), przelicza rozmiar, zamienia siatki na obrocone kostki
i upraszcza animacje. Opis poszczegolnych modeli: workshop_models.py.
"""
import base64
import bisect
import collections
import io
import json
import math

import numpy as np
from PIL import Image

DIRS = ('north', 'south', 'east', 'west', 'up', 'down')


def rot(e):
    """Macierz obrotu (stopnie x, y, z) w kolejnosci ZYX: jak w Blockbench i w modelach Minecrafta 26."""
    x, y, z = (math.radians(v) for v in e)
    cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
    return (np.array([[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]]) @ np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]])
            @ np.array([[1, 0, 0], [0, cx, -sx], [0, sx, cx]]))


def euler(m):
    y = math.asin(max(-1., min(1., -m[2, 0])))
    if abs(m[2, 0]) < 0.99999:
        x, z = math.atan2(m[2, 1], m[2, 2]), math.atan2(m[1, 0], m[0, 0])
    else:
        x, z = math.atan2(-m[1, 2], m[1, 1]), 0.
    return np.degrees([x, y, z])


class Bone:
    def __init__(self, name, parent, origin, rotation):
        self.name, self.parent = name, parent
        self.origin, self.rotation = np.array(origin, float), np.array(rotation, float)
        self.cubes = []


class Cube:
    def __init__(self, a, b, origin=(0, 0, 0), r=None, faces=None, glow=False, name=''):
        self.a, self.b, self.o = np.array(a, float), np.array(b, float), np.array(origin, float)
        self.r = np.eye(3) if r is None else r
        self.faces, self.glow, self.name = faces or {}, glow, name

    def moved(self, m, t):
        """Kostka po przeksztalceniu p -> m p + t."""
        o = m @ self.o + t
        return Cube(self.a - self.o + o, self.b - self.o + o, o, m @ self.r, self.faces, self.glow, self.name)

    def corners(self):
        p = np.array([[(self.a, self.b)[i >> k & 1][k] for k in range(3)] for i in range(8)])
        return (p - self.o) @ self.r.T + self.o


class Source:
    def __init__(self, path, mesh_box=None):
        d = json.load(open(path, encoding='utf-8'))
        self.d = d
        self.res = d['resolution']
        self.textures = [Image.open(io.BytesIO(base64.b64decode(t['source'].split(',')[1]))).convert('RGBA') for t in d['textures']]
        self.uvsize = [(t.get('uv_width') or self.res['width'], t.get('uv_height') or self.res['height']) for t in d['textures']]
        self.emissive = [t.get('render_mode') == 'emissive' for t in d['textures']]
        el = {e['uuid']: e for e in d['elements']}
        groups = {g['uuid']: g for g in d.get('groups', [])}
        self.bones, self.uuid = collections.OrderedDict(), {}

        def walk(node, parent):
            g = {**groups.get(node['uuid'], {}), **node}
            b = Bone(g['name'], parent, g.get('origin', [0, 0, 0]), g.get('rotation', [0, 0, 0]))
            assert b.name not in self.bones, b.name
            self.bones[b.name], self.uuid[node['uuid']] = b, b.name
            for c in node['children']:
                if isinstance(c, str):
                    if c in el:
                        b.cubes += self.element(el[c], mesh_box)
                else:
                    walk(c, b.name)
        for node in d['outliner']:
            walk(node, None)
        # znak obrotu i przesuniecia w klatkach (patrz signs w opisie modelu)
        self.anims = {a['name']: a for a in d.get('animations', [])}

    def reparent(self, child, parent):
        """Przenosi kosc (z potomkami) pod inna kosc bez rotacji spoczynkowej wzgledem starego rodzica."""
        self.bones[child].parent = parent
        moved = [child]
        for n, b in self.bones.items():
            if b.parent in moved and n not in moved:
                moved.append(n)
        for n in moved:
            self.bones.move_to_end(n)

    def element(self, e, mesh_box):
        if e.get('type') == 'mesh':
            return mesh_box(self, e) if mesh_box else []
        a, b = np.array(e['from'], float), np.array(e['to'], float)
        a, b = np.minimum(a, b) - e.get('inflate', 0), np.maximum(a, b) + e.get('inflate', 0)
        faces, glow = {}, False
        for n, f in e['faces'].items():
            t = f.get('texture')
            if t is None:
                continue
            uv = np.array(f['uv'], float) / np.array(self.uvsize[t] * 2)
            if abs(uv[2] - uv[0]) < 1e-6 or abs(uv[3] - uv[1]) < 1e-6:
                continue
            faces[n] = (t, uv, int(f.get('rotation', 0)) % 360)
            glow |= self.emissive[t]
        return [Cube(a, b, e.get('origin', [0, 0, 0]), rot(e.get('rotation', [0, 0, 0])), faces, glow, e['name'])] if faces else []


def sample_track(keys, t):
    """Wartosc kanalu (lista {time, interp, v}) w chwili t."""
    if t <= keys[0]['time'] or len(keys) == 1:
        return keys[0]['v']
    if t >= keys[-1]['time']:
        return keys[-1]['v']
    i = max(k for k in range(len(keys) - 1) if keys[k]['time'] <= t)
    a, b = keys[i], keys[i + 1]
    s = (t - a['time']) / max(1e-6, b['time'] - a['time'])
    if a['interp'] == 'step':
        return a['v']
    if 'catmullrom' in (a['interp'], b['interp']):
        p0 = keys[i - 1]['v'] if i else a['v']
        p3 = keys[i + 2]['v'] if i + 2 < len(keys) else b['v']
        m0, m1 = (b['v'] - p0) * .5, (p3 - a['v']) * .5
        return (2 * a['v'] - 2 * b['v'] + m0 + m1) * s ** 3 + (-3 * a['v'] + 3 * b['v'] - 2 * m0 - m1) * s * s + m0 * s + a['v']
    return a['v'] + (b['v'] - a['v']) * s


def simplify(pts, eps):
    """Ramer-Douglas-Peucker po czasie: zostaja klatki, bez ktorych ruch odbiega o wiecej niz eps."""
    if len(pts) < 3:
        return pts
    (t0, v0), (t1, v1) = pts[0], pts[-1]
    best, bi = eps, -1
    for i in range(1, len(pts) - 1):
        t, v = pts[i]
        e = np.abs(v - (v0 + (v1 - v0) * (t - t0) / (t1 - t0))).max()
        if e > best:
            best, bi = e, i
    if bi < 0:
        return [pts[0], pts[-1]]
    return simplify(pts[:bi + 1], eps)[:-1] + simplify(pts[bi:], eps)


def channel(fn, length, eps, step=0.05):
    n = max(1, round(length / step))
    pts = simplify([(length * i / n, np.asarray(fn(length * i / n), float)) for i in range(n + 1)], eps)
    if len(pts) == 2 and np.abs(pts[0][1] - pts[1][1]).max() <= eps:
        pts = pts[:1]
    return [{'t': round(t, 3), 'v': [round(float(x), 3) + 0. for x in v]} for t, v in pts]


NEUTRAL = {'rotation': 0., 'position': 0., 'scale': 1.}
EPS = {'rotation': .5, 'position': .03, 'scale': .012}


class Build:
    """Model wynikowy w jednostkach pluginu (px)."""

    def __init__(self, src, name, scale, keep, shift=(0, 0, 0), signs=(1, 1)):
        self.src, self.name, self.s, self.signs = src, name, scale, signs
        self.shift = np.array(shift, float)
        self.parts, self.anims, self.armor, self.extra = collections.OrderedDict(), [], [], {}
        self.owner = {}  # kosc zrodlowa -> czesc
        self.fx = {}  # czesci-efekty niewidoczne poza swoimi animacjami -> powiekszenie zapisane w geometrii
        for b in src.bones.values():
            m, t, a, chain = np.eye(3), np.zeros(3), b, []
            while a is not None and a.name not in keep:
                chain.append(a)
                a = src.bones.get(a.parent)
            if a is b:
                chain, a = [], src.bones.get(b.parent)
                while a is not None and a.name not in keep:
                    chain.append(a)
                    a = src.bones.get(a.parent)
                for c in chain:
                    r = rot(c.rotation)
                    m, t = r @ m, r @ (t - c.origin) + c.origin
                new, role = keep[b.name][:2]
                pivot = m @ b.origin + t
                self.parts[new] = p = {'name': new, 'parent': self.owner.get(a.name) if a is not None else None, 'role': role,
                                       'pivot': pivot * scale + self.shift, 'rotation': euler(m @ rot(b.rotation)), 'cubes': []}
                self.owner[b.name] = new
                off = pivot - b.origin
                for c in b.cubes:
                    self.put(p, c.moved(np.eye(3), off))
            else:
                assert a is not None, 'brak zachowanej kosci nad ' + b.name
                for c in chain:
                    r = rot(c.rotation)
                    m, t = r @ m, r @ (t - c.origin) + c.origin
                p = self.parts[self.owner[a.name]]
                off = p['pivot'] / scale - self.shift / scale - a.origin
                self.owner[b.name] = None if chain else self.owner[a.name]
                for c in b.cubes:
                    self.put(p, c.moved(m, t + off))

    def put(self, part, c):
        q = Cube(c.a * self.s + self.shift, c.b * self.s + self.shift, c.o * self.s + self.shift, c.r, c.faces, c.glow, c.name)
        part['cubes'].append(q)

    def part(self, name, parent, role, pivot, rotation=(0, 0, 0)):
        self.parts[name] = {'name': name, 'parent': parent, 'role': role, 'pivot': np.array(pivot, float),
                            'rotation': np.array(rotation, float), 'cubes': []}
        return self.parts[name]

    def anim(self, src_name, name, warp=1., loop=None, override=True, skip=(), only=None, gain=None):
        """Animacja z pliku zrodlowego.

        warp: przyspieszenie (liczba) albo pary (czas nowy, czas w pliku), np. szybszy zamach i wolniejszy powrot;
        gain: mnoznik ruchu wybranych czesci.
        """
        a = self.src.anims[src_name]
        if not isinstance(warp, (list, tuple)):
            warp = [(0., 0.), (a['length'] / warp, a['length'])]
        wt, ws = zip(*warp)
        length = wt[-1]
        out = {'name': name, 'loop': loop or a['loop'], 'length': round(length, 3)}
        if override:
            out['override'] = True
        bones = []
        for uid, an in a['animators'].items():
            bone = self.src.uuid.get(uid) or an.get('name')
            part = next((n for b, n in self.owner.items() if b == bone and n and n in self.parts), None)
            if part is None or part != self.kept(bone) or part in skip or (only and part not in only):
                continue
            track = {'part': part}
            for ch in ('rotation', 'position', 'scale'):
                keys = []
                for k in sorted((k for k in an.get('keyframes', []) if k['channel'] == ch), key=lambda k: k['time']):
                    p = k['data_points'][0]
                    v = np.array([float(p.get(x) or 0) if str(p.get(x, '')).strip() != '' else NEUTRAL[ch] for x in 'xyz'])
                    keys.append({'time': k['time'], 'interp': k['interpolation'], 'v': v})
                if not keys:
                    continue
                f = 1.
                if ch == 'rotation':
                    f = np.array([self.signs[0], self.signs[0], 1.])
                elif ch == 'position':
                    f = np.array([self.signs[1], 1., 1.]) * self.s
                k = (gain or {}).get(part, 1.)
                n = NEUTRAL[ch]
                r = 1. / self.fx[part] if ch == 'scale' and part in self.fx else 1.
                c = channel(lambda t: ((sample_track(keys, np.interp(t, wt, ws)) - n) * k + n) * f * r, length, EPS[ch])
                if part in self.fx and ch == 'scale' and max(abs(v) for k_ in c for v in k_['v']) < .001:
                    continue  # efekt i tak jest ukryty
                if len(c) == 1 and np.abs(np.array(c[0]['v']) - NEUTRAL[ch]).max() < EPS[ch] and part not in self.fx:
                    continue
                track[ch] = c
            if len(track) > 1:
                bones.append(track)
        out['bones'] = bones
        self.anims.append(out)
        return out

    def kept(self, bone):
        return self.owner.get(bone) if bone in self.src.bones and self.is_part(bone) else None

    def is_part(self, bone):
        return bone in self._keep

    def make(self, name, length, tracks, loop='once', override=True):
        """Wlasna animacja: tracks = {czesc: {kanal: funkcja(t) -> (x, y, z)}}.

        Konwencja naturalna (jak obrot kostek): +X unosi konczyne do przodu i odchyla tulow do tylu, +Z odwodzi prawa reke
        w bok, +Y skreca w lewo; przesuniecia w pikselach modelu. W pliku osie sa odwrocone jak w Blockbench 4.
        """
        bones = []
        for part, chs in tracks.items():
            assert part in self.parts, part
            track = {'part': part}
            for ch, fn in chs.items():
                f = np.array({'rotation': (-1, -1, 1), 'position': (-1, 1, 1), 'scale': (1, 1, 1)}[ch], float)
                c = channel(lambda t: np.asarray(fn(t), float) * f, length, EPS[ch] * .6)
                if len(c) > 1 or part in self.fx or np.abs(np.array(c[0]['v']) - NEUTRAL[ch]).max() > EPS[ch]:
                    track[ch] = c
            if len(track) > 1:
                bones.append(track)
        a = {'name': name, 'loop': loop, 'length': length, 'bones': bones}
        if override:
            a['override'] = True
        self.anims.append(a)
        return a

    def poses(self, name, keys, loop='once', override=True, add=None):
        """Animacja z poz: keys = [(czas, {'czesc': obrot, 'czesc@': przesuniecie, 'czesc*': skala})].

        Brak wpisu = pozycja spoczynkowa. Przejscia sa wygladzone; czas ujemny w kluczu = szybkie uderzenie (przyspiesza do konca).
        add = {'czesc': funkcja(t)} dodawana do pozy (np. drzenie).
        """
        ids = list(dict.fromkeys([i for _, p in keys for i in p] + list(add or {})))
        tracks = {}
        times = [abs(t) for t, _ in keys]
        for i in ids:
            ch = {'@': 'position', '*': 'scale'}.get(i[-1], 'rotation')
            n = NEUTRAL[ch]
            vals = [np.asarray(p.get(i, (n, n, n)), float) for _, p in keys]

            def fn(t, vals=vals, extra=(add or {}).get(i)):
                k = min(max(bisect.bisect_right(times, t) - 1, 0), len(times) - 2)
                s = min(1., max(0., (t - times[k]) / (times[k + 1] - times[k])))
                s = s ** 2.2 if keys[k + 1][0] < 0 else (1 - math.cos(math.pi * s)) / 2
                v = vals[k] + (vals[k + 1] - vals[k]) * s
                return v if extra is None else v + extra(t)
            tracks.setdefault(i.rstrip('@*'), {})[ch] = fn
        return self.make(name, times[-1], tracks, loop, override)

    # ---------------------------------------------------------- uklad swiata

    def local(self, part, rotation=(0, 0, 0), position=(0, 0, 0), scale=(1, 1, 1)):
        p = self.parts[part]
        m = rot(p['rotation'] + np.asarray(rotation, float)) @ np.diag(np.asarray(scale, float))
        return m, p['pivot'] + np.asarray(position, float) - m @ p['pivot']

    def world(self, anim=None, t=0.):
        """Polozenie czesci: {czesc: (macierz, przesuniecie)} w chwili t animacji (slownik z anims) albo w spoczynku."""
        chans = {b['part']: b for b in anim['bones']} if anim else {}
        out = {}
        for n, p in self.parts.items():
            v = {'rotation': np.zeros(3), 'position': np.zeros(3), 'scale': np.ones(3)}
            for ch in v:
                if ch in chans.get(n, {}):
                    v[ch] = sample_track([{'time': k['t'], 'interp': 'linear', 'v': np.array(k['v'])} for k in chans[n][ch]], t)
            m, q = self.local(n, v['rotation'] * [-1, -1, 1], v['position'] * [-1, 1, 1], v['scale'])
            if p['parent']:
                pm, pq = out[p['parent']]
                m, q = pm @ m, pm @ q + pq
            out[n] = (m, q)
        return out

    def rig_world(self, name, length, fn, loop='once'):
        """Animacja z polozen w swiecie: fn(t) -> {czesc: (macierz obrotu, przesuniecie)}; pozostale czesci w spoczynku."""
        n = max(1, round(length / .05))
        data = {}
        for i in range(n + 1):
            w = fn(length * i / n)
            full = {}
            for name_, p in self.parts.items():
                pm, pq = full[p['parent']] if p['parent'] else (np.eye(3), np.zeros(3))
                if name_ in w:
                    full[name_] = w[name_]
                    m = pm.T @ w[name_][0]
                    q = pm.T @ (w[name_][1] - pq)
                    r = euler(m) - p['rotation']
                    data.setdefault(name_, []).append((r, q - p['pivot'] + m @ p['pivot']))
                else:
                    m, q = self.local(name_)
                    full[name_] = (pm @ m, pm @ q + pq)
        tracks = {}
        for k, v in data.items():
            r = np.degrees(np.unwrap(np.radians([x[0] for x in v]), axis=0))
            q = np.array([x[1] for x in v])
            at = lambda arr: (lambda t: np.array([np.interp(t / length * n, range(n + 1), arr[:, c]) for c in range(3)]))
            tracks[k] = {'rotation': at(r), 'position': at(q)}
        return self.make(name, length, tracks, loop)

    def lowest(self, anim, t, parts=None):
        w = self.world(anim, t)
        lo = [min((c.corners() @ w[n][0].T + w[n][1])[:, 1].min() for c in p['cubes'])
              for n, p in self.parts.items() if p['cubes'] and n not in self.fx and (parts is None or n in parts)]
        return min(lo)

    def ground(self, anim, root, parts=None, only_up=False):
        """Koryguje wysokosc czesci root tak, zeby najnizszy punkt modelu stale dotykal ziemi."""
        n = max(1, round(anim['length'] / .05))
        dy = [-self.lowest(anim, anim['length'] * i / n, parts) for i in range(n + 1)]
        if only_up:
            dy = [max(0., d) for d in dy]
        b = next((b for b in anim['bones'] if b['part'] == root), None)
        if b is None:
            b = {'part': root}
            anim['bones'].insert(0, b)
        old = [{'time': k['t'], 'interp': 'linear', 'v': np.array(k['v'])} for k in b.get('position', [{'t': 0, 'v': [0, 0, 0]}])]
        b['position'] = channel(lambda t: sample_track(old, t) + [0, np.interp(t / anim['length'] * n, range(n + 1), dy), 0], anim['length'], .04)

    def crouch(self, legs, depth, forward=0., back=False):
        """Ugiecie nog (udo, podudzie, stopa) tak, zeby stopy zostaly w miejscu, gdy biodra schodza o depth px.

        back: staw zgina sie do tylu (lokcie podpierajacych sie rak)."""
        out = {}
        for up, low, foot in legs:
            h, k, a = (self.parts[n]['pivot'][1:] for n in (up, low, foot))
            h2 = h + [-depth, -forward]
            l1, l2, d = np.linalg.norm(k - h), np.linalg.norm(a - k), np.linalg.norm(a - h2)
            d = min(d, (l1 + l2) * .999)
            base = math.atan2(a[1] - h2[1], a[0] - h2[0])
            bend = math.acos(max(-1., min(1., (l1 * l1 + d * d - l2 * l2) / (2 * l1 * d))))
            ang = lambda v: math.atan2(v[1], v[0])
            wrap = lambda x: (x + math.pi) % (2 * math.pi) - math.pi
            k2 = min((h2 + l1 * np.array([math.cos(base + s * bend), math.sin(base + s * bend)]) for s in (1, -1)), key=lambda q: -q[1] if back else q[1])
            r1 = wrap(ang(k2 - h2) - ang(k - h))
            r2 = wrap(ang(a - k2) - ang(a - k))
            out[up], out[low], out[foot] = [(math.degrees(v), 0, 0) for v in (r1, wrap(r2 - r1), -r2)]
        return out

    def added(self, name, base, pose, gain=1., skip=()):
        """Nowa animacja = gotowa animacja * gain + stala poza (np. chod w przykucnieciu)."""
        src = next(a for a in self.anims if a['name'] == base)
        tr = {}
        sg = {'rotation': np.array([-1, -1, 1.]), 'position': np.array([-1, 1, 1.]), 'scale': np.ones(3)}
        for b in src['bones']:
            for ch in ('rotation', 'position', 'scale'):
                if ch in b and b['part'] not in skip:
                    ks = [{'time': k['t'], 'interp': 'linear', 'v': np.array(k['v']) * sg[ch]} for k in b[ch]]
                    tr.setdefault(b['part'], {})[ch] = lambda t, ks=ks, n=NEUTRAL[ch]: (sample_track(ks, t) - n) * gain + n
        for i, v in pose.items():
            ch = {'@': 'position', '*': 'scale'}.get(i[-1], 'rotation')
            d = tr.setdefault(i.rstrip('@*'), {})
            old = d.get(ch)
            d[ch] = (lambda t, v=v: np.asarray(v, float)) if old is None else (lambda t, v=v, old=old: old(t) + v)
        return self.make(name, src['length'], tr, src['loop'])

    # ---------------------------------------------------------------- zbroja, chwyty, efekty

    def wrap(self, piece, part, lo=0., hi=1., grow=1., size=.3, only=None, pad=(0, 0, 0, 0, 0, 0)):
        """Element zbroi wokol duzych kostek czesci, w pasie wysokosci lo..hi (0 = dol, 1 = gora czesci).

        size: pomijane sa kostki mniejsze niz ten ulamek najwiekszej; pad: dodatkowe px (-x, -y, -z, +x, +y, +z)."""
        cubes = [c for c in self.parts[part]['cubes'] if only is None or only(c)]
        vol = [np.prod(np.maximum(c.b - c.a, .05)) for c in cubes]
        pts = np.concatenate([c.corners() for c, v in zip(cubes, vol) if v >= size * max(vol)])
        a, b = pts.min(0), pts.max(0)
        y0, y1 = a[1] + (b[1] - a[1]) * lo, a[1] + (b[1] - a[1]) * hi
        g = np.broadcast_to(np.asarray(grow, float), 3)
        a, b = np.array([a[0], y0, a[2]]) - g, np.array([b[0], y1, b[2]]) + g
        self.plate(piece, part, a - pad[:3], b + pad[3:])

    def grip(self, side, part, point):
        """Miejsce trzymania przedmiotu (px); w spoczynku przedmiot jest ustawiony jak w dloni gracza."""
        m = self.world()[part][0]
        self.part('item_' + side, part, 'item_' + side, point, euler(m.T))

    def effect(self, part, factor):
        """Czesc-efekt (np. fala uderzeniowa): powiekszona geometria, w grze niewidoczna, dopoki nie pokaze jej animacja."""
        p = self.parts[part]
        for i, c in enumerate(p['cubes']):
            f = lambda v: (v - p['pivot']) * factor + p['pivot']
            p['cubes'][i] = Cube(f(c.a), f(c.b), f(c.o), c.r, c.faces, True, c.name)
        self.fx[part] = factor

    def prop(self, name, parent, at, cubes):
        """Rekwizyt (np. prezent): zwykla czesc ukryta poza emotkami, ktore ustawiaja jej skale."""
        self.part(name, parent, 'static', at)['cubes'] = cubes
        self.fx[name] = 1.

    def follow(self, anim, prop, point, scale):
        """Dodaje do animacji ruch rekwizytu przyczepionego do korzenia: point(t, swiat) -> polozenie w px, scale(t) -> wielkosc."""
        p = self.parts[prop]
        n = round(anim['length'] / .05)
        pts = np.array([point(t, self.world(anim, t)) - p['pivot'] for t in np.linspace(0, anim['length'], n + 1)])
        at = lambda t: np.array([np.interp(t / anim['length'] * n, range(n + 1), pts[:, c]) for c in range(3)]) * [-1, 1, 1]
        anim['bones'].append({'part': prop, 'position': channel(at, anim['length'], .05), 'scale': channel(lambda t: np.ones(3) * scale(t), anim['length'], .02)})

    def hide_effects(self):
        self.anims.insert(0, {'name': 'efekty', 'loop': 'loop', 'length': 1.0, 'bones': [{'part': p, 'scale': [{'t': 0, 'v': [0, 0, 0]}]} for p in self.fx]})

    def plate(self, piece, part, a, b, rotation=None):
        """Element zbroi na czesci (granice w px)."""
        o = {'piece': piece, 'part': part, 'from': [round(float(v), 3) for v in np.minimum(a, b)], 'to': [round(float(v), 3) for v in np.maximum(a, b)]}
        if rotation is not None:
            o['rotation'] = [round(float(v), 2) for v in rotation]
        self.armor.append(o)

    def spec(self, sizes):
        r4 = lambda v: [round(float(x), 3) + 0. for x in v]
        parts = []
        for p in self.parts.values():
            cubes = []
            for c in p['cubes']:
                q = {'from': r4(c.a), 'to': r4(c.b)}
                e = euler(c.r)
                ax = [k for k in range(3) if abs(e[k]) > .01]
                if len(ax) == 1:
                    q['rotation'] = {'origin': r4(c.o), 'axis': 'xyz'[ax[0]], 'angle': round(float(e[ax[0]]), 3)}
                elif ax:
                    q['rotation'] = {'origin': r4(c.o), 'euler': r4(e)}
                if c.glow:
                    q['glow'] = True
                q['faces'] = {}
                for n in DIRS:
                    if n in c.faces:
                        t, uv, fr = c.faces[n]
                        w, h = sizes[t]
                        q['faces'][n] = {'tex': t, 'uv': r4(np.clip(uv, 0, 1) * [w, h, w, h])}
                        if fr:
                            q['faces'][n]['rotation'] = fr
                cubes.append(q)
            o = {'name': p['name']}
            if p['parent']:
                o['parent'] = p['parent']
            o.update(role=p['role'], pivot=r4(p['pivot']), rotation=r4(p['rotation']), cubes=cubes)
            parts.append(o)
        out = {'format': 1, 'name': self.name, 'scale': 1.0, **self.extra,
               'textures': [{'name': f'tex_{i}.png', 'width': w, 'height': h} for i, (w, h) in enumerate(sizes)], 'parts': parts}
        if self.armor:
            out['armor'] = self.armor
        out['animations'] = self.anims
        return out


def split_y(cube, cuts, overlap=0.):
    """Dzieli kostke w poprzek jej wlasnej osi Y; zwraca kawalki od gory."""
    out, ys = [], [cube.b[1], *cuts, cube.a[1]]
    h = cube.b[1] - cube.a[1]
    for i in range(len(ys) - 1):
        y1, y0 = ys[i], ys[i + 1] - (overlap if i < len(ys) - 2 else 0)
        c = Cube([cube.a[0], y0, cube.a[2]], [cube.b[0], y1, cube.b[2]], cube.o, cube.r, {}, cube.glow, cube.name)
        for n, (t, uv, fr) in cube.faces.items():
            if n == 'up' and i or n == 'down' and i < len(ys) - 2:
                continue
            uv = uv.copy()
            if n not in ('up', 'down'):
                assert fr == 0
                uv[1], uv[3] = (cube.faces[n][1][1] + (cube.faces[n][1][3] - cube.faces[n][1][1]) * (cube.b[1] - y) / h for y in (y1, y0))
            c.faces[n] = (t, uv, fr)
        out.append(c)
    return out


def box(a, b, tex, uvs, glow=False):
    """Prosta kostka; uvs = {sciana lub '*': (u1, v1, u2, v2)} jako ulamki tekstury."""
    return Cube(a, b, (np.asarray(a, float) + b) / 2, None, {n: (tex, np.array(uvs.get(n, uvs.get('*')), float), 0) for n in DIRS}, glow)


def build(src, name, scale, keep, **kw):
    b = Build.__new__(Build)
    b._keep = keep
    b.__init__(src, name, scale, keep, **kw)
    return b


# ------------------------------------------------------------------ siatki

def mesh_boxes(src, e):
    """Siatka z pierscieni po 8 wierzcholkow (glaz, kolec, krysztal) jako jedna lub kilka obroconych kostek."""
    v = np.array(list(e['vertices'].values()), float) @ rot(e.get('rotation', [0, 0, 0])).T + np.array(e['origin'], float)
    rings = [v[i:i + 8] for i in range(0, len(v) // 8 * 8, 8)]
    ends = [(r.mean(0), r) for r in rings]
    if len(v) % 8:
        ends.append((v[-1], None))
    tex = collections.Counter(f.get('texture', 0) for f in e['faces'].values()).most_common(1)[0][0]
    uv = np.concatenate([np.array(list(f['uv'].values()), float) for f in e['faces'].values()]) / src.uvsize[tex]
    lo = np.clip(uv.min(0), 0, 1)
    r0 = max(rings, key=lambda r: np.linalg.norm(np.ptp(r, 0)))
    axis = ends[-1][0] - ends[0][0]
    long = np.linalg.norm(axis)
    if long < 1e-6:
        return []
    axis /= long
    u = r0[2] - r0[1]
    u = u - axis * (u @ axis)
    u /= np.linalg.norm(u)
    w = np.cross(u, axis)
    m = np.stack([u, axis, w], 1)
    if np.linalg.det(m) < 0:
        m[:, 2] = -m[:, 2]

    def half(r):
        q = (r - r.mean(0)) @ m
        return np.array([np.abs(q[:, 0]).max(), np.abs(q[:, 2]).max()])
    size = [half(r) if r is not None else np.zeros(2) for _, r in ends]
    segs = []  # (srodek dolu, srodek gory, polowy boku)
    if len(ends) == 2 and size[1].max() < size[0].max() * .45:  # kolec lub krysztal: schodkowo do czubka
        n = 3 if long > 12 else 2
        for i in range(n):
            a, b, mid = i / n, (i + 1) / n, (i + .42) / n
            c0, c1 = ends[0][0], ends[1][0]
            segs.append((c0 + (c1 - c0) * a, c0 + (c1 - c0) * b, size[0] * (1 - mid) + size[1] * mid))
    elif len(rings) >= 3 and max(size[1].max() * 2, long) > 24:  # duza bryla: osobno kazdy pas
        hs = [np.sqrt(np.maximum(size[i] * size[i + 1], 1e-9)) * .97 for i in range(len(ends) - 1)]
        for i, h in enumerate(hs):
            segs.append((ends[i][0], ends[i + 1][0], h))
    else:
        segs.append((ends[0][0], ends[-1][0], np.max(size, 0) * (.93 if len(ends) > 2 else .9)))
    out = []
    for k, (p, q, h) in enumerate(segs):
        c = (p + q) / 2
        d = q - p
        ln = np.linalg.norm(d)
        # os kazdego pasa moze byc lekko pochylona wzgledem calosci
        a1 = d / ln if ln > 1e-6 else axis
        u1 = u - a1 * (u @ a1)
        u1 /= np.linalg.norm(u1)
        mm = np.stack([u1, a1, np.cross(u1, a1)], 1)
        hh = np.array([h[0], ln / 2 * (1.04 if len(segs) > 1 else 1), h[1]])
        T = 1 / src.uvsize[tex][0]
        faces = {}
        for n, (x, y) in {'north': (0, 1), 'south': (0, 1), 'east': (2, 1), 'west': (2, 1), 'up': (0, 2), 'down': (0, 2)}.items():
            sz = np.minimum(np.array([hh[x], hh[y]]) * 2 * T, 1.)
            sz = np.maximum(sz, 1 / 32)
            o = np.minimum(lo + [(.13 * DIRS.index(n) + .31 * k) % 1 * .5, (.29 * DIRS.index(n)) % 1 * .4], 1 - sz)
            o = np.floor(o * 32) / 32
            faces[n] = (tex, np.array([*o, *(np.minimum(o + sz, 1))]), 0)
        out.append(Cube(c - hh, c + hh, c, mm, faces, src.emissive[tex], e['name']))
    return out
