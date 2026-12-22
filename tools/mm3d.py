# -*- coding: utf-8 -*-
"""Zestaw narzedzi do budowy wbudowanych modeli 3D McModels (model.json + tekstura).

- Model / part / box: kostki jak w Blockbench (Y w gore, przod modelu = -Z, prawa reka = +X).
- Mat: material malowany "w swiecie" - szum zalezy od pozycji teksela w modelu, wiec sasiednie
  kostki tego samego materialu lacza sie bez szwow; do tego gradient i fazowanie krawedzi.
- plate(): plyta z maski znakow (np. twarz z wglebionymi oczami) skladana z kostek.
- render(): szybki podglad modelu w Pythonie (rzut izometryczny, opcjonalnie poza z animacji).
"""
import json
import math
import os

from PIL import Image, ImageDraw

FACES = ("north", "south", "east", "west", "up", "down")
NORMALS = {"north": (0, 0, -1), "south": (0, 0, 1), "east": (1, 0, 0), "west": (-1, 0, 0), "up": (0, 1, 0), "down": (0, -1, 0)}


# ------------------------------------------------------------------ kolory

def C(c):
    """Kolor jako RGBA z hex ('a1b2c3'), RGB albo RGBA."""
    if isinstance(c, str):
        h = c.lstrip("#")
        a = int(h[6:8], 16) if len(h) == 8 else 255
        return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)
    if len(c) == 3:
        return (int(c[0]), int(c[1]), int(c[2]), 255)
    return tuple(int(v) for v in c)


def _cl(v):
    return max(0, min(255, int(round(v))))


def mix(a, b, t):
    a, b = C(a), C(b)
    return (_cl(a[0] + (b[0] - a[0]) * t), _cl(a[1] + (b[1] - a[1]) * t), _cl(a[2] + (b[2] - a[2]) * t), a[3])


def tone(c, k):
    """k > 0 rozjasnia (cieplo), k < 0 przyciemnia z chlodnym cieniem - ladniej niz zwykle odejmowanie."""
    c = C(c)
    if k >= 0:
        return mix(c, (255, 248, 228, c[3]), min(1.0, k))
    k = min(1.0, -k)
    dark = (c[0] * 0.22 + 10, c[1] * 0.22 + 8, c[2] * 0.30 + 26, c[3])
    return mix(c, dark, k)


def pal(*hexes):
    return [C(h) for h in hexes]


CLEAR = (0, 0, 0, 0)


# ------------------------------------------------------------------ szum

def ihash(*vals):
    h = 2166136261
    for v in vals:
        v = int(v) & 0xFFFFFFFF
        h ^= v
        h = (h * 16777619) & 0xFFFFFFFF
        h ^= h >> 13
        h = (h * 0x5BD1E995) & 0xFFFFFFFF
        h ^= h >> 15
    return h / 4294967296.0


def cell(p, n=None, seed=0):
    """Indeks teksela w swiecie (lekko w glab kostki, zeby krawedz nalezala do sciany)."""
    if n is None:
        n = (0, 0, 0)
    return (math.floor(p[0] - n[0] * 0.01), math.floor(p[1] - n[1] * 0.01), math.floor(p[2] - n[2] * 0.01))


class Mat:
    """Material: paleta z wagami + gradient w pionie + fazowanie + efekt dodatkowy.

    fx(p, n, face, c, r) -> kolor; p = srodek teksela w ukladzie modelu, n = normalna sciany, r = 0..1 losowe."""

    def __init__(self, palette, weights=None, seed=1, grad=None, bevel=(0.12, -0.16), fx=None, flat=False):
        self.pal = [C(c) for c in palette]
        self.w = weights or [1] * len(self.pal)
        tot = float(sum(self.w))
        acc, self.cum = 0.0, []
        for x in self.w:
            acc += x / tot
            self.cum.append(acc)
        self.seed = seed
        self.grad = grad  # (y_dol, y_gora, k_dol, k_gora)
        self.bevel = bevel
        self.fx = fx
        self.flat = flat

    def pick(self, r):
        for i, a in enumerate(self.cum):
            if r <= a:
                return self.pal[i]
        return self.pal[-1]

    def at(self, p, n, face):
        cx, cy, cz = cell(p, n)
        r = ihash(self.seed, cx, cy, cz, FACES.index(face) if n[1] != 0 else 0)
        c = self.pal[0] if self.flat else self.pick(r)
        if self.grad:
            y0, y1, k0, k1 = self.grad
            t = 0.0 if y1 == y0 else max(0.0, min(1.0, (p[1] - y0) / (y1 - y0)))
            c = tone(c, k0 + (k1 - k0) * t)
        if self.fx:
            c = self.fx(p, n, face, c, ihash(self.seed + 77, cx, cy, cz))
        return C(c)

    def but(self, **kw):
        """Kopia z innymi parametrami (np. inny seed albo bez fazowania)."""
        m = Mat(self.pal, self.w, self.seed, self.grad, self.bevel, self.fx, self.flat)
        for k, v in kw.items():
            setattr(m, k, v)
        return m


def solid(color, bevel=(0.10, -0.14), fx=None, grad=None):
    return Mat([color], bevel=bevel, fx=fx, grad=grad, flat=True)


# ------------------------------------------------------------------ geometria scian

def face_frame(face, f, t):
    """(poczatek, U, V) sciany zgodnie z domyslnym UV Minecrafta: tekstura nieodbita, widziana z zewnatrz."""
    w, h, d = t[0] - f[0], t[1] - f[1], t[2] - f[2]
    if face == "north":
        return (t[0], t[1], f[2]), (-w, 0, 0), (0, -h, 0)
    if face == "south":
        return (f[0], t[1], t[2]), (w, 0, 0), (0, -h, 0)
    if face == "east":
        return (t[0], t[1], t[2]), (0, 0, -d), (0, -h, 0)
    if face == "west":
        return (f[0], t[1], f[2]), (0, 0, d), (0, -h, 0)
    if face == "up":
        return (f[0], t[1], f[2]), (w, 0, 0), (0, 0, d)
    return (f[0], f[1], t[2]), (w, 0, 0), (0, 0, -d)


def tex_dims(face, f, t):
    w, h, d = (max(1, int(round(t[k] - f[k]))) for k in range(3))
    return {"north": (w, h), "south": (w, h), "east": (d, h), "west": (d, h), "up": (w, d), "down": (w, d)}[face]


class Face:
    """Malowanie po scianie: wspolrzedne lokalne (i, j) od lewego gornego rogu albo w ukladzie modelu."""

    def __init__(self, img, x, y, w, h, face, o, U, V):
        self.img, self.x, self.y, self.w, self.h = img, x, y, w, h
        self.face, self.o, self.U, self.V = face, o, U, V
        self.px_ = img.load()

    def center(self, i, j):
        a, b = (i + 0.5) / self.w, (j + 0.5) / self.h
        return tuple(self.o[k] + self.U[k] * a + self.V[k] * b for k in range(3))

    def get(self, i, j):
        return self.px_[self.x + i, self.y + j]

    def px(self, i, j, c):
        if i < 0:
            i += self.w
        if j < 0:
            j += self.h
        if 0 <= i < self.w and 0 <= j < self.h:
            self.px_[self.x + i, self.y + j] = C(c)

    def rect(self, i, j, w, h, c):
        for jj in range(j, j + h):
            for ii in range(i, i + w):
                self.px(ii, jj, c)

    def tone(self, i, j, w, h, k):
        for jj in range(max(0, j), min(self.h, j + h)):
            for ii in range(max(0, i), min(self.w, i + w)):
                self.px_[self.x + ii, self.y + jj] = tone(self.get(ii, jj), k)

    def where(self, fn, c):
        """Maluje teksele, ktorych srodek p (uklad modelu) spelnia fn(p). c: kolor albo fn(p, stary)."""
        for j in range(self.h):
            for i in range(self.w):
                p = self.center(i, j)
                if fn(p):
                    self.px_[self.x + i, self.y + j] = C(c(p, self.get(i, j)) if callable(c) else c)

    def wrect(self, a0, y0, a1, y1, c):
        """Prostokat we wspolrzednych modelu: a = x (north/south) albo z (east/west); dla up/down a = x, y = z."""
        if self.face in ("north", "south"):
            self.where(lambda p: a0 <= p[0] < a1 and y0 <= p[1] < y1, c)
        elif self.face in ("east", "west"):
            self.where(lambda p: a0 <= p[2] < a1 and y0 <= p[1] < y1, c)
        else:
            self.where(lambda p: a0 <= p[0] < a1 and y0 <= p[2] < y1, c)

    def wpx(self, a, y, c):
        self.wrect(a, y, a + 1, y + 1, c)

    def wtone(self, a0, y0, a1, y1, k):
        self.wrect(a0, y0, a1, y1, lambda p, old: tone(old, k))


# ------------------------------------------------------------------ model

def mx(frm, to):
    """Odbicie kostki wzgledem osi X (lewa strona z prawej)."""
    return (-to[0], frm[1], frm[2]), (-frm[0], to[1], to[2])


class Model:
    def __init__(self, mid, name, tw=256, th=256, scale=1.0):
        self.id, self.name, self.scale = mid, name, scale
        self.tw, self.th = tw, th
        self.img = Image.new("RGBA", (tw, th), CLEAR)
        self.sky = [0] * tw
        self.parts, self.anims, self.armor_fit = [], [], []
        self.cur = None
        self.ncubes = 0

    # --- czesci i kostki
    def part(self, name, role="static", parent=None, pivot=(0, 0, 0), rotation=(0, 0, 0), glow=False):
        self.cur = {"name": name, "role": role, "parent": parent,
                    "pivot": [float(v) for v in pivot], "rotation": [float(v) for v in rotation], "cubes": []}
        if glow:
            self.cur["glow"] = True
        self.parts.append(self.cur)
        return self

    def use(self, name):
        for p in self.parts:
            if p["name"] == name:
                self.cur = p
                return self
        raise KeyError(name)

    def armor(self, piece, part, frm, to):
        """Wlasne wymiary elementu zbroi (helmet, chest, arm_*, waist, leg_*, boot_*); bez tego dobiera je plugin."""
        self.armor_fit.append({"piece": piece, "part": part, "from": [float(v) for v in frm], "to": [float(v) for v in to]})
        return self

    def _alloc(self, w, h):
        best_x, best_y = 0, None
        pw, ph = w + 1, h + 1
        for x in range(0, self.tw - pw + 1):
            y = max(self.sky[x:x + pw])
            if best_y is None or y < best_y:
                best_x, best_y = x, y
        if best_y is None or best_y + ph > self.th:
            raise RuntimeError(f"Atlas pelny w modelu {self.id} ({self.tw}x{self.th})")
        for x in range(best_x, best_x + pw):
            self.sky[x] = best_y + ph
        return best_x, best_y

    def box(self, frm, to, mat, deco=None, faces=None, rot=None, bevel=None, skip=()):
        """Kostka. deco: {sciana|'all'|'sides': fn(Face)}; rot: (os, kat, origin) - kat co 22.5 w -45..45."""
        f = [float(min(a, b)) for a, b in zip(frm, to)]
        t = [float(max(a, b)) for a, b in zip(frm, to)]
        assert all(t[k] - f[k] > 0 for k in range(3)), (frm, to)
        sel = [fn for fn in (faces or FACES) if fn not in skip]
        bev = mat.bevel if bevel is None else bevel
        cube = {"from": f, "to": t, "faces": {}}
        for fn in sel:
            fw, fh = tex_dims(fn, f, t)
            x, y = self._alloc(fw, fh)
            o, U, V = face_frame(fn, f, t)
            F = Face(self.img, x, y, fw, fh, fn, o, U, V)
            n = NORMALS[fn]
            for j in range(fh):
                for i in range(fw):
                    F.px_[x + i, y + j] = mat.at(F.center(i, j), n, fn)
            if bev and fw >= 2 and fh >= 2:
                hi, lo = bev
                F.tone(0, 0, fw, 1, hi)
                F.tone(0, fh - 1, fw, 1, lo)
                if fw >= 3:
                    F.tone(0, 1, 1, fh - 2, hi * 0.4)
                    F.tone(fw - 1, 1, 1, fh - 2, lo * 0.6)
            if deco:
                for key in (fn, "all", "sides" if fn not in ("up", "down") else None):
                    if key and key in deco and deco[key]:
                        deco[key](F)
            cube["faces"][fn] = {"tex": 0, "uv": [x, y, x + fw, y + fh]}
        if rot:
            axis, angle, origin = rot
            cube["rotation"] = {"origin": [float(v) for v in origin], "axis": axis, "angle": float(angle)}
        self.cur["cubes"].append(cube)
        self.ncubes += 1
        return cube

    def rbox(self, frm, to, mat, r=1.0, deco=None, **kw):
        """Kostka z zaokraglonymi krawedziami (3 przenikajace sie bryly)."""
        f = [min(a, b) for a, b in zip(frm, to)]
        t = [max(a, b) for a, b in zip(frm, to)]
        self.box((f[0] + r, f[1], f[2] + r), (t[0] - r, t[1], t[2] - r), mat, deco, **kw)
        self.box((f[0], f[1] + r, f[2] + r), (t[0], t[1] - r, t[2] - r), mat, deco, **kw)
        self.box((f[0] + r, f[1] + r, f[2]), (t[0] - r, t[1] - r, t[2]), mat, deco, **kw)

    def ball(self, c, size, mat, r=None, deco=None, **kw):
        """Kanciasta kula: rdzen + trzy 'plusy' (jak kula w Blockbench z 4 kostek)."""
        sx, sy, sz = size if isinstance(size, (tuple, list)) else (size, size, size)
        r = r if r is not None else min(sx, sy, sz) * 0.22
        cx, cy, cz = c
        h = (sx / 2, sy / 2, sz / 2)
        self.box((cx - h[0], cy - h[1] + r, cz - h[2] + r), (cx + h[0], cy + h[1] - r, cz + h[2] - r), mat, deco, **kw)
        self.box((cx - h[0] + r, cy - h[1], cz - h[2] + r), (cx + h[0] - r, cy + h[1], cz + h[2] - r), mat, deco, **kw)
        self.box((cx - h[0] + r, cy - h[1] + r, cz - h[2]), (cx + h[0] - r, cy + h[1] - r, cz + h[2]), mat, deco, **kw)
        q = r * 0.5
        self.box((cx - h[0] + q, cy - h[1] + q, cz - h[2] + q), (cx + h[0] - q, cy + h[1] - q, cz + h[2] - q), mat, deco, **kw)

    def plate(self, xmin, ytop, z0, z1, rows, mats, px=1.0, **kw):
        """Plyta z maski widzianej od przodu (pierwszy znak = lewa strona patrzacego = +X modelu).
        mats: {znak: Mat}; '.' i ' ' = dziura. Sasiednie pola tego samego znaku lacza sie w prostokaty."""
        rows = [r for r in rows]
        H, W = len(rows), max(len(r) for r in rows)
        rows = [r.ljust(W, ".") for r in rows]
        used = [[False] * W for _ in range(H)]
        xmax = xmin + W * px
        for j in range(H):
            for i in range(W):
                ch = rows[j][i]
                if used[j][i] or ch in ". ":
                    continue
                i2 = i
                while i2 + 1 < W and rows[j][i2 + 1] == ch and not used[j][i2 + 1]:
                    i2 += 1
                j2 = j
                while j2 + 1 < H and all(rows[j2 + 1][k] == ch and not used[j2 + 1][k] for k in range(i, i2 + 1)):
                    j2 += 1
                for jj in range(j, j2 + 1):
                    for ii in range(i, i2 + 1):
                        used[jj][ii] = True
                x0, x1 = xmax - (i2 + 1) * px, xmax - i * px
                y1, y0 = ytop - j * px, ytop - (j2 + 1) * px
                self.box((x0, y0, z0), (x1, y1, z1), mats[ch], **kw)

    # --- animacje
    def anim(self, name, length, bones, loop="loop"):
        out = []
        for part, chans in bones.items():
            bo = {"part": part}
            for ch, keys in chans.items():
                arr = []
                for k in keys:
                    ko = {"t": float(k[0]), "v": [v if isinstance(v, str) else float(v) for v in k[1]]}
                    if len(k) > 2 and k[2] and k[2] != "linear":
                        ko["i"] = k[2]
                    arr.append(ko)
                bo[ch] = arr
            out.append(bo)
        self.anims.append({"name": name, "loop": loop, "length": float(length), "bones": out})

    # --- zapis
    def spec(self):
        s = {"format": 1, "name": self.name, "scale": self.scale,
             "textures": [{"name": "tex.png", "width": self.tw, "height": self.th}], "parts": self.parts}
        if self.armor_fit:
            s["armor"] = self.armor_fit
        if self.anims:
            s["animations"] = self.anims
        return s

    def save(self, out_root):
        assert len(self.parts) <= 64, f"{self.id}: za duzo czesci ({len(self.parts)})"
        assert self.ncubes <= 400, f"{self.id}: za duzo kostek ({self.ncubes})"
        d = os.path.join(out_root, "models", self.id)
        os.makedirs(d, exist_ok=True)
        with open(os.path.join(d, "model.json"), "w", encoding="utf-8") as fh:
            json.dump(self.spec(), fh, ensure_ascii=False)
        self.img.save(os.path.join(d, "tex_0.png"), "PNG", optimize=True)
        return self.id


def keys(*pairs, i="catmullrom"):
    """Skrot: keys((0, [x,y,z]), (0.5, [..]), ...) -> lista keyframe'ow z jedna interpolacja."""
    return [(t, v, i) for t, v in pairs]


def wave(period, amp, axis=0, phase=0.0, base=(0, 0, 0)):
    """Keyframe z Molangiem: sinus od czasu zycia (stopnie na sekunde = 360/period)."""
    v = list(base)
    v[axis] = f"{base[axis]} + math.sin(query.life_time * {360.0 / period:.3f} + {phase}) * {amp}"
    return [(0, v)]


# ------------------------------------------------------------------ podglad (tylko do pracy nad modelami)

def _mat_mul(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(4)) for j in range(4)] for i in range(4)]


def _T(x, y, z):
    return [[1, 0, 0, x], [0, 1, 0, y], [0, 0, 1, z], [0, 0, 0, 1]]


def _S(x, y, z):
    return [[x, 0, 0, 0], [0, y, 0, 0], [0, 0, z, 0], [0, 0, 0, 1]]


def _R(axis, deg):
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    if axis == "x":
        return [[1, 0, 0, 0], [0, c, -s, 0], [0, s, c, 0], [0, 0, 0, 1]]
    if axis == "y":
        return [[c, 0, s, 0], [0, 1, 0, 0], [-s, 0, c, 0], [0, 0, 0, 1]]
    return [[c, -s, 0, 0], [s, c, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]]


def _ap(m, p, w=1.0):
    return tuple(m[i][0] * p[0] + m[i][1] * p[1] + m[i][2] * p[2] + m[i][3] * w for i in range(3))


def _molang(v, t):
    if not isinstance(v, str):
        return float(v)
    e = v.replace("query.", "q_").replace("q.", "q_").replace("math.", "m_").replace("&&", " and ").replace("||", " or ")
    env = {
        "m_sin": lambda x: math.sin(math.radians(x)), "m_cos": lambda x: math.cos(math.radians(x)),
        "m_abs": abs, "m_sqrt": math.sqrt, "m_pow": pow, "m_min": min, "m_max": max,
        "m_clamp": lambda x, a, b: max(a, min(b, x)), "m_lerp": lambda a, b, k: a + (b - a) * k,
        "m_mod": lambda a, b: math.fmod(a, b), "m_floor": math.floor, "m_ceil": math.ceil, "m_round": round,
        "q_anim_time": t, "q_life_time": t, "q_ground_speed": 0.0, "q_modified_move_speed": 0.0,
        "q_walk_distance": t * 4, "q_is_on_ground": 1.0, "q_is_sneaking": 0.0, "q_head_x_rotation": 0.0,
        "q_head_y_rotation": 0.0, "q_delta_time": 0.05,
    }
    try:
        return float(eval(e, {"__builtins__": {}}, env))
    except Exception:
        return 0.0


def _sample(keys_, t):
    ks = sorted(keys_, key=lambda k: k["t"])
    if t <= ks[0]["t"]:
        return [_molang(v, t) for v in ks[0]["v"]]
    for a, b in zip(ks, ks[1:]):
        if a["t"] <= t <= b["t"]:
            u = 0.0 if b["t"] == a["t"] else (t - a["t"]) / (b["t"] - a["t"])
            if a.get("i") == "step":
                u = 0.0
            va = [_molang(v, t) for v in a["v"]]
            vb = [_molang(v, t) for v in b["v"]]
            return [x + (y - x) * u for x, y in zip(va, vb)]
    return [_molang(v, t) for v in ks[-1]["v"]]


def pose(spec, names, t):
    """Suma kanalow wskazanych animacji w czasie t: {czesc: (rot, pos, scale)}."""
    out = {}
    for an in spec.get("animations", []):
        base = an["name"].split(".")[-1]
        if base not in names and an["name"] not in names:
            continue
        tt = t % an["length"] if an.get("loop") == "loop" and an["length"] > 0 else min(t, an["length"])
        for b in an["bones"]:
            r, p, s = out.get(b["part"], ([0, 0, 0], [0, 0, 0], [1, 1, 1]))
            if "rotation" in b:
                v = _sample(b["rotation"], tt)
                r = [r[0] + v[0], r[1] + v[1], r[2] + v[2]]
            if "position" in b:
                v = _sample(b["position"], tt)
                p = [p[0] + v[0], p[1] + v[1], p[2] + v[2]]
            if "scale" in b:
                v = _sample(b["scale"], tt)
                s = [s[0] * v[0], s[1] * v[1], s[2] * v[2]]
            out[b["part"]] = (r, p, s)
    return out


def render(spec, tex, yaw=-35.0, pitch=18.0, ppx=9, anims=(), t=0.0, size=(520, 640), extra=None, bg=(34, 36, 48)):
    """Podglad: kamera z przodu-prawej (yaw < 0 = widac prawy bok modelu). Zwraca obraz PIL."""
    if isinstance(tex, str):
        tex = Image.open(tex).convert("RGBA")
    tp = tex.load()
    po = pose(spec, set(anims), t) if anims else {}
    if extra:
        for k, v in extra.items():
            po[k] = v
    byname = {p["name"]: p for p in spec["parts"]}
    mats = {}

    def mat_of(name):
        if name in mats:
            return mats[name]
        p = byname[name]
        m = mat_of(p["parent"]) if p.get("parent") in byname else _T(0, 0, 0)
        pv = p["pivot"]
        rr, pp, ss = po.get(name, ([0, 0, 0], [0, 0, 0], [1, 1, 1]))
        rx = p["rotation"][0] - rr[0]
        ry = p["rotation"][1] - rr[1]
        rz = p["rotation"][2] + rr[2]
        loc = _T(pv[0] - pp[0], pv[1] + pp[1], pv[2] + pp[2])
        loc = _mat_mul(loc, _R("z", rz))
        loc = _mat_mul(loc, _R("y", ry))
        loc = _mat_mul(loc, _R("x", rx))
        loc = _mat_mul(loc, _S(*ss))
        loc = _mat_mul(loc, _T(-pv[0], -pv[1], -pv[2]))
        mats[name] = _mat_mul(m, loc)
        return mats[name]

    cy, sy = math.cos(math.radians(yaw)), math.sin(math.radians(yaw))
    cp, sp = math.cos(math.radians(pitch)), math.sin(math.radians(pitch))
    # kierunek patrzenia kamery (od kamery do modelu); kamera z przodu (-Z) obrocona o yaw
    fwd = (sy * cp, -sp, cy * cp)
    upw = (0, 1, 0)
    right = (fwd[1] * upw[2] - fwd[2] * upw[1], fwd[2] * upw[0] - fwd[0] * upw[2], fwd[0] * upw[1] - fwd[1] * upw[0])
    rl = math.sqrt(sum(v * v for v in right))
    right = tuple(v / rl for v in right)
    up = (right[1] * fwd[2] - right[2] * fwd[1], right[2] * fwd[0] - right[0] * fwd[2], right[0] * fwd[1] - right[1] * fwd[0])
    quads = []
    for p in spec["parts"]:
        m = mat_of(p["name"])
        for c in p["cubes"]:
            f, t_ = c["from"], c["to"]
            em = None
            if c.get("rotation"):
                ro = c["rotation"]
                o = ro["origin"]
                em = _mat_mul(_mat_mul(_T(*o), _R(ro["axis"], ro["angle"])), _T(-o[0], -o[1], -o[2]))
            full = _mat_mul(m, em) if em else m
            for fn, fd in c["faces"].items():
                o, U, V = face_frame(fn, f, t_)
                n = _ap(full, NORMALS[fn], 0.0)
                nl = math.sqrt(sum(v * v for v in n)) or 1.0
                n = tuple(v / nl for v in n)
                if sum(n[k] * fwd[k] for k in range(3)) >= 0:
                    continue
                light = 0.6 * n[0] ** 2 + 0.8 * n[2] ** 2 + (1.0 if n[1] > 0 else 0.5) * n[1] ** 2
                u0, v0, u1, v1 = fd["uv"]
                fw, fh = int(u1 - u0), int(v1 - v0)
                for j in range(fh):
                    for i in range(fw):
                        col = tp[int(u0) + i, int(v0) + j]
                        if col[3] < 128:
                            continue
                        pts = []
                        for a, b in ((i, j), (i + 1, j), (i + 1, j + 1), (i, j + 1)):
                            q = tuple(o[k] + U[k] * a / fw + V[k] * b / fh for k in range(3))
                            pts.append(_ap(full, q))
                        cen = tuple(sum(pt[k] for pt in pts) / 4 for k in range(3))
                        depth = sum(cen[k] * fwd[k] for k in range(3))
                        scr = [(sum(pt[k] * right[k] for k in range(3)), sum(pt[k] * up[k] for k in range(3))) for pt in pts]
                        quads.append((depth, scr, tuple(_cl(col[k] * light) for k in range(3))))
    img = Image.new("RGB", size, bg)
    if not quads:
        return img
    xs = [x for q in quads for x, _ in q[1]]
    ys = [y for q in quads for _, y in q[1]]
    cx = (min(xs) + max(xs)) / 2
    cyy = (min(ys) + max(ys)) / 2
    sc = min(ppx, (size[0] - 20) / max(1e-6, max(xs) - min(xs)), (size[1] - 20) / max(1e-6, max(ys) - min(ys)))
    d = ImageDraw.Draw(img)
    for depth, scr, col in sorted(quads, key=lambda q: -q[0]):
        poly = [(size[0] / 2 + (x - cx) * sc, size[1] / 2 - (y - cyy) * sc) for x, y in scr]
        d.polygon(poly, fill=col, outline=col)
    return img
