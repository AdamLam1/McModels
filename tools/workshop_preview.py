"""Podglad modelu pluginu bez uruchamiania gry: python3 workshop_preview.py <id|model.json> <plik.png> [anim:t ...]"""
import json
import os
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from workshop import rot, sample_track

FR = {'north': ((1, 1, 0), (-1, 0, 0), (0, 0, -1)), 'south': ((0, 1, 1), (1, 0, 0), (0, 0, 1)), 'west': ((0, 1, 0), (0, 0, 1), (-1, 0, 0)),
      'east': ((1, 1, 1), (0, 0, -1), (1, 0, 0)), 'up': ((0, 1, 0), (1, 0, 0), (0, 1, 0)), 'down': ((0, 0, 1), (1, 0, 0), (0, -1, 0))}


def pose(spec, layers):
    P = {p['name']: (np.zeros(3), np.zeros(3), np.ones(3)) for p in spec['parts']}
    for name, t in layers:
        a = next(a for a in spec['animations'] if a['name'].split('.')[-1] == name)
        if a['loop'] == 'loop':
            t %= a['length']
        for b in a['bones']:
            r, p, s = P[b['part']]
            if a.get('override'):
                r[:], p[:], s[:] = 0, 0, 1
            for ch, arr in (('rotation', r), ('position', p), ('scale', s)):
                if ch not in b or any(isinstance(x, str) for k in b[ch] for x in k['v']):
                    continue
                v = sample_track([{'time': k['t'], 'interp': k.get('i', 'linear'), 'v': np.array(k['v'], float)} for k in b[ch]], t)
                if ch == 'scale':
                    arr *= v
                else:
                    arr += v * ([-1, -1, 1] if ch == 'rotation' else [-1, 1, 1])
    return P


def mats(spec, P):
    by, M = {p['name']: p for p in spec['parts']}, {}

    def g(n):
        if n not in M:
            p = by[n]
            m, t = g(p['parent']) if p.get('parent') else (np.eye(3), np.zeros(3))
            r, q, s = P[n]
            pv = np.array(p['pivot'])
            l = rot(np.array(p['rotation']) + r) @ np.diag(s)
            M[n] = (m @ l, m @ (pv + q - l @ pv) + t)
        return M[n]
    for n in by:
        g(n)
    return M


def render(spec, tex, layers=(), yaw=-30, pitch=12, size=(400, 400), ppx=7., center=None, armor=False, night=False, bg=(58, 64, 82)):
    W, H = size
    M = mats(spec, pose(spec, layers))
    y, p = np.radians(yaw), np.radians(pitch)
    fwd = np.array([np.sin(y) * np.cos(p), -np.sin(p), np.cos(y) * np.cos(p)])
    r = np.cross(fwd, [0, 1, 0])
    r /= np.linalg.norm(r)
    u = np.cross(r, fwd)
    c = np.array(center if center is not None else (0, 20, 0), float)
    img, zb = np.zeros((H, W, 3)) + bg, np.full((H, W), 1e9)
    T = [np.asarray(t).astype(float) for t in tex]
    items = [(M[p['name']], q, p.get('glow') or q.get('glow')) for p in spec['parts'] for q in p['cubes']]
    if armor:
        col = {'helmet': (120, 230, 225), 'chest': (70, 200, 190), 'arm_right': (100, 180, 230), 'arm_left': (100, 180, 230), 'waist': (40, 140, 140),
               'leg_right': (60, 160, 170), 'leg_left': (60, 160, 170), 'boot_right': (150, 240, 200), 'boot_left': (150, 240, 200)}
        for a in spec.get('armor', []):
            o = ((np.array(a['from']) + a['to']) / 2).tolist()
            items.append((M[a['part']], {'from': a['from'], 'to': a['to'], 'rotation': {'origin': o, 'euler': a.get('rotation', [0, 0, 0])}, 'flat': col[a['piece']],
                                         'faces': {n: None for n in FR if n != 'down' and not (a['piece'] == 'helmet' and n == 'north')}}, False))
    for (m, t), q, glow in items:
        a, b = np.array(q['from'], float), np.array(q['to'], float)
        if q.get('rotation'):
            qr = q['rotation']
            e = qr.get('euler') or [qr['angle'] if 'xyz'[k] == qr['axis'] else 0 for k in range(3)]
            o = np.array(qr['origin'], float)
            rr = rot(e)
            m, t = m @ rr, m @ (o - rr @ o) + t
        for n, f in q['faces'].items():
            c0, ua, nn = FR[n]
            o = np.where(np.array(c0) > 0, b, a)
            U = np.array(ua) * (b - a)
            va = np.cross(ua, nn) if n not in ('up', 'down') else np.array([0, 0, 1 if n == 'up' else -1])
            V = (np.array([0, -1, 0]) if n not in ('up', 'down') else va) * (b - a)
            N = m @ np.array(nn, float)
            if np.linalg.norm(N) < 1e-3:
                continue
            N /= np.linalg.norm(N)
            if N @ fwd >= -1e-6:
                continue
            o, U, V = m @ o + t - c, m @ U, m @ V
            A = np.array([[U @ r, V @ r], [-(U @ u), -(V @ u)]]) * ppx
            if abs(np.linalg.det(A)) < 1e-9:
                continue
            q0 = np.array([W / 2 + (o @ r) * ppx, H / 2 - (o @ u) * ppx])
            cs = np.array([q0, q0 + A[:, 0], q0 + A[:, 1], q0 + A.sum(1)])
            x0, y0 = np.maximum(np.floor(cs.min(0)).astype(int), 0)
            x1, y1 = np.minimum(np.ceil(cs.max(0)).astype(int) + 1, [W, H])
            if x1 <= x0 or y1 <= y0:
                continue
            X, Y = np.meshgrid(np.arange(x0, x1) + .5, np.arange(y0, y1) + .5)
            I = np.linalg.inv(A)
            s, d = I[0, 0] * (X - q0[0]) + I[0, 1] * (Y - q0[1]), I[1, 0] * (X - q0[0]) + I[1, 1] * (Y - q0[1])
            ok = (s >= 0) & (s < 1) & (d >= 0) & (d < 1)
            z = o @ fwd + s * (U @ fwd) + d * (V @ fwd)
            li = 1. if glow else .6 * N[0] ** 2 + .8 * N[2] ** 2 + (1. if N[1] > 0 else .5) * N[1] ** 2
            if night and not glow:
                li *= .25
            zz = zb[y0:y1, x0:x1]
            ok &= z < zz - 1e-6
            if f is None:
                C = np.broadcast_to(np.array(q['flat'], float), ok.shape + (3,))
            else:
                k = f.get('rotation', 0) // 90
                for _ in range(k):
                    s, d = d, 1 - s
                tx = T[f['tex']]
                u0, v0, u1, v1 = f['uv']
                C = tx[np.clip(np.floor(v0 + d * (v1 - v0)).astype(int), 0, tx.shape[0] - 1), np.clip(np.floor(u0 + s * (u1 - u0)).astype(int), 0, tx.shape[1] - 1)]
                ok &= C[..., 3] >= 26
            zz[ok] = z[ok]
            img[y0:y1, x0:x1][ok] = C[ok][:, :3] * li
    return Image.fromarray(img.clip(0, 255).astype('uint8'))


def load(mid):
    root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../src/main/resources/builtin/models', mid)
    spec = json.load(open(root + '/model.json'))
    return spec, [Image.open(f'{root}/tex_{i}.png').convert('RGBA') for i in range(len(spec['textures']))]


def sheet(tiles, cols, out):
    w, h = tiles[0].size
    s = Image.new('RGB', (cols * w, -(-len(tiles) // cols) * h))
    for i, t in enumerate(tiles):
        s.paste(t, (i % cols * w, i // cols * h))
    s.save(out)


if __name__ == '__main__':
    spec, tex = load(sys.argv[1])
    L = sys.argv[3:]
    sheet([render(spec, tex, [(x.split(':')[0], float(x.split(':')[1]))] if x != '-' else []) for x in L or ['-']], 5, sys.argv[2])
