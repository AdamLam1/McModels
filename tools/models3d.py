# -*- coding: utf-8 -*-
"""Wbudowane modele 3D McModels (wersja szczegolowa): geometria, tekstury i animacje.

Uruchamiane z tools/generate_assets.py. Uklad wspolrzednych jak w Blockbench: Y w gore, stopy na Y=0,
przod modelu to -Z, prawa reka po stronie +X. Jednostka = 1 piksel (1/16 bloku).
"""
from mm3d import C, CLEAR, Mat, Model, ihash, keys, mix, mx, pal, solid, tone

WALK = 0.55  # okres kroku przy zwyklym chodzie (s) - tyle trwa jeden cykl nog w grze


def sym(fn):
    """Wywoluje fn(sx, side) dla prawej (+X) i lewej (-X) strony."""
    for sx, side in ((1, "right"), (-1, "left")):
        fn(sx, side)


def X(sx, frm, to):
    """Kostka po stronie sx (1 = prawa, -1 = lewa) - lewa jest lustrem prawej."""
    return (frm, to) if sx > 0 else mx(frm, to)


def rz(sx, angle, origin):
    """Obrot wokol Z odbity dla lewej strony."""
    o = (origin[0] * sx, origin[1], origin[2])
    return ("z", angle * sx, o)


def ry(sx, angle, origin):
    o = (origin[0] * sx, origin[1], origin[2])
    return ("y", angle * sx, o)


def rxo(sx, angle, origin):
    return ("x", angle, (origin[0] * sx, origin[1], origin[2]))


# ---------------------------------------------------------------- efekty materialow

def fx_chain(p, n, face, c, r):
    """Kolczuga: male kolka w szachownicy."""
    a = int(p[0] if n[0] == 0 else p[2])
    b = int(p[1] if n[1] == 0 else p[2])
    if (a + b) % 2 == 0:
        return tone(c, -0.35)
    return tone(c, 0.12) if r > 0.7 else c


def fx_folds(step=3, k=-0.18):
    def f(p, n, face, c, r):
        a = p[0] if n[0] == 0 else p[2]
        return tone(c, k) if int(a) % step == 0 else c
    return f


def fx_scales(k=-0.28):
    """Luski: przesuniete rzedy lukow."""
    def f(p, n, face, c, r):
        a = p[0] if n[0] == 0 else p[2]
        y = p[1] if n[1] == 0 else p[2]
        row = int(y // 2)
        off = row % 2
        if int(y) % 2 == 0 and (int(a) + off) % 2 == 0:
            return tone(c, k)
        if int(y) % 2 == 1 and r > 0.8:
            return tone(c, 0.15)
        return c
    return f


def fx_speck(k=0.2, prob=0.15):
    def f(p, n, face, c, r):
        return tone(c, k) if r < prob else c
    return f


def frame_deco(color, rows=(0,), cols=()):
    def f(F):
        for j in rows:
            F.rect(0, j if j >= 0 else F.h + j, F.w, 1, color)
        for i in cols:
            F.rect(i if i >= 0 else F.w + i, 0, 1, F.h, color)
    return f


def chain(*fns):
    def f(F):
        for fn in fns:
            fn(F)
    return f


def rivets(color, spots):
    """Nity w lokalnych wspolrzednych sciany (ujemne = od prawej/dolu)."""
    def f(F):
        for i, j in spots:
            F.px(i, j, color)
    return f


# ================================================================= RYCERZ

def build_knight(out):
    m = Model("rycerz", "Rycerz", 256, 256)
    steel = Mat(pal("b4bfcc", "a5b1bf", "c2ccd7", "96a2b2", "d3dbe4"), [5, 4, 3, 2, 1], seed=11, grad=(0, 34, -0.16, 0.06), bevel=(0.24, -0.34))
    steel_d = Mat(pal("717c8a", "667181", "7c8796", "5b6676"), seed=12)
    gold = Mat(pal("eabb4b", "dca83b", "f5d06f", "c9902b"), [4, 3, 2, 1], seed=13, bevel=(0.28, -0.22))
    mail = Mat(pal("8f98a5", "7e8895", "a5adb8"), seed=14, fx=fx_chain, bevel=None)
    red = Mat(pal("b3242c", "a31f28", "c2343b", "931b23"), [4, 3, 2, 1], seed=15, fx=fx_folds(3, -0.14))
    leather = Mat(pal("6e4629", "603c23", "7c5232"), seed=16)
    dark = C("15171c")
    gold_c, red_c = C("f2c75c"), C("b3242c")

    # --- tulow
    m.part("body", "body", None, (0, 12, 0))
    m.box((-4, 12, -2), (4, 24, 2), mail)

    def breast(F):
        F.wrect(-4.5, 23, 4.5, 24, gold_c)
        F.wrect(-0.5, 15, 0.5, 23, tone(C("d5dce4"), 0.25))
        F.wtone(-4.5, 15, 4.5, 16, -0.18)
    m.box((-4.5, 15, -2.75), (4.5, 24, -2), steel, {"north": breast})
    m.box((-0.5, 16, -3.25), (0.5, 23.5, -2.75), steel, bevel=(0.3, -0.1))
    m.box((-4.5, 15, 2), (4.5, 24, 2.75), steel, {"south": frame_deco(gold_c, rows=(0,))})
    m.box((-4.6, 14, -2.9), (4.6, 15.2, 2.9), steel)
    m.box((-4.8, 12.6, -3.1), (4.8, 14, 3.1), leather)
    m.box((-1, 12.4, -3.45), (1, 14.2, -3.05), gold, {"north": lambda F: F.rect(1, 1, F.w - 2, F.h - 2, C("8a5a1c"))})
    m.box((-3.5, 23.5, -3), (3.5, 24.5, 3), steel_d)

    # --- tabard z herbem (rusza sie przy chodzie)
    m.part("tabard", "static", "body", (0, 12.6, -3.1))

    def tabard(F):
        F.where(lambda p: abs(p[0]) > 2.0 or p[1] < 7, gold_c)
        F.where(lambda p: abs(p[0]) <= 2.0 and p[1] >= 7, red_c)
        F.wrect(-0.5, 7.5, 0.5, 12, C("f6f1e3"))
        F.wrect(-1.5, 9.5, 1.5, 10.5, C("f6f1e3"))
        for i in range(0, F.w, 2):
            F.px(i, F.h - 1, CLEAR)
    m.box((-3, 6, -3.45), (3, 12.6, -3.1), red, {"north": tabard, "south": tabard})

    # --- peleryna z faldami
    m.part("peleryna", "static", "body", (0, 24, 2.9))

    def cape_back(F):
        F.where(lambda p: p[1] >= 23, gold_c)
        F.where(lambda p: p[1] < 8 and int(p[0] * 2) % 3 == 0, lambda p, o: tone(o, -0.3))
    m.box((-4.5, 7, 2.9), (4.5, 24, 3.5), red, {"south": cape_back, "north": lambda F: F.tone(0, 0, F.w, F.h, -0.25)})
    for x0 in (-3.5, 1.5):
        m.box((x0, 7.5, 3.5), (x0 + 2, 23, 3.95), red, {"south": lambda F: F.tone(0, F.h - 3, F.w, 3, -0.2)})
    m.box((-4.8, 23, 2.5), (4.8, 24.5, 3.6), gold)

    # --- glowa: helm garnczkowy z przylbica
    m.part("head", "head", "body", (0, 24, 0))

    def helm_side(F):
        F.wrect(-1, 27, 1, 28, dark) if F.face in ("east", "west") else None
        for z in (-2.5, -1.5, 0.5, 1.5):
            F.wpx(z, 26, dark) if F.face in ("east", "west") else None
    m.box((-4, 24, -4), (4, 32, 4), steel, {"sides": helm_side})

    def visor(F):
        F.wrect(-3.5, 28, 3.5, 29, dark)
        F.wrect(-0.5, 25, 0.5, 29.5, tone(C("d3dbe4"), 0.35))
        for x in (-2.5, 1.5):
            for y in (25, 26):
                F.wpx(x, y, dark)
        F.wrect(-3.5, 29, 3.5, 30, tone(C("b4bfcc"), 0.3))
    m.box((-3.5, 25, -5), (3.5, 30, -4), steel, {"north": visor})
    m.box((-4.3, 24, -4.3), (4.3, 25, 4.3), gold)
    m.box((-0.5, 32, -4.5), (0.5, 33, 4.5), gold)
    sym(lambda sx, s: m.box(*X(sx, (4, 26.5, -1), (4.6, 28.5, 1)), gold))
    m.box((-1, 32, 1), (1, 33.6, 3), gold)

    # --- pioropusz
    m.part("pioropusz", "static", "head", (0, 33, 2))
    plume = Mat(pal("c8262f", "b21f28", "dc3a3f", "9a1820"), [3, 3, 2, 1], seed=17,
                fx=lambda p, n, f, c, r: tone(c, 0.18) if int(p[1] * 2 + p[2]) % 3 == 0 else c)
    tip = solid("f3efe6", bevel=(0.1, -0.2))
    arc = [(-1, 33, 0.0, 2), (-1, 35, 1.5, 2.5), (-1, 36, 3.5, 2.5), (-1, 36, 5.5, 1.8), (-1, 34.5, 7.0, 2.0),
           (-1, 32.5, 8.0, 2.2), (-1, 30.5, 8.6, 2.0)]
    for i, (x, y, z, hgt) in enumerate(arc):
        w = 2 if i < 4 else 1.6
        m.box((-w / 2, y, z), (w / 2, y + hgt, z + 2), plume if i < len(arc) - 1 else tip)
    m.box((-0.5, 37, 2.5), (0.5, 38, 5), plume)

    # --- rece
    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (5 * sx, 22, 0))
        m.box(*X(sx, (4, 16, -2), (8, 24, 2)), mail)
        m.box(*X(sx, (3.6, 22.2, -3), (8.6, 25.2, 3)), steel, {"sides": frame_deco(gold_c, rows=(-1,))})
        m.box(*X(sx, (3.8, 20.8, -3.2), (8.9, 22.4, 3.2)), steel)
        m.box(*X(sx, (4.0, 19.4, -3.1), (9.1, 21.0, 3.1)), steel, {"sides": frame_deco(gold_c, rows=(-1,))})
        m.box(*X(sx, (3.7, 14, -2.3), (8.3, 18, 2.3)), steel, {"sides": frame_deco(gold_c, rows=(0,))})
        m.box(*X(sx, (8.1, 16.6, -1.3), (8.8, 18.8, 1.3)), gold)
        m.box(*X(sx, (3.6, 11.6, -2.4), (8.4, 14.2, 2.4)), steel_d)
        m.box(*X(sx, (3.8, 11.8, -2.75), (8.2, 13.1, -2.35)), steel)
        m.box(*X(sx, (3.4, 13.8, -2.6), (8.6, 14.8, 2.6)), steel, {"sides": frame_deco(gold_c, rows=(-1,))})
    sym(arm)

    # --- nogi
    def leg(sx, side):
        m.part(f"leg_{side}", f"leg_{side}", "body", (2 * sx, 12, 0))
        m.box(*X(sx, (0, 0, -2), (4, 12, 2)), mail)
        m.box(*X(sx, (-0.1, 7.5, -2.6), (4.1, 12, 2.2)), steel, {"north": frame_deco(gold_c, rows=(0,))})
        m.box(*X(sx, (0.2, 5.5, -3.2), (3.8, 7.8, -1.8)), steel, bevel=(0.3, -0.25))
        m.box(*X(sx, (3.8, 5.9, -2.4), (4.4, 7.4, -0.6)), gold)
        m.box(*X(sx, (-0.1, 1.8, -2.5), (4.1, 5.8, 2.3)), steel)
        m.box(*X(sx, (-0.2, 0, -4.2), (4.2, 2.0, 2.3)), steel_d, {"up": lambda F: [F.rect(0, j, F.w, 1, C("8a95a3")) for j in range(1, F.h, 2)]})
        m.box(*X(sx, (0.5, 0, -5), (3.5, 1.2, -4.2)), steel)
    sym(leg)

    # --- animacje
    m.anim("animation.rycerz.idle", 3.0, {
        "body": {"scale": keys((0, [1, 1, 1]), (1.5, [1.008, 1.012, 1.008]), (3.0, [1, 1, 1]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (1.5, [2, 0, 0]), (3.0, [0, 0, 0]))},
    })
    m.anim("animation.rycerz.pioropusz", 2.0, {
        "pioropusz": {"rotation": [(0, ["math.sin(query.life_time * 180) * 4", 0, "math.sin(query.life_time * 120) * 3"])]},
        "peleryna": {"rotation": [(0, ["5 + math.sin(query.life_time * 90) * 2", 0, "math.sin(query.life_time * 60) * 1.5"])]},
    })
    lift = [(0, [9, 0, 0]), (WALK / 4, [17, 0, 0]), (WALK / 2, [9, 0, 0]), (3 * WALK / 4, [17, 0, 0]), (WALK, [9, 0, 0])]
    m.anim("animation.rycerz.walk", WALK, {
        "peleryna": {"rotation": [(t, v, "catmullrom") for t, v in lift]},
        "tabard": {"rotation": [(0, ["-math.abs(math.sin(query.anim_time * 654.5)) * 16", 0, 0])]},
        "pioropusz": {"rotation": keys((0, [6, 0, 0]), (WALK / 2, [-4, 0, 0]), (WALK, [6, 0, 0]))},
    })
    m.anim("animation.rycerz.attack", 0.5, {
        "arm_right": {"rotation": keys((0, [0, 0, 0]), (0.12, [-150, 10, 10]), (0.26, [-30, 0, 0]), (0.5, [0, 0, 0]))},
        "body": {"rotation": keys((0, [0, 0, 0]), (0.12, [0, -14, 0]), (0.26, [0, 12, 0]), (0.5, [0, 0, 0]))},
        "peleryna": {"rotation": keys((0, [0, 0, 0]), (0.2, [14, 0, 0]), (0.5, [0, 0, 0]))},
    }, loop="once")
    return m.save(out)


# ================================================================= SMOK

def build_dragon(out):
    m = Model("smok", "Smok", 256, 256)
    sc = Mat(pal("3f9f5a", "358a4c", "4bb067", "2d7a42", "5cc078"), [4, 4, 3, 2, 1], seed=21, fx=fx_scales(-0.26),
             grad=(0, 34, -0.16, 0.08), bevel=(0.18, -0.3))
    sc_d = sc.but(seed=25, grad=(0, 34, -0.3, -0.1))
    belly = Mat(pal("ead48c", "dcc26e", "f2e2a6"), seed=22,
                fx=lambda p, n, f, c, r: tone(c, -0.2) if int(p[1] * 1.0) % 2 == 0 and n[1] == 0 else c)
    horn = Mat(pal("efe6cf", "dcd0b2", "c8b994"), seed=23, grad=(0, 40, -0.25, 0.12), bevel=(0.2, -0.25))
    bone = Mat(pal("2b6b40", "24603a", "317548"), seed=26, bevel=(0.2, -0.25))
    claw = Mat(pal("f3ecdc", "e2d7bf"), seed=27, grad=(0, 40, -0.3, 0.1))

    def veins(p, n, f, c, r):
        if int(p[0] * 1.3 + p[1] * 0.4) % 4 == 0:
            return tone(c, -0.22)
        return tone(c, 0.08) if r > 0.85 else c
    memb = Mat(pal("2f7a4e", "2a6e46", "358656"), seed=24, fx=veins, bevel=None)

    # --- tulow
    m.part("body", "body", None, (0, 12, 0))
    m.box((-4, 12, -2), (4, 24, 2), sc)
    m.box((-3, 13, -2.6), (3, 23.5, -2), belly)
    m.box((-4.2, 11.6, -2.3), (4.2, 13, 2.3), sc_d)
    for y in (22.3, 19.3, 16.3, 13.3):
        m.box((-0.6, y, 2), (0.6, y + 2, 3.4), horn)
        m.box((-0.4, y + 0.4, 3.4), (0.4, y + 1.5, 4.3), horn)

    # --- glowa, szczeka, oczy
    m.part("head", "head", "body", (0, 24, 0))
    m.box((-4, 24, -4), (4, 31, 4), sc)
    m.box((-4.4, 30, -5), (4.4, 31, -3.8), sc_d)

    def snout(F):
        F.wpx(-2, 28, C("13261a"))
        F.wpx(1, 28, C("13261a"))
    m.box((-3, 26, -9), (3, 29, -4), sc, {"north": snout, "down": lambda F: F.tone(0, 0, F.w, F.h, -0.2)})
    m.box((-1, 29, -8), (1, 29.6, -4.5), sc_d)
    m.box((-0.5, 29, -8.6), (0.5, 30.2, -7.6), horn)
    sym(lambda sx, s: m.box(*X(sx, (2.0, 25.3, -8.8), (2.8, 26, -8.0)), claw))
    sym(lambda sx, s: m.box(*X(sx, (0.6, 25.4, -8.9), (1.3, 26, -8.3)), claw))

    def horns(sx, s):
        for frm, to in [((2, 30.5, 0.5), (3.8, 32.5, 2.5)), ((2.4, 32.2, 1.6), (3.6, 34.2, 3.6)),
                        ((2.7, 33.8, 3.0), (3.5, 35.6, 5.0)), ((2.9, 35.0, 4.6), (3.4, 36.0, 6.6))]:
            m.box(*X(sx, frm, to), horn)
        m.box(*X(sx, (4, 26.5, -1), (5.4, 29, 1.6)), memb)
        m.box(*X(sx, (4, 28.6, 0.6), (6.2, 29.3, 1.3)), horn)
        m.box(*X(sx, (4, 27.0, 1.2), (5.6, 27.7, 1.9)), horn)
    sym(horns)
    m.box((-0.5, 28, 4), (0.5, 30, 5.2), horn)
    m.box((-0.5, 25.5, 4), (0.5, 27.2, 5.0), horn)

    m.part("szczeka", "static", "head", (0, 25.5, -4))
    m.box((-2.8, 24.2, -8.6), (2.8, 25.6, -4), sc, {"down": lambda F: F.where(lambda p: True, C("e2cc7c"))})
    sym(lambda sx, s: m.box(*X(sx, (1.8, 25.6, -8.4), (2.5, 26.2, -7.8)), claw))

    m.part("oczy_glow", "static", "head", (0, 29.5, -4), glow=True)

    def eye(F):
        F.rect(0, 0, F.w, F.h, C("ffd23a"))
        F.rect(0, 0, F.w, 1, C("fff1a0"))
        F.wrect(-0.5, 29, 0.5, 30, C("1a1204")) if False else None
    def eye_r(F):
        eye(F)
        F.wpx(2, 29, C("1a1204"))
    def eye_l(F):
        eye(F)
        F.wpx(-3, 29, C("1a1204"))
    m.box((1.5, 29, -4.3), (3.5, 30, -4.0), solid("ffd23a"), {"north": eye_r}, bevel=False)
    m.box((-3.5, 29, -4.3), (-1.5, 30, -4.0), solid("ffd23a"), {"north": eye_l}, bevel=False)

    # --- skrzydla (dwie czesci, skladaja sie)
    def wing(sx, side):
        inner, outer = f"skrzydlo_{side}", f"skrzydlo_{side}_kon"
        m.part(inner, "static", "body", (2.5 * sx, 22, 3.8), rotation=(0, -18 * sx, -4 * sx))

        def scallop(x0, x1, ybot, depth):
            import math
            def f(F):
                F.where(lambda p: p[1] < ybot + depth * math.sin(math.pi * max(0.0, min(1.0, (abs(p[0]) - x0) / (x1 - x0)))),
                        CLEAR)
            return f
        m.box(*X(sx, (2.5, 21.5, 3.2), (11, 23, 4.4)), bone)
        m.box(*X(sx, (3, 11, 3.6), (11, 21.6, 4.0)), memb, {"north": scallop(3, 11, 11, 3), "south": scallop(3, 11, 11, 3)})
        m.box(*X(sx, (6.6, 12.4, 3.4), (7.4, 21.6, 4.2)), bone)
        m.part(outer, "static", inner, (11 * sx, 22.25, 3.8))
        m.box(*X(sx, (11, 21.6, 3.25), (18, 22.9, 4.35)), bone)
        m.box(*X(sx, (18, 21.4, 3.3), (19.4, 23.6, 4.3)), claw)
        m.box(*X(sx, (14.6, 13.4, 3.4), (15.4, 21.6, 4.2)), bone)
        m.box(*X(sx, (17.6, 15.6, 3.4), (18.4, 21.6, 4.2)), bone)
        m.box(*X(sx, (11, 12, 3.6), (18, 21.6, 4.0)), memb,
              {"north": scallop(11, 18, 12, 4), "south": scallop(11, 18, 12, 4)})
    sym(wing)

    # --- ogon (4 segmenty)
    segs = [("ogon1", "body", (0, 13, 2), 20, (2.2, 2.0, 5)),
            ("ogon2", "ogon1", (0, 12.5, 7), -12, (1.7, 1.5, 5)),
            ("ogon3", "ogon2", (0, 12.5, 12), -12, (1.2, 1.0, 4.5)),
            ("ogon4", "ogon3", (0, 12.5, 16.5), -10, (0.8, 0.7, 3.5))]
    for name, parent, pv, rest, (hw, hh, ln) in segs:
        m.part(name, "static", parent, pv, rotation=(rest, 0, 0))
        z0 = pv[2]
        m.box((-hw, pv[1] - hh, z0), (hw, pv[1] + hh, z0 + ln), sc, {"down": lambda F: F.where(lambda p: True, C("dcc26e"))})
        if name != "ogon4":
            m.box((-0.45, pv[1] + hh, z0 + 1.2), (0.45, pv[1] + hh + 1.2, z0 + ln - 1.4), horn)
    m.box((-2.4, 12.1, 19.4), (2.4, 12.9, 22.6), sc_d,
          {"up": lambda F: F.where(lambda p: abs(p[0]) > 2.4 - abs(p[2] - 21.0) * 1.4, CLEAR),
           "down": lambda F: F.where(lambda p: abs(p[0]) > 2.4 - abs(p[2] - 21.0) * 1.4, CLEAR)})

    # --- rece z pazurami
    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (5 * sx, 22, 0))
        m.box(*X(sx, (4, 13, -2), (8, 24, 2)), sc)
        m.box(*X(sx, (3.7, 14.5, -2.3), (8.3, 17, 2.3)), sc_d)
        m.box(*X(sx, (6, 24, -0.6), (7.4, 25.6, 1)), horn)
        m.box(*X(sx, (6.3, 25.6, -0.2), (7.1, 26.4, 0.6)), horn)
        m.box(*X(sx, (6, 17, 2), (7, 18.2, 3.4)), horn)
        m.box(*X(sx, (4.2, 12, -1.8), (7.8, 13, 1.8)), sc_d)
        for x in (4.4, 5.6, 6.8):
            m.box(*X(sx, (x, 10.9, -2.3), (x + 0.8, 12.4, -1.5)), claw)
    sym(arm)

    def leg(sx, side):
        m.part(f"leg_{side}", f"leg_{side}", "body", (2 * sx, 12, 0))
        m.box(*X(sx, (-0.2, 6.5, -2.3), (4.2, 12, 2.6)), sc)
        m.box(*X(sx, (0.4, 2, -1.4), (3.6, 6.6, 2)), sc_d)
        m.box(*X(sx, (0.3, 5.5, -2.6), (3.7, 7.2, -1.6)), belly)
        m.box(*X(sx, (0, 0, -4), (4, 2, 2)), sc)
        for x in (0.3, 1.6, 2.9):
            m.box(*X(sx, (x, 0, -5.1), (x + 0.8, 1.1, -4)), claw)
        m.box(*X(sx, (1.6, 0.5, 2), (2.4, 1.3, 3)), claw)
    sym(leg)

    # --- animacje
    m.anim("animation.smok.idle", 3.0, {
        "body": {"scale": keys((0, [1, 1, 1]), (1.5, [1.012, 1.015, 1.012]), (3.0, [1, 1, 1]))},
        "szczeka": {"rotation": keys((0, [0, 0, 0]), (1.2, [0, 0, 0]), (1.5, [9, 0, 0]), (1.8, [0, 0, 0]), (3.0, [0, 0, 0]))},
    })
    m.anim("animation.smok.skrzydla", 4.0, {
        "skrzydlo_right": {"rotation": [(0, [0, "math.sin(query.life_time * 90) * 6", "math.sin(query.life_time * 90 + 40) * 4"])]},
        "skrzydlo_left": {"rotation": [(0, [0, "-math.sin(query.life_time * 90) * 6", "-math.sin(query.life_time * 90 + 40) * 4"])]},
        "skrzydlo_right_kon": {"rotation": [(0, [0, "math.sin(query.life_time * 90 - 50) * 9", 0])]},
        "skrzydlo_left_kon": {"rotation": [(0, [0, "-math.sin(query.life_time * 90 - 50) * 9", 0])]},
        "ogon1": {"rotation": [(0, [0, "math.sin(query.life_time * 100) * 7", 0])]},
        "ogon2": {"rotation": [(0, [0, "math.sin(query.life_time * 100 - 45) * 10", 0])]},
        "ogon3": {"rotation": [(0, [0, "math.sin(query.life_time * 100 - 90) * 13", 0])]},
        "ogon4": {"rotation": [(0, [0, "math.sin(query.life_time * 100 - 135) * 16", 0])]},
    })
    m.anim("animation.smok.fly", 1.0, {
        "skrzydlo_right": {"rotation": [(0, [0, -22, "math.sin(query.life_time * 420) * 32"])]},
        "skrzydlo_left": {"rotation": [(0, [0, 22, "-math.sin(query.life_time * 420) * 32"])]},
        "skrzydlo_right_kon": {"rotation": [(0, [0, -8, "math.sin(query.life_time * 420 - 60) * 22"])]},
        "skrzydlo_left_kon": {"rotation": [(0, [0, 8, "-math.sin(query.life_time * 420 - 60) * 22"])]},
        "ogon1": {"rotation": [(0, [-20, 0, 0])]},
    })
    m.anim("animation.smok.attack", 0.6, {
        "szczeka": {"rotation": keys((0, [0, 0, 0]), (0.12, [32, 0, 0]), (0.4, [32, 0, 0]), (0.6, [0, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (0.12, [-12, 0, 0]), (0.4, [-8, 0, 0]), (0.6, [0, 0, 0]))},
        "skrzydlo_right": {"rotation": keys((0, [0, 0, 0]), (0.15, [0, -18, 14]), (0.6, [0, 0, 0]))},
        "skrzydlo_left": {"rotation": keys((0, [0, 0, 0]), (0.15, [0, 18, -14]), (0.6, [0, 0, 0]))},
        "arm_right": {"rotation": keys((0, [0, 0, 0]), (0.12, [-110, 0, 25]), (0.3, [-20, 0, 0]), (0.6, [0, 0, 0]))},
    }, loop="once")
    return m.save(out)


# ================================================================= ROBOT

def build_robot(out):
    m = Model("robot", "Robot bojowy", 256, 256)
    white = Mat(pal("eef2f6", "e1e7ee", "d3dbe4", "f7f9fb"), [4, 3, 2, 2], seed=31, grad=(0, 37, -0.18, 0.04), bevel=(0.2, -0.34))
    joint = Mat(pal("3d4452", "343a46", "474f5e"), seed=32, fx=fx_speck(0.15, 0.1), bevel=(0.15, -0.3))
    cyan = Mat(pal("43e3ff", "7aefff", "2bc8f0"), [3, 1, 1], seed=33, bevel=(0.35, -0.2))
    red = solid("ff4d5e", bevel=(0.3, -0.25))
    haz = Mat(pal("f5c542"), seed=34, flat=True, fx=lambda p, n, f, c, r: C("2a2a2a") if int(p[0] + p[1] + p[2] + 100) % 2 == 0 else c)
    cy_c = C("43e3ff")

    def stripe(y0, y1):
        return lambda F: F.wrect(-20, y0, 20, y1, cy_c) if F.face in ("north", "south", "east", "west") else None

    # --- tulow
    m.part("body", "body", None, (0, 12, 0))
    m.box((-4, 12, -2), (4, 24, 2), joint)
    m.rbox((-4.5, 17, -3), (4.5, 24.3, 2.4), white, r=0.5,
           deco={"north": lambda F: (F.wrect(-4.5, 23.3, -2.5, 24.3, cy_c), F.wrect(2.5, 23.3, 4.5, 24.3, cy_c))})
    m.box((-2.2, 18.6, -3.45), (2.2, 22.6, -2.95), joint)
    for y in (13.1, 15.1):
        m.box((-3, y, -2.4), (3, y + 1.2, 2.4), white)
    m.box((-4.5, 12, -2.6), (4.5, 13, 2.6), haz, bevel=False)
    # plecak odrzutowy
    m.rbox((-3.2, 14, 2.4), (3.2, 23, 5), white, r=0.5, deco={"south": lambda F: [F.wrect(-2, y, 2, y + 0.5, C("6a7280")) for y in (19, 20.5)]})
    sym(lambda sx, s: m.box(*X(sx, (1, 12.4, 3), (3, 14.2, 5)), joint, {"down": lambda F: F.rect(1, 1, F.w - 2, F.h - 2, C("ff9a1f"))}))
    sym(lambda sx, s: m.box(*X(sx, (0.8, 13.8, 2.8), (3.2, 14.4, 5.2)), cyan))

    m.part("rdzen_glow", "static", "body", (0, 20.6, -3.5), glow=True)
    m.box((-1.4, 19.4, -3.75), (1.4, 21.8, -3.35), cyan,
          {"north": lambda F: (F.rect(1, 1, F.w - 2, F.h - 2, C("e8fdff")))})

    m.part("plomien_glow", "static", "body", (0, 12.4, 4), glow=True)
    fire = Mat(pal("ffcf4a", "ff9a1f", "fff1a0"), [3, 2, 1], seed=35, grad=(9, 12.4, -0.15, 0.25), bevel=None)
    sym(lambda sx, s: m.box(*X(sx, (1.5, 10.2, 3.5), (2.5, 12.4, 4.5)), fire))
    sym(lambda sx, s: m.box(*X(sx, (1.75, 9.0, 3.75), (2.25, 10.2, 4.25)), fire))

    # --- glowa
    m.part("head", "head", "body", (0, 24, 0))
    m.rbox((-4, 24, -4), (4, 31.5, 4), white, r=0.6)
    m.box((-3.5, 25, -4.3), (3.5, 30, -3.9), joint,
          {"north": lambda F: [F.wrect(-2.5, y, 2.5, y + 0.5, C("5b6372")) for y in (25.5, 26.3)]})
    m.box((-2, 24, -4.6), (2, 25, -3.8), white)
    sym(lambda sx, s: (m.box(*X(sx, (4, 25.5, -2), (5.2, 29.5, 2)), joint),
                       m.box(*X(sx, (5.2, 26.5, -1), (5.6, 28.5, 1)), cyan)))
    m.box((-0.6, 31.5, -3), (0.6, 32.3, 3), joint)
    m.part("wizjer_glow", "static", "head", (0, 27.8, -4.4), glow=True)
    m.box((-3, 27, -4.6), (3, 28.6, -4.3), cyan, {"north": lambda F: F.rect(0, 0, F.w, 1, C("b6f7ff"))})
    m.part("skaner_glow", "static", "head", (0, 27.8, -4.7), glow=True)
    m.box((-0.6, 27.1, -4.8), (0.6, 28.5, -4.6), solid("ff5b6b", bevel=False))
    m.part("antena", "static", "head", (2.5, 31.5, 1))
    m.box((2.2, 31.5, 0.7), (2.8, 35.5, 1.3), joint)
    m.box((1.8, 35.5, 0.3), (3.2, 36.9, 1.7), red)
    m.box((-2.8, 31.5, 0.7), (-2.2, 33.5, 1.3), joint)
    m.box((-3, 33.5, 0.5), (-2, 34.3, 1.5), cyan)

    # --- rece
    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (5 * sx, 22, 0))
        m.rbox(*X(sx, (3.4, 19.8, -3), (8.8, 25, 3)), white, r=0.6, deco={"sides": stripe(21, 21.6)})
        m.box(*X(sx, (4.6, 17, -1.5), (7.4, 20, 1.5)), joint)
        m.box(*X(sx, (4.3, 16, -1.8), (7.7, 17.2, 1.8)), joint)
        m.rbox(*X(sx, (3.9, 12.6, -2.5), (8.1, 16.4, 2.5)), white, r=0.5, deco={"sides": stripe(14.5, 15)})
        m.box(*X(sx, (4.4, 11, -2), (7.6, 12.8, 2)), joint)
        m.box(*X(sx, (4.4, 11.2, -2.4), (7.6, 12.2, -2.0)), white)
        if sx < 0:
            m.box((-9.6, 13, -3.2), (-8.1, 15.8, 1.2), joint)
            m.box((-9.4, 13.4, -3.6), (-8.3, 15.4, -3.2), cyan)
    sym(arm)

    def leg(sx, side):
        m.part(f"leg_{side}", f"leg_{side}", "body", (2 * sx, 12, 0))
        m.box(*X(sx, (0.4, 7, -1.5), (3.6, 12, 1.5)), joint)
        m.box(*X(sx, (-0.3, 9.5, -2.4), (4.3, 12, 2.2)), white)
        m.box(*X(sx, (0.1, 6, -2.6), (3.9, 8, 1.6)), white)
        m.rbox(*X(sx, (-0.1, 1.8, -2.2), (4.1, 6.5, 2.2)), white, r=0.5,
               deco={"north": lambda F: F.wrect(-0.5 * 0 + (1.5 if sx > 0 else -2.5), 2.5, (2.5 if sx > 0 else -1.5), 6, cy_c)})
        m.box(*X(sx, (-0.3, 0, -3.6), (4.3, 2, 2.4)), joint)
        m.box(*X(sx, (0, 0, -4), (4, 1.4, -3.4)), white)
        m.box(*X(sx, (0.8, 0.5, 2.4), (3.2, 1.8, 3.2)), joint)
    sym(leg)

    m.anim("animation.robot.idle", 2.0, {
        "body": {"position": keys((0, [0, 0, 0]), (1.0, [0, 0.15, 0]), (2.0, [0, 0, 0]))},
    })
    m.anim("animation.robot.systemy", 2.0, {
        "skaner_glow": {"position": [(0, ["math.sin(query.life_time * 180) * 2.3", 0, 0])]},
        "antena": {"rotation": [(0, ["math.sin(query.life_time * 140) * 5", 0, "math.cos(query.life_time * 110) * 4"])]},
        "plomien_glow": {"scale": [(0, ["1", "1 + math.sin(query.life_time * 2100) * 0.2", "1"])]},
    })
    m.anim("animation.robot.fly", 1.0, {
        "plomien_glow": {"scale": [(0, [1.4, "2.4 + math.sin(query.life_time * 2100) * 0.3", 1.4])]},
    })
    m.anim("animation.robot.attack", 0.45, {
        "arm_right": {"rotation": keys((0, [0, 0, 0]), (0.08, [-95, 0, -5]), (0.22, [-85, 0, 0]), (0.45, [0, 0, 0]))},
        "body": {"rotation": keys((0, [0, 0, 0]), (0.08, [0, 14, 0]), (0.45, [0, 0, 0]))},
    }, loop="once")
    return m.save(out)


# ================================================================= KOT

def build_cat(out):
    import math
    m = Model("kot", "Kot Łasuch", 256, 256)

    def tabby(p, n, f, c, r):
        a = p[0] if n[0] == 0 else p[2]
        y = p[1] if n[1] == 0 else p[2] * 1.5
        if int(y + 0.8 * math.sin(a * 1.1)) % 4 == 0:
            return mix(c, C("c0661b"), 0.75)
        return c
    orange = Mat(pal("f2a246", "ec9638", "f7b05a", "e08a2e"), [4, 3, 2, 1], seed=41, fx=tabby, grad=(0, 30, -0.12, 0.08),
                 bevel=(0.12, -0.2))
    plain = orange.but(fx=None, seed=46)
    cream = Mat(pal("fff2dc", "f7e6c8", "fffaf0"), seed=42, bevel=(0.08, -0.16))
    pink = solid("ff98aa", bevel=(0.1, -0.15))
    dark = C("6b3410")

    # --- tulow
    m.part("body", "body", None, (0, 8, 0))
    m.box((-3.5, 8, -2.5), (3.5, 17, 2.5), orange)
    m.box((-2.5, 9, -2.9), (2.5, 15.5, -2.5), cream)
    m.box((-2, 14.5, -3.3), (2, 16.6, -2.6), cream)
    m.box((-1.2, 13.8, -3.0), (1.2, 14.5, -2.7), cream)
    m.box((-3.8, 16, -2.8), (3.8, 17, 2.8), solid("d93a4a", bevel=(0.2, -0.3)))
    m.part("dzwonek", "static", "body", (0, 16, -2.9))
    gold = Mat(pal("ffd75e", "f5c443", "ffe48a"), seed=43, bevel=(0.35, -0.3))
    m.box((-0.9, 14.4, -4.1), (0.9, 16, -2.9), gold, {"north": lambda F: F.rect(0, F.h - 2, F.w, 1, C("8a6410"))})
    m.box((-0.3, 16, -3.8), (0.3, 16.4, -3.2), gold)

    # --- glowa
    m.part("head", "head", "body", (0, 17, 0))

    def forehead(F):
        for x in (-1.5, -0.5, 0.5):
            F.wrect(x, 24.5, x + 1, 26, dark) if x != -0.5 else F.wrect(x, 25, x + 1, 26, dark)
    m.rbox((-5, 17, -4.5), (5, 26, 4.5), orange, r=1, deco={"north": forehead})

    def muzzle(F):
        F.wpx(-0.5, 18, C("7a4a3a"))
        F.wrect(-1.5, 18.5, -0.5, 19, C("7a4a3a"))
        F.wrect(0.5, 18.5, 1.5, 19, C("7a4a3a"))
    m.box((-2.2, 17.8, -5.4), (2.2, 20.6, -4.4), cream, {"north": muzzle})
    m.box((-0.7, 20, -5.7), (0.7, 20.8, -5.2), pink)
    sym(lambda sx, s: (m.box(*X(sx, (5, 17.6, -3), (5.8, 20.5, 1)), cream), m.box(*X(sx, (5.6, 17.8, -2), (6.4, 19, 0)), cream)))
    wh = solid("fbfbfb", bevel=False)
    sym(lambda sx, s: (m.box(*X(sx, (2.2, 19.2, -5.2), (7.0, 19.45, -5.0)), wh),
                       m.box(*X(sx, (2.2, 18.5, -5.2), (6.6, 18.75, -5.0)), wh, rot=rz(sx, -22.5, (2.2, 18.6, -5.1)))))

    def ear(sx, side):
        m.part(f"ucho_{side}", "static", "head", (3 * sx, 26, -0.5))
        m.box(*X(sx, (1.6, 25.5, -2), (4.6, 28.5, 0.4)), plain)
        m.box(*X(sx, (2.1, 28.5, -1.6), (4.1, 29.6, 0.1)), plain)
        m.box(*X(sx, (2.6, 29.6, -1.3), (3.6, 30.4, -0.3)), solid("c0661b"))
        m.box(*X(sx, (2.1, 25.8, -2.2), (4.1, 28.3, -2.0)), pink)
        m.box(*X(sx, (2.6, 25.8, -2.35), (3.6, 27.2, -2.2)), cream)
    sym(ear)

    # oczy z osobnych kostek (przy 1 tekselu na jednostke malowana zrenica znikala): oczodol, teczowka, zrenica, blysk
    m.use("head")  # inaczej oczodoly trafiaja do lewego ucha i ruszaja sie razem z nim
    sym(lambda sx, s: m.box(*X(sx, (1.2, 20.6, -4.6), (4.2, 24.2, -4.5)), solid("4a2408", bevel=False)))
    m.part("oczy_glow", "static", "head", (0, 22.4, -4.7), glow=True)

    def iris(F):
        F.rect(0, 0, F.w, F.h, C("62dc6e"))
        F.rect(0, 0, F.w, 1, C("a8f59a"))
        F.rect(0, F.h - 1, F.w, 1, C("2f9a48"))

    def eye(sx, side):
        m.box(*X(sx, (1.5, 20.9, -4.75), (3.9, 23.9, -4.6)), solid("62dc6e", bevel=False), {"north": iris})
        m.box(*X(sx, (2.4, 21.1, -4.9), (3.1, 23.7, -4.75)), solid("0d0d0d", bevel=False))
        m.box(*X(sx, (3.15, 22.9, -4.88), (3.65, 23.5, -4.75)), solid("ffffff", bevel=False))
    sym(eye)
    # powieki: w spoczynku zwiniete do gornej krawedzi oka (skala 0.01 w petli "ogon"), przy mrugnieciu zjezdzaja w dol
    m.part("powieki", "static", "head", (0, 24.2, -4.8))
    lid = Mat(pal("f2a246", "ec9638"), seed=47, bevel=False)
    sym(lambda sx, s: m.box(*X(sx, (1.15, 20.55, -5.0), (4.25, 24.2, -4.5)), lid,
                            {"north": lambda F: F.rect(0, F.h - 1, F.w, 1, C("4a2408"))}))

    # --- rece i nogi
    def toes(F):
        for x in (4.5, 5.5, -5.5, -4.5):
            F.wrect(x - 0.5, 8.4, x, 9.4, C("d8c4a6"))

    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (5 * sx, 16, 0))
        m.box(*X(sx, (3.5, 9.5, -1.5), (6.5, 16.5, 1.5)), orange)
        m.box(*X(sx, (3.3, 8.4, -1.9), (6.7, 10.2, 1.7)), cream, {"north": toes, "down": lambda F: F.rect(1, 1, 2, 2, C("ff98aa"))})
    sym(arm)

    def leg(sx, side):
        m.part(f"leg_{side}", f"leg_{side}", "body", (1.8 * sx, 8, 0))
        m.box(*X(sx, (0.3, 3, -2.2), (3.4, 8, 2.2)), orange)
        m.box(*X(sx, (0.2, 0, -3.2), (3.5, 3, 2)), cream, {"north": lambda F: [F.px(i, F.h - 2, C("d8c4a6")) for i in (1, 2)]})
    sym(leg)

    # --- ogon
    prev = "body"
    segs = [((0, 10, 2.5), -30, 1.0, 4.0), ((0, 10, 6.5), -25, 0.9, 3.5), ((0, 10, 10), -20, 0.85, 3.5), ((0, 10, 13.5), -10, 0.9, 3.0)]
    for k, (pv, rest, hw, ln) in enumerate(segs):
        name = f"ogon{k + 1}"
        m.part(name, "static", prev, pv, rotation=(rest, 0, 0))
        m.box((-hw, pv[1] - hw, pv[2]), (hw, pv[1] + hw, pv[2] + ln), cream if k == 3 else orange)
        prev = name

    # --- animacje
    m.anim("animation.kot.idle", 4.0, {
        "head": {"rotation": keys((0, [0, 0, 0]), (1.2, [0, 0, 6]), (2.4, [0, 0, 6]), (3.2, [0, 0, -3]), (4.0, [0, 0, 0]))},
        "ucho_right": {"rotation": keys((0, [0, 0, 0]), (1.8, [0, 0, 0]), (1.9, [0, 0, 18]), (2.05, [0, 0, 0]), (4.0, [0, 0, 0]))},
        "ucho_left": {"rotation": keys((0, [0, 0, 0]), (3.3, [0, 0, 0]), (3.4, [0, 0, -18]), (3.55, [0, 0, 0]), (4.0, [0, 0, 0]))},
    })
    m.anim("animation.kot.ogon", 3.0, {
        "ogon1": {"rotation": [(0, [0, "math.sin(query.life_time * 120) * 9", 0])]},
        "ogon2": {"rotation": [(0, ["math.sin(query.life_time * 60) * 4", "math.sin(query.life_time * 120 - 45) * 12", 0])]},
        "ogon3": {"rotation": [(0, [0, "math.sin(query.life_time * 120 - 90) * 14", 0])]},
        "ogon4": {"rotation": [(0, [0, "math.sin(query.life_time * 120 - 135) * 16", 0])]},
        "powieki": {"scale": keys((0, [1, 0.01, 1]), (2.35, [1, 0.01, 1]), (2.45, [1, 1, 1]), (2.55, [1, 1, 1]), (2.65, [1, 0.01, 1]), (3.0, [1, 0.01, 1]))},
    })
    m.anim("animation.kot.walk", WALK, {
        "dzwonek": {"rotation": [(0, ["math.sin(query.anim_time * 654.5) * 22", 0, "math.cos(query.anim_time * 654.5) * 10"])]},
        "ogon1": {"rotation": [(0, [-12, 0, 0])]},
        "head": {"rotation": keys((0, [0, 0, 3]), (WALK / 2, [0, 0, -3]), (WALK, [0, 0, 3]))},
    })
    m.anim("animation.kot.attack", 0.4, {
        "arm_right": {"rotation": keys((0, [0, 0, 0]), (0.08, [-130, 0, 30]), (0.2, [-60, 0, -10]), (0.4, [0, 0, 0]))},
        "ucho_right": {"rotation": keys((0, [0, 0, 0]), (0.1, [0, 0, 25]), (0.4, [0, 0, 0]))},
        "ucho_left": {"rotation": keys((0, [0, 0, 0]), (0.1, [0, 0, -25]), (0.4, [0, 0, 0]))},
    }, loop="once")
    return m.save(out)


# ================================================================= KOSMONAUTA

def build_astronaut(out):
    m = Model("astronauta", "Kosmonauta", 256, 256)
    suit = Mat(pal("f2f2ee", "e6e7e3", "d8dad6", "fbfbf8"), [4, 3, 2, 1], seed=51, grad=(0, 34, -0.18, 0.05),
               bevel=(0.16, -0.28), fx=fx_folds(4, -0.07))
    gray = Mat(pal("8a909a", "7c828c", "979da6"), seed=52, bevel=(0.2, -0.3))
    darkg = Mat(pal("4a505a", "40454e"), seed=53)
    orange = Mat(pal("f08a24", "e07a18", "f59a3c"), seed=54, bevel=(0.2, -0.25))
    glove = Mat(pal("6f86a6", "647a98", "7b92b0"), seed=56)

    def refl(p, n, f, c, r):
        s = p[0] * 0.9 + p[1]
        if abs(s - 31.0) < 0.55 or abs(s - 32.6) < 0.3:
            return tone(c, 0.65)
        return c
    visor = Mat(pal("f2bd3f"), seed=55, flat=True, bevel=None, grad=(25.5, 31, -0.45, 0.25), fx=refl)

    m.part("body", "body", None, (0, 12, 0))

    def side_stripe(F):
        if F.face in ("east", "west"):
            F.wrect(-0.6, 12, 0.6, 24, C("f08a24"))
    m.box((-4, 12, -2.5), (4, 24, 2.5), suit, {"sides": side_stripe})

    def panel(F):
        F.wrect(-2.1, 19.2, 0.2, 20.8, C("1d6a86"))
        F.wrect(-1.8, 19.8, -0.6, 20.2, C("7fe6ff"))
        for x, y, c in ((1.0, 20.0, "ff4d5e"), (1.0, 18.6, "4ade80"), (-1.5, 17.6, "facc15"), (0.0, 17.6, "60a5fa")):
            F.wpx(x, y, C(c))
    m.box((-2.6, 16.8, -3.6), (2.6, 21.2, -2.5), gray, {"north": panel})
    m.box((-4.5, 12, -3), (4.5, 13.5, 3), gray)
    m.box((-1, 12.2, -3.3), (1, 13.3, -3.0), darkg)
    m.box((-3.2, 23.2, -3.2), (3.2, 24.6, 3.2), gray)
    m.box((2.6, 19.6, -3.2), (4.6, 20.4, -2.4), darkg)
    m.box((4.1, 19.6, -2.4), (4.8, 20.4, 2.8), darkg)
    m.rbox((-4, 13, 2.5), (4, 23.5, 6), suit, r=0.8)
    sym(lambda sx, s: (m.box(*X(sx, (1.2, 14, 6), (3.4, 22.5, 7.4)), suit),
                       m.box(*X(sx, (1.0, 17.5, 5.9), (3.6, 18.5, 7.6)), orange)))
    m.box((-3, 23.5, 3), (3, 24.1, 5.5), darkg)

    m.part("head", "head", "body", (0, 24, 0))
    m.rbox((-4.5, 24, -4.5), (4.5, 33, 4.5), suit, r=1)
    m.box((-3.8, 25.4, -4.9), (3.8, 31.6, -4.5), gray)
    m.box((-3.3, 25.9, -5.25), (3.3, 31.1, -4.9), visor)
    sym(lambda sx, s: m.box(*X(sx, (4.5, 28, -1.5), (5.2, 30, 0.5)), gray))
    m.box((-4.3, 32, 1.2), (-3.7, 36.5, 1.8), gray)
    m.part("lampki_glow", "static", "head", (0, 29, -1.7), glow=True)
    sym(lambda sx, s: m.box(*X(sx, (4.6, 28.4, -1.9), (5.1, 29.6, -1.5)), solid("fff4c2", bevel=False)))
    m.part("lampka_glow", "static", "head", (-4, 37, 1.5), glow=True)
    m.box((-4.5, 36.5, 1), (-3.5, 37.5, 2), solid("ff4d5e", bevel=(0.3, -0.2)))

    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (5 * sx, 22, 0))

        def flag(F):
            if F.face == ("east" if sx > 0 else "west"):
                F.wrect(-1.4, 19.4, 1.4, 21.2, C("f4f4f4"))
                F.wrect(-1.4, 19.4, 1.4, 20.3, C("dc2626"))
        m.box(*X(sx, (4, 13.5, -2), (8, 24, 2)), suit, {"sides": flag})
        m.box(*X(sx, (3.8, 21.5, -2.3), (8.2, 22.3, 2.3)), orange)
        m.box(*X(sx, (3.8, 17, -2.3), (8.2, 18, 2.3)), gray)
        m.box(*X(sx, (3.7, 11.5, -2.35), (8.3, 14.3, 2.35)), glove)
        m.box(*X(sx, (3.5, 13.9, -2.6), (8.5, 14.8, 2.6)), orange)
    sym(arm)

    def leg(sx, side):
        m.part(f"leg_{side}", f"leg_{side}", "body", (2 * sx, 12, 0))
        m.box(*X(sx, (0, 3, -2.1), (4, 12, 2.1)), suit)
        m.box(*X(sx, (-0.2, 6, -2.6), (4.2, 8, -1.8)), gray)
        m.box(*X(sx, (-0.3, 0, -3.2), (4.3, 3.2, 2.4)), gray)
        m.box(*X(sx, (-0.4, 0, -3.3), (4.4, 0.8, 2.5)), darkg)
        m.box(*X(sx, (-0.35, 2.4, -3.25), (4.35, 2.9, 2.45)), orange)
    sym(leg)

    m.anim("animation.astronauta.idle", 4.0, {
        "body": {"position": keys((0, [0, 0, 0]), (2.0, [0, 0.3, 0]), (4.0, [0, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (2.0, [-3, 4, 0]), (4.0, [0, 0, 0]))},
    })
    m.anim("animation.astronauta.lampka", 1.2, {
        "lampka_glow": {"scale": [(0, [1, 1, 1], "step"), (0.25, [0.01, 0.01, 0.01], "step"), (1.2, [0.01, 0.01, 0.01], "step")]},
    })
    m.anim("animation.astronauta.walk", WALK, {
        "body": {"position": keys((0, [0, 0, 0]), (WALK / 4, [0, 0.4, 0]), (WALK / 2, [0, 0, 0]), (3 * WALK / 4, [0, 0.4, 0]), (WALK, [0, 0, 0]))},
    })
    return m.save(out)


# ================================================================= CIEN (NINJA)

def build_ninja(out):
    m = Model("cien", "Cień", 256, 256)
    cloth = Mat(pal("2a2d3e", "242737", "31354a", "1f2230"), [4, 3, 2, 1], seed=61, grad=(0, 34, -0.12, 0.10),
                bevel=(0.14, -0.26), fx=fx_folds(3, -0.1))
    cloth_d = cloth.but(seed=66, grad=(0, 34, -0.3, -0.1))
    purple = Mat(pal("8a4fff", "7a40ee", "9d66ff"), seed=62, bevel=(0.25, -0.25))
    wrap = Mat(pal("b8ad98", "a89d88", "c7bda9"), seed=63,
               fx=lambda p, n, f, c, r: tone(c, -0.28) if int(p[1] * 2 + (p[0] if n[0] == 0 else p[2])) % 3 == 0 else c)
    metal = Mat(pal("c9ced6", "b7bdc7", "dde1e7"), seed=64, bevel=(0.3, -0.3))
    armor = Mat(pal("3a3f52", "343849", "41475c"), seed=67, bevel=(0.25, -0.3))
    lacquer = Mat(pal("1b1b22", "23232c"), seed=68, bevel=(0.2, -0.2))
    leather = Mat(pal("5a3a22", "4d3119", "66442a"), seed=65)
    hilt = Mat(pal("7a40ee"), flat=True, fx=lambda p, n, f, c, r: C("15121a") if int(p[1] * 2 + p[0] * 2) % 3 == 0 else c)
    strap_c = C("4d3119")

    m.part("body", "body", None, (0, 12, 0))

    def gi(F):
        F.where(lambda p: abs(abs(p[0]) - (24 - p[1]) * 0.55) < 0.5 and p[1] > 18.5, C("4a4f6b"))
        F.where(lambda p: abs(p[0] - (p[1] - 18)) < 0.8 and 13 < p[1] < 23.5, strap_c)
    m.box((-4, 12, -2), (4, 24, 2), cloth, {"north": gi, "south": lambda F: F.where(lambda p: abs(p[0] - (p[1] - 18)) < 0.8, strap_c)})
    m.box((-4.5, 13, -2.5), (4.5, 15, 2.5), purple)
    m.box((-3.2, 12.2, -3.3), (-1.2, 14.8, -2.5), purple)
    m.box((-3, 9.6, -3.2), (-2.2, 12.2, -2.8), purple)
    m.box((-1.9, 10.2, -3.2), (-1.1, 12.2, -2.8), purple)
    # katana na plecach (skos 45 stopni)
    o = (0, 18, 2.65)
    R = ("z", -45, o)
    m.box((-0.75, 9, 2.15), (0.75, 21, 3.15), lacquer, rot=R)
    m.box((-0.8, 9, 2.1), (0.8, 10, 3.2), metal, rot=R)
    m.box((-1.6, 21, 1.9), (1.6, 21.6, 3.4), Mat(pal("b58b2a", "c99a33"), seed=69), rot=R)
    m.box((-0.6, 21.6, 2.2), (0.6, 26, 3.1), hilt, rot=R)
    m.box((-0.7, 26, 2.15), (0.7, 26.6, 3.15), metal, rot=R)

    m.part("head", "head", "body", (0, 24, 0))

    def mask(F):
        F.wrect(-3.5, 28, 3.5, 30, C("e0b48c"))
        F.wrect(-3.5, 29.5, 3.5, 30, C("c99a72"))
        F.wrect(1, 28, 3, 29, C("15121a"))
        F.wrect(-3, 28, -1, 29, C("15121a"))
    m.box((-4, 24, -4), (4, 32, 4), cloth, {"north": mask})
    m.box((-4.3, 24, -4.3), (4.3, 27.4, 4.3), cloth_d, {"north": lambda F: [F.wrect(-4.3, y, 4.3, y + 0.5, C("181a25")) for y in (25, 26.4)]})
    m.box((-4.5, 30, -4.5), (4.5, 31.2, 4.5), purple)
    m.box((-1.6, 29.9, -4.85), (1.6, 31.3, -4.5), armor, {"north": lambda F: (F.wrect(-1.6, 29.9, 1.6, 31.3, C("6b7288")), F.wpx(-0.5, 30.2, C("c49bff")))})
    m.box((-0.8, 29.6, 4.5), (0.8, 31.6, 5.2), purple)
    m.part("oczy_glow", "static", "head", (0, 28.6, -4.1), glow=True)
    sym(lambda sx, s: m.box(*X(sx, (1.2, 28.2, -4.2), (2.6, 28.9, -4.0)), solid("c49bff", bevel=False)))
    m.part("opaska", "static", "head", (0, 30.6, 5))
    m.box((-1.4, 25, 4.9), (-0.6, 30.6, 5.3), purple)
    m.box((0.4, 24.4, 4.9), (1.2, 30.4, 5.3), purple)

    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (5 * sx, 22, 0))
        m.box(*X(sx, (4, 16, -2), (8, 24, 2)), cloth)
        m.box(*X(sx, (3.8, 12, -2.2), (8.2, 16.5, 2.2)), wrap)
        m.box(*X(sx, (4, 11.4, -2.05), (8, 12.4, 2.05)), cloth_d)
        if sx < 0:
            m.box((-9, 22, -2.8), (-3.6, 24.8, 2.8), armor, {"sides": frame_deco(C("8a4fff"), rows=(-1,))})
            m.box((-9.3, 20.5, -2.6), (-4.2, 22.3, 2.6), armor, {"sides": frame_deco(C("8a4fff"), rows=(-1,))})
        else:
            m.box((8.2, 13, -1.5), (8.6, 15.5, 1.5), metal)
    sym(arm)

    def leg(sx, side):
        m.part(f"leg_{side}", f"leg_{side}", "body", (2 * sx, 12, 0))
        m.box(*X(sx, (-0.15, 5, -2.15), (4.15, 12, 2.15)), cloth)
        m.box(*X(sx, (0, 1.5, -2.05), (4, 5.5, 2.05)), wrap)
        m.box(*X(sx, (-0.1, 0, -3), (4.1, 1.6, 2.1)), cloth_d, {"up": lambda F: F.wrect(1.0 * sx if sx > 0 else -1.5, -3, 1.5 if sx > 0 else -1.0, -1.5, C("0f1018"))})
        if sx > 0:
            m.box((4.1, 7, -1.6), (5, 10, 1.4), leather)

            def star(F):
                F.where(lambda p: not ((abs(p[1] - 8.7) < 0.6 or abs(p[2] + 0.2) < 0.6) or abs(p[1] - 8.7) + abs(p[2] + 0.2) < 1.3), CLEAR)
            m.box((5, 7.6, -1.3), (5.25, 9.8, 0.9), metal, {"east": star, "west": star}, faces=("east", "west"))
    sym(leg)

    m.anim("animation.cien.idle", 3.0, {
        "body": {"scale": keys((0, [1, 1, 1]), (1.5, [1.01, 1.012, 1.01]), (3.0, [1, 1, 1]))},
    })
    m.anim("animation.cien.opaska", 2.0, {
        "opaska": {"rotation": [(0, ["18 + math.sin(query.life_time * 200) * 7", 0, "math.sin(query.life_time * 130) * 6"])]},
    })
    m.anim("animation.cien.walk", WALK, {
        "opaska": {"rotation": [(0, ["40 + math.sin(query.anim_time * 1309) * 10", 0, 0])]},
    })
    m.anim("animation.cien.attack", 0.35, {
        "arm_right": {"rotation": keys((0, [0, 0, 0]), (0.07, [-140, -20, 30]), (0.18, [-40, 30, -10]), (0.35, [0, 0, 0]))},
        "body": {"rotation": keys((0, [0, 0, 0]), (0.07, [0, -20, 0]), (0.18, [0, 22, 0]), (0.35, [0, 0, 0]))},
        "opaska": {"rotation": keys((0, [0, 0, 0]), (0.15, [35, 0, 15]), (0.35, [0, 0, 0]))},
    }, loop="once")
    return m.save(out)


# ================================================================= MOBY

def sparks(m, spots, colors=("fffbe0", "ffe066", "ffffff")):
    """Iskry/czastki: male swiecace kostki w biezacej czesci."""
    for k, p in enumerate(spots):
        s = 0.7 if k % 3 else 0.9
        m.box((p[0] - s / 2, p[1] - s / 2, p[2] - s / 2), (p[0] + s / 2, p[1] + s / 2, p[2] + s / 2),
              solid(colors[k % len(colors)], bevel=False))


def build_creeper(out):
    m = Model("creeper", "Creeper", 256, 256, scale=1.15)
    green = Mat(pal("5fbe4c", "4fa63f", "72d05b", "41913a", "8ade72", "367a2e", "a7e893", "c6d8bd"), [6, 6, 4, 3, 2, 2, 1, 1],
                seed=71, grad=(0, 26, -0.22, 0.06), bevel=(0.1, -0.22))
    flat = green.but(bevel=None)
    toe = Mat(pal("2f6a28", "285c22", "3a7a31"), seed=72)
    hole = C("0b110a")

    m.part("body", "body", None, (0, 0, 0))
    m.box((-4, 6, -2), (4, 18, 2), green)
    m.box((-3, 9, -2.35), (3, 15, -2), flat)
    m.box((-3, 9, 2), (3, 15, 2.35), flat)
    m.part("head", "head", "body", (0, 18, 0))
    m.box((-4, 18, -3), (4, 26, 4), green, {"north": lambda F: F.rect(0, 0, F.w, F.h, hole)})
    m.plate(-4, 26, -4, -3, ["########", "########", "#..##..#", "#..##..#", "###..###", "##....##", "##....##", "##.##.##"],
            {"#": flat})

    def leg(name, role, x0, z0):
        m.part(name, role, "body", (x0 + 2, 6, z0 + 2))
        m.box((x0, 0, z0), (x0 + 4, 6, z0 + 4), green, {"sides": lambda F: F.wtone(-20, 0, 20, 1, -0.3)})
        for k in range(3):
            m.box((x0 + 0.3 + k * 1.3, 0, z0 - 0.7), (x0 + 1.1 + k * 1.3, 1, z0 + 0.3), toe)
    leg("leg_right", "leg_right", 0, -6)
    leg("leg_left", "leg_left", -4, -6)
    leg("noga_tyl_prawa", "static", 0, 2)
    leg("noga_tyl_lewa", "static", -4, 2)

    m.part("iskry_glow", "static", "body", (0, 16, 0), glow=True)
    sparks(m, [(5.2, 22, -3), (-5.6, 19, 1), (4.6, 13, 3), (-4.8, 25, -2.5), (0.5, 27.6, 2), (5.6, 9.5, -1),
               (-5.2, 11.5, -3), (2.5, 28.2, -3.5), (-2.8, 7.5, 3.2)])

    gait = lambda a: keys((0, [a, 0, 0]), (0.3, [-a, 0, 0]), (0.6, [a, 0, 0]))
    m.anim("animation.creeper.walk", 0.6, {
        "leg_right": {"rotation": gait(30)}, "noga_tyl_lewa": {"rotation": gait(30)},
        "leg_left": {"rotation": gait(-30)}, "noga_tyl_prawa": {"rotation": gait(-30)},
        "head": {"rotation": keys((0, [0, 0, 2.5]), (0.3, [0, 0, -2.5]), (0.6, [0, 0, 2.5]))},
        "body": {"rotation": keys((0, [0, 0, -1.5]), (0.3, [0, 0, 1.5]), (0.6, [0, 0, -1.5]))},
    })
    m.anim("animation.creeper.idle", 3.0, {
        "head": {"rotation": keys((0, [0, 0, 0]), (1.5, [3, 6, 0]), (3.0, [0, 0, 0]))},
        "body": {"scale": keys((0, [1, 1, 1]), (1.5, [1.02, 1.03, 1.02]), (3.0, [1, 1, 1]))},
    })
    m.anim("animation.creeper.iskry", 1.0, {"iskry_glow": {"scale": [(0, [0.01, 0.01, 0.01])]}})
    m.anim("animation.creeper.attack", 0.7, {
        "body": {"scale": [(0, [1, 1, 1]), (0.12, [1.16, 1.1, 1.16], "catmullrom"), (0.22, [1.06, 1.04, 1.06], "catmullrom"),
                           (0.36, [1.24, 1.16, 1.24], "catmullrom"), (0.7, [1, 1, 1], "catmullrom")],
                 "position": [(0, ["math.sin(query.anim_time * 4200) * 0.35", 0, "math.cos(query.anim_time * 3800) * 0.35"])]},
        "iskry_glow": {"scale": [(0, [1, 1, 1], "step"), (0.06, [100, 100, 100], "step"), (0.5, [1, 1, 1], "step")],
                       "rotation": [(0, [0, "query.anim_time * 400", 0])]},
    }, loop="once")
    # przysiad: caly creeper sie splaszcza; tulow i glowa w tej animacji wylaczaja wbudowane pochylenie tulowia,
    # ktore odrywalo przednie nogi (tylne sa jego dziecmi). 1.8 px znosi opuszczenie calej postaci przy kucaniu.
    m.anim("animation.creeper.sneak", 1.0, {
        "body": {"position": [(0, [0, 1.8, 0])], "scale": [(0, [1.06, 0.82, 1.06])]},
        "head": {"rotation": [(0, [0, 0, 0])]},
        "leg_right": {"rotation": [(0, [-12, 0, 0])]}, "leg_left": {"rotation": [(0, [-12, 0, 0])]},
        "noga_tyl_prawa": {"rotation": [(0, [12, 0, 0])]}, "noga_tyl_lewa": {"rotation": [(0, [12, 0, 0])]},
    })
    # zbroja: cztery krotkie nogi zamiast dwoch dlugich
    for side, s, front, back in (("right", 1, "leg_right", "noga_tyl_prawa"), ("left", -1, "leg_left", "noga_tyl_lewa")):
        for part, z in ((front, -6), (back, 2)):
            x1, x2 = sorted((s * 0.05, s * 4.4))
            m.armor("leg_" + side, part, (x1, 1.5, z - 0.4), (x2, 6.4, z + 4.4))
            x1, x2 = sorted((s * 0.02, s * 4.8))
            m.armor("boot_" + side, part, (x1, -0.1, z - 0.9), (x2, 3.6, z + 4.8))
    return m.save(out)


def build_zombie(out):
    m = Model("zombie", "Zombie", 256, 256)
    skin = Mat(pal("5f9d4a", "4f8a3e", "6aab53", "44783a", "77b25f", "3d6b33"), [5, 4, 2, 2, 1, 1], seed=81, grad=(0, 32, -0.18, 0.06),
               bevel=(0.1, -0.22), fx=lambda p, n, f, c, r: mix(c, C("4a5a2a"), 0.5) if r < 0.07 else c)
    flat = skin.but(bevel=None)
    hair = Mat(pal("3e6a32", "355d2b", "48773a"), seed=82, bevel=None)
    shirt = Mat(pal("2e9aa6", "288893", "37aab6", "1f747e"), [4, 4, 2, 2], seed=83, grad=(12, 24, -0.2, 0.06), fx=fx_folds(3, -0.12))
    pants = Mat(pal("4646a8", "3c3c94", "5050b8", "35357f"), seed=84, grad=(0, 12, -0.2, 0.05), fx=fx_folds(2, -0.1))
    shoe = Mat(pal("5a5a5a", "4b4b4b", "666666"), seed=85)
    bone = Mat(pal("e8e4d6", "d6d1c0"), seed=86)
    teeth = solid("cfc79a", bevel=False)
    nail = Mat(pal("2a3d24", "33492c"), seed=87)
    rope = Mat(pal("7a5a32", "6b4e2b"), seed=88, fx=lambda p, n, f, c, r: tone(c, -0.25) if int(p[0] + p[2]) % 2 else c)

    def torn(F):
        for i in range(F.w):
            if ihash(F.x, i, 9) < 0.45:
                F.px(i, F.h - 1, CLEAR)

    m.part("body", "body", None, (0, 12, 0))

    def shirt_front(F):
        F.wrect(1, 17, 3.5, 21, C("5f9d4a"))
        for y in (17.5, 19, 20.5):
            F.wrect(1, y, 3.5, y + 0.5, C("d6d1c0"))
        F.wrect(-3, 14, -1, 15, C("5f9d4a"))
        F.wrect(-2.5, 22.5, 2.5, 24, C("1f747e"))
    m.box((-4, 12, -2), (4, 24, 2), shirt, {"north": shirt_front})
    m.box((-3.5, 10.4, -2.25), (-1.5, 12, -2.05), shirt, {"north": torn, "south": torn})
    m.box((1, 10.9, -2.25), (3, 12, -2.05), shirt, {"north": torn, "south": torn})
    m.box((-1, 10.7, 2.05), (2, 12, 2.25), shirt, {"north": torn, "south": torn})
    m.box((-4.25, 12, -2.25), (4.25, 12.8, 2.25), rope)
    m.box((-2, 23.6, -2), (2, 24.4, 2), skin)

    m.part("head", "head", "body", (0, 24, 0))

    def inner(F):
        F.rect(0, 0, F.w, F.h, C("1d2a1b"))
        F.wrect(1.5, 28.5, 2.5, 29.5, C("b8d43a"))
        F.wrect(-2.5, 28.5, -1.5, 29.5, C("b8d43a"))
        F.wrect(-2, 24, 2, 26.5, C("2a0f0f"))
    m.box((-4, 24, -3.5), (4, 32, 4), skin, {"north": inner, "up": lambda F: F.where(lambda p: True, lambda p, o: mix(o, C("3e6a32"), 0.85))})
    m.plate(-4, 32, -4, -3.5, ["hhhhhhhh", "h######h", "#..##..#", "#..###.#", "########", "##....##"], {"#": flat, "h": hair})
    for frm, to in [((-3, 32, -2), (-1, 33, 1)), ((0, 32, -4), (3, 32.8, -1)), ((1, 32, 1), (4, 33.4, 3)), ((-4, 31, 1), (-3.4, 32.6, 3))]:
        m.box(frm, to, hair)
    m.part("szczeka", "static", "head", (0, 26, -3.5))
    m.plate(-4, 26, -4, -3.5, ["#t.tt.t#", "########"], {"#": flat, "t": teeth})

    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (5 * sx, 22, 0))
        m.box(*X(sx, (4, 12, -2), (8, 24, 2)), skin)
        m.box(*X(sx, (3.8, 18.5, -2.2), (8.2, 24.2, 2.2)), shirt, {"sides": torn})
        if sx > 0:
            m.box((5.4, 13.5, -2.6), (6.6, 15.2, -2.0), bone)
        for k in range(3):
            x = 4.3 + k * 1.25
            m.box(*X(sx, (x, 11, -2.1), (x + 0.8, 12, -1.3)), nail)
    sym(arm)

    def leg(sx, side):
        m.part(f"leg_{side}", f"leg_{side}", "body", (2 * sx, 12, 0))
        knee = (1, 3.5) if sx > 0 else (-3.5, -1)
        m.box(*X(sx, (0, 2, -2), (4, 12, 2)), pants, {"north": lambda F: F.wrect(knee[0], 6, knee[1], 7.5, C("5f9d4a"))})
        m.box(*X(sx, (-0.2, 2, -2.2), (4.2, 3.2, 2.2)), pants, {"sides": torn})
        if sx > 0:
            m.box((-0.2, 0, -3), (4.2, 2, 2.2), shoe)
            m.box((0.3, 0, -3.4), (3.7, 1, -2.9), shoe)
        else:
            m.box((-4, 0, -3), (0, 1.6, 2), skin)
            for k in range(3):
                m.box((-3.7 + k * 1.2, 0, -3.6), (-2.9 + k * 1.2, 0.8, -3), nail)
    sym(leg)

    m.anim("animation.zombie.rece", 2.0, {
        "arm_right": {"rotation": [(0, ["-84 + math.sin(query.life_time * 110) * 3", 0, "2 + math.cos(query.life_time * 90) * 2"])]},
        "arm_left": {"rotation": [(0, ["-84 - math.sin(query.life_time * 110) * 3", 0, "-2 - math.cos(query.life_time * 90) * 2"])]},
        "szczeka": {"rotation": [(0, ["math.max(0, math.sin(query.life_time * 70)) * 14", 0, 0])]},
    })
    sway = lambda a: keys((0, [0, 0, a]), (0.5, [0, 0, -a]), (1.0, [0, 0, a]))
    step = lambda a: keys((0, [a, 0, 0]), (0.5, [-a, 0, 0]), (1.0, [a, 0, 0]))
    m.anim("animation.zombie.walk", 1.0, {
        "leg_right": {"rotation": step(30)}, "leg_left": {"rotation": step(-30)},
        "arm_right": {"rotation": [(0, [0, 0, 0])]}, "arm_left": {"rotation": [(0, [0, 0, 0])]},
        "head": {"rotation": sway(6)}, "body": {"rotation": sway(-3)},
    })
    m.anim("animation.zombie.idle", 4.0, {
        "head": {"rotation": keys((0, [0, 0, 0]), (1.4, [4, 0, 7]), (2.6, [2, -8, -3]), (4.0, [0, 0, 0]))},
    })
    m.anim("animation.zombie.attack", 0.5, {
        "arm_right": {"rotation": keys((0, [0, 0, 0]), (0.15, [-30, 0, 0]), (0.5, [0, 0, 0]))},
        "arm_left": {"rotation": keys((0, [0, 0, 0]), (0.2, [-24, 0, 0]), (0.5, [0, 0, 0]))},
        "szczeka": {"rotation": keys((0, [0, 0, 0]), (0.12, [28, 0, 0]), (0.5, [0, 0, 0]))},
    }, loop="once")
    return m.save(out)


def build_skeleton(out):
    m = Model("szkielet", "Szkielet", 256, 256)
    bone = Mat(pal("e2e2dc", "d2d2cb", "c6c6bf", "efefea", "b5b5ad"), [5, 4, 3, 2, 1], seed=91, grad=(0, 32, -0.2, 0.06),
               bevel=(0.14, -0.26), fx=lambda p, n, f, c, r: tone(c, -0.35) if r < 0.05 else c)
    flat = bone.but(bevel=None)
    bone_d = bone.but(seed=92, grad=(0, 32, -0.35, -0.12))
    teeth = solid("f4f2e6", bevel=False)
    leather = Mat(pal("6e4629", "603c23", "7c5232"), seed=93, fx=fx_folds(3, -0.12))
    shaft = solid("9a7a4e", bevel=False)
    feather = Mat(pal("f2f2f2", "d94141"), [2, 1], seed=94, bevel=False)

    m.part("body", "body", None, (0, 12, 0))
    for k in range(6):
        y = 12.6 + 1.9 * k
        m.box((-0.8, y, 0.3), (0.8, y + 1.4, 1.8), bone_d)
    m.box((-3.8, 12, -1.4), (3.8, 13.6, 1.4), bone)
    sym(lambda sx, s: m.box(*X(sx, (1.2, 13.2, -1.2), (3.8, 15, 1.0)), bone))
    for k, y in enumerate((22.2, 20.4, 18.6, 16.8)):
        w = 3.8 - k * 0.15

        def rib(sx, s, y=y, w=w):
            m.box(*X(sx, (0.6, y, -2.1), (w, y + 1, -1.4)), bone)
            m.box(*X(sx, (w - 0.7, y, -1.4), (w, y + 1, 1.3)), bone)
            m.box(*X(sx, (0.8, y, 1.0), (w - 0.7, y + 1, 1.6)), bone_d)
        sym(rib)
    m.box((-0.6, 16.6, -2.25), (0.6, 23.4, -1.6), bone)
    m.box((-4, 23.2, -0.8), (4, 24.2, 0.8), bone)
    m.box((-0.8, 23.8, -0.2), (0.8, 25.4, 1.4), bone_d)
    q = ("z", 22.5, (2, 17.5, 2.8))
    m.box((0.5, 13, 1.8), (3.5, 22, 3.8), leather, rot=q)
    for x, h in ((1.0, 4.2), (1.9, 3.4), (2.8, 3.8)):
        m.box((x, 22, 2.5), (x + 0.4, 22 + h, 2.9), shaft, rot=q)
        m.box((x - 0.25, 21.4 + h, 2.45), (x + 0.65, 22.4 + h, 2.95), feather, rot=q)

    m.part("head", "head", "body", (0, 24, 0))
    m.box((-4, 26, -3.4), (4, 32, 4), bone, {"north": lambda F: F.rect(0, 0, F.w, F.h, C("141414"))})
    m.box((-3.8, 25, -3), (3.8, 26, 3.6), bone_d)
    m.plate(-4, 32, -4, -3.4, ["########", "########", "#..##..#", "#..##..#", "###..###", "#t.tt.t#"], {"#": flat, "t": teeth})
    m.part("zuchwa", "static", "head", (0, 26, 0.5))
    m.box((-3.5, 24, -4), (3.5, 26, 3), bone, {"north": lambda F: [F.px(i, 0, C("f4f2e6")) for i in range(1, F.w - 1, 2)]})

    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (5 * sx, 22, 0))
        m.box(*X(sx, (4, 22, -1.2), (6.4, 24.2, 1.2)), bone)
        m.box(*X(sx, (4.45, 18, -0.75), (5.95, 22, 0.75)), bone)
        m.box(*X(sx, (4.2, 17, -1), (6.2, 18.5, 1)), bone_d)
        m.box(*X(sx, (4.45, 13, -0.75), (5.95, 17, 0.75)), bone)
        m.box(*X(sx, (4.2, 12, -1), (6.2, 13.2, 1)), bone_d)
        for k in range(3):
            x = 4.3 + k * 0.65
            m.box(*X(sx, (x, 10.6, -0.8), (x + 0.45, 12, -0.2)), bone)
    sym(arm)

    def leg(sx, side):
        m.part(f"leg_{side}", f"leg_{side}", "body", (2 * sx, 12, 0))
        m.box(*X(sx, (1.25, 7, -0.75), (2.75, 12, 0.75)), bone)
        m.box(*X(sx, (1.0, 6, -1), (3.0, 7.5, 1)), bone_d)
        m.box(*X(sx, (1.25, 1.5, -0.75), (2.75, 6, 0.75)), bone)
        m.box(*X(sx, (0.8, 0, -2.6), (3.2, 1.5, 1)), bone)
    sym(leg)

    m.anim("animation.szkielet.idle", 3.2, {
        "head": {"rotation": keys((0, [0, 0, 0]), (0.8, [-4, 14, 3]), (1.6, [0, 0, 0]), (2.4, [-4, -14, -3]), (3.2, [0, 0, 0]))},
    })
    m.anim("animation.szkielet.klekot", 2.4, {
        "zuchwa": {"rotation": [(0, [0, 0, 0], "step"), (1.6, [10, 0, 0], "step"), (1.7, [0, 0, 0], "step"), (1.8, [10, 0, 0], "step"),
                                (1.9, [0, 0, 0], "step"), (2.0, [8, 0, 0], "step"), (2.1, [0, 0, 0], "step"), (2.4, [0, 0, 0], "step")]},
    })
    m.anim("animation.szkielet.attack", 0.4, {
        "head": {"rotation": keys((0, [0, 0, 0]), (0.1, [-10, 0, 0]), (0.4, [0, 0, 0]))},
        "zuchwa": {"rotation": keys((0, [0, 0, 0]), (0.1, [22, 0, 0]), (0.4, [0, 0, 0]))},
    }, loop="once")
    return m.save(out)


def build_enderman(out):
    import math
    m = Model("enderman", "Enderman", 256, 256)
    black = Mat(pal("161616", "1b1b1b", "121212", "201e24", "1d1822", "2a1f33"), [6, 5, 4, 2, 2, 1], seed=101, bevel=(0.16, -0.1),
                fx=lambda p, n, f, c, r: mix(c, C("3b2450"), 0.6) if r < 0.06 else c)
    jointm = black.but(seed=102, bevel=(0.25, -0.05))
    purple = Mat(pal("e079fa", "cc55ff", "f3b8ff"), [3, 2, 1], seed=103, bevel=False)

    m.part("body", "body", None, (0, 24, 0))
    m.box((-4, 24, -2), (4, 36, 2), black, {"north": lambda F: [F.wrect(-3, y, 3, y + 0.5, C("232027")) for y in (27, 29, 31)]})
    m.box((-3.4, 35.4, -1.6), (3.4, 36.6, 1.6), jointm)

    m.part("head", "head", "body", (0, 36, 0))
    m.box((-4, 37, -4), (4, 44, 4), black, {"down": lambda F: F.rect(0, 0, F.w, F.h, C("2a0f33"))})
    m.part("szczeka", "static", "head", (0, 37, 0))
    m.box((-3.9, 35.6, -3.9), (3.9, 37, 3.9), black, {"up": lambda F: F.rect(0, 0, F.w, F.h, C("2a0f33"))})
    m.part("oczy_glow", "static", "head", (0, 39.5, -4.1), glow=True)

    def eye(F):
        F.rect(0, 0, F.w, F.h, C("cc55ff"))
        F.rect(1, 0, F.w - 2, F.h, C("f3b8ff"))
    sym(lambda sx, s: m.box(*X(sx, (0.8, 39, -4.25), (3.6, 40, -4.0)), purple, {"north": eye}))

    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (5 * sx, 35, 0))
        m.box(*X(sx, (4, 22, -1), (6, 36, 1)), black)
        m.box(*X(sx, (3.85, 21, -1.15), (6.15, 22.2, 1.15)), jointm)
        m.box(*X(sx, (4.1, 9, -0.9), (5.9, 21, 0.9)), black)
        m.box(*X(sx, (4, 7.6, -1), (6, 9, 1)), jointm)
        for frm, to in [((4.05, 5.8, -0.9), (4.55, 7.6, -0.4)), ((4.75, 5.3, -0.25), (5.25, 7.6, 0.25)), ((5.45, 5.8, 0.4), (5.95, 7.6, 0.9))]:
            m.box(*X(sx, frm, to), black)
    sym(arm)

    def leg(sx, side):
        m.part(f"leg_{side}", f"leg_{side}", "body", (1.75 * sx, 24, 0))
        m.box(*X(sx, (0.6, 13, -1), (2.9, 24, 1)), black)
        m.box(*X(sx, (0.5, 12, -1.15), (3.0, 13.2, 1.15)), jointm)
        m.box(*X(sx, (0.7, 1, -0.9), (2.8, 12, 0.9)), black)
        m.box(*X(sx, (0.5, 0, -1.8), (3.0, 1, 1.1)), jointm)
    sym(leg)

    for name, n0, r0 in (("czastki_glow", 0, 8.5), ("czastki2_glow", 1, 7)):
        m.part(name, "static", "body", (0, 24, 0), glow=True)
        pts = []
        for k in range(7):
            a = (k * 51 + n0 * 25) * math.pi / 180
            pts.append((math.cos(a) * r0, 6 + ((k * 13 + n0 * 7) % 34), math.sin(a) * r0))
        sparks(m, pts, colors=("cc55ff", "e08cff", "a030e0"))

    step = lambda a: keys((0, [a, 0, 0]), (0.6, [-a, 0, 0]), (1.2, [a, 0, 0]))
    m.anim("animation.enderman.walk", 1.2, {
        "leg_right": {"rotation": step(22)}, "leg_left": {"rotation": step(-22)},
        "arm_right": {"rotation": step(-16)}, "arm_left": {"rotation": step(16)},
    })
    m.anim("animation.enderman.idle", 2.4, {
        "head": {"rotation": keys((0, [0, 0, 0]), (1.2, [0, 0, 4]), (2.4, [0, 0, 0]))},
        "arm_right": {"rotation": keys((0, [0, 0, 2]), (1.2, [0, 0, 5]), (2.4, [0, 0, 2]))},
        "arm_left": {"rotation": keys((0, [0, 0, -2]), (1.2, [0, 0, -5]), (2.4, [0, 0, -2]))},
    })
    m.anim("animation.enderman.czastki", 8.0, {
        "czastki_glow": {"rotation": [(0, [0, "query.life_time * 40", 0])], "position": [(0, [0, "math.sin(query.life_time * 50) * 1.5", 0])]},
        "czastki2_glow": {"rotation": [(0, [0, "query.life_time * -55", 0])], "position": [(0, [0, "math.cos(query.life_time * 60) * 1.5", 0])]},
    })
    m.anim("animation.enderman.attack", 0.8, {
        "szczeka": {"position": keys((0, [0, 0, 0]), (0.1, [0, -1.8, 0]), (0.6, [0, -1.8, 0]), (0.8, [0, 0, 0]))},
        "head": {"position": [(0, ["math.sin(query.anim_time * 2400) * 0.5", "math.cos(query.anim_time * 2000) * 0.3", 0])],
                 "rotation": keys((0, [0, 0, 0]), (0.1, [-12, 0, 0]), (0.8, [0, 0, 0]))},
        "arm_right": {"rotation": keys((0, [0, 0, 0]), (0.2, [-40, 0, 14]), (0.8, [0, 0, 0]))},
        "arm_left": {"rotation": keys((0, [0, 0, 0]), (0.2, [-40, 0, -14]), (0.8, [0, 0, 0]))},
    }, loop="once")
    return m.save(out)


def build_golem(out):
    m = Model("golem", "Żelazny golem", 256, 256)
    iron = Mat(pal("d6d0c6", "c7c0b4", "bab2a5", "aaa294", "e3ddd3", "9c9487"), [6, 6, 4, 3, 2, 1], seed=111, grad=(0, 38, -0.2, 0.08),
               bevel=(0.16, -0.3), fx=lambda p, n, f, c, r: tone(c, -0.4) if r < 0.05 else c)
    iron_d = iron.but(seed=112, grad=(0, 38, -0.35, -0.1))
    vine = Mat(pal("3f7d2a", "4f9634", "2f6220", "5aa63c"), seed=113, bevel=(0.1, -0.15))
    leaf = Mat(pal("5aa63c", "6cbd47"), seed=114, bevel=False)
    riv = C("8c8478")

    def vines(spots):
        for (x, y0, y1, z0, z1) in spots:
            m.box((x, y0, z0), (x + 1, y1, z1), vine)

    m.part("body", "body", None, (0, 13, 0))
    m.box((-9, 18, -6), (9, 30, 5), iron)
    sym(lambda sx, s: m.box(*X(sx, (0.5, 24, -6.4), (8, 29.5, -6)), iron, {"north": rivets(riv, [(0, 0), (-1, 0), (0, -1), (-1, -1)])}))
    m.box((-6, 18.5, -6.3), (6, 23.5, -6), iron_d)
    m.box((-5, 13, -3), (5, 18, 3), iron)
    m.box((-6, 12, -3.5), (6, 14, 3.5), iron_d)
    vines([(-7, 19, 29.5, -6.7, -6.3), (5, 20.5, 29, -6.7, -6.3), (-2, 25, 30, 4.9, 5.3), (3, 19, 27, 4.9, 5.3)])
    for frm, to in [((-7.6, 26, -6.8), (-6.4, 27, -6.3)), ((-6.4, 22, -6.8), (-5.2, 23, -6.3)), ((5.6, 23, -6.8), (6.8, 24, -6.3)),
                    ((-2.6, 27, 5.2), (-1.4, 28, 5.6)), ((3.4, 21, 5.2), (4.6, 22, 5.6))]:
        m.box(frm, to, leaf)

    m.part("head", "head", "body", (0, 28, -2))

    def face(F):
        F.wrect(1.5, 32, 3.5, 33, C("2a1410"))
        F.wrect(-3.5, 32, -1.5, 33, C("2a1410"))
        F.wpx(2, 32, C("d23a24"))
        F.wpx(-3, 32, C("d23a24"))
        F.wrect(-2, 30, 2, 30.5, C("8a8274"))
    m.box((-4, 28, -7.5), (4, 38, 0.5), iron, {"north": face})
    m.box((-4.2, 33.4, -8.4), (4.2, 34.6, -7.4), iron_d)
    m.box((-1, 29, -9.5), (1, 33.5, -7.5), iron)
    m.box((-4.1, 37.5, -7.6), (4.1, 38.3, 0.6), iron_d)

    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (11 * sx, 28, 0))
        m.box(*X(sx, (8.6, 25.5, -3.6), (13.6, 30.4, 3.6)), iron, {"sides": rivets(riv, [(1, 1), (-2, 1)])})
        m.box(*X(sx, (9, 16, -3), (13, 26, 3)), iron)
        m.box(*X(sx, (8.7, 5, -3.3), (13.3, 16, 3.3)), iron)
        m.box(*X(sx, (8.5, 0.5, -3.6), (13.5, 5.2, 3.6)), iron_d)
        m.box(*X(sx, (8.6, 0.8, -3.9), (13.4, 2.6, -3.5)), iron)
        if sx > 0:
            vines([(12.9, 8, 24, -1, 0.0), (12.9, 12, 20, 1.5, 2.5)])
            m.box((13.2, 15, -1.6), (13.6, 16, -0.4), leaf)
    sym(arm)

    def leg(sx, side):
        m.part(f"leg_{side}", f"leg_{side}", "body", (3.5 * sx, 13, 0))
        m.box(*X(sx, (1, 7, -2.5), (6, 13, 3)), iron)
        m.box(*X(sx, (0.8, 5, -3), (6.2, 7.4, 3.1)), iron_d)
        m.box(*X(sx, (1.2, 1.5, -2.2), (5.8, 5.2, 2.8)), iron)
        m.box(*X(sx, (0.8, 0, -3.4), (6.2, 1.6, 3.1)), iron_d)
        if sx < 0:
            vines([(-2.5, 2, 11, -3.4, -2.9)])
    sym(leg)

    step = lambda a: keys((0, [a, 0, 0]), (0.7, [-a, 0, 0]), (1.4, [a, 0, 0]))
    m.anim("animation.golem.walk", 1.4, {
        "leg_right": {"rotation": step(24)}, "leg_left": {"rotation": step(-24)},
        "arm_right": {"rotation": step(-30)}, "arm_left": {"rotation": step(30)},
        "body": {"rotation": keys((0, [0, 0, 2]), (0.7, [0, 0, -2]), (1.4, [0, 0, 2]))},
    })
    m.anim("animation.golem.idle", 5.0, {
        "head": {"rotation": keys((0, [0, 0, 0]), (2.0, [3, 10, 0]), (3.5, [3, -6, 0]), (5.0, [0, 0, 0]))},
        "body": {"scale": keys((0, [1, 1, 1]), (2.5, [1.015, 1.02, 1.015]), (5.0, [1, 1, 1]))},
    })
    m.anim("animation.golem.attack", 0.8, {
        "arm_right": {"rotation": keys((0, [0, 0, 0]), (0.22, [-120, 0, 0]), (0.42, [-20, 0, 0]), (0.8, [0, 0, 0]))},
        "arm_left": {"rotation": keys((0, [0, 0, 0]), (0.22, [-120, 0, 0]), (0.42, [-20, 0, 0]), (0.8, [0, 0, 0]))},
        "body": {"rotation": keys((0, [0, 0, 0]), (0.22, [-6, 0, 0]), (0.42, [6, 0, 0]), (0.8, [0, 0, 0]))},
    }, loop="once")
    return m.save(out)


def build_blaze(out):
    import math
    m = Model("blaze", "Blaze", 256, 256)

    def hotspots(p, n, f, c, r):
        if r < 0.05:
            return mix(c, C("ffe27a"), 0.5)
        if r < 0.12:
            return mix(c, C("b8500c"), 0.45)
        return c
    gold = Mat(pal("f2b322", "e89b16", "d98412", "f7c640", "c46e0e", "ffd65a"), [6, 5, 4, 3, 2, 1], seed=121,
               grad=(23, 33, -0.38, 0.06), bevel=(0.2, -0.34), fx=hotspots)
    gold_d = Mat(pal("b85a0c", "a04a08", "c9661a", "8a3c06"), [4, 3, 2, 1], seed=122, grad=(23, 33, -0.25, 0.05), bevel=(0.2, -0.3))
    sock = C("2b1205")

    def ember(p, n, f, c, r):
        if r < 0.07:
            return C("ff8a1a")
        if r < 0.1:
            return C("ffd04a")
        return c
    smoke = Mat(pal("3b302a", "4a3d33", "2e2520", "5a4a3e", "251d19"), [5, 4, 3, 2, 1], seed=123, grad=(4, 24, -0.25, 0.08),
                bevel=(0.12, -0.2), fx=ember)

    def wisp(p, n, f, c, r):
        return CLEAR if r < 0.16 else ember(p, n, f, c, r)
    puff = smoke.but(seed=124, fx=wisp, bevel=None)
    core = Mat(pal("ff8a1a", "f06a12", "ffb02e", "ffd24a"), [4, 3, 2, 1], seed=125, grad=(8, 24, -0.15, 0.15), bevel=False)
    hot = Mat(pal("ffe27a", "ffd24a", "fff1b0"), [3, 2, 1], seed=126, bevel=False)
    flame = Mat(pal("ff9a1f", "f07816", "ffc23a", "e8501a"), [4, 3, 2, 1], seed=127, grad=(32, 36, -0.1, 0.35), bevel=False)

    # ---------------------------------------------------------------- tulow: dymny rdzen z zarem w szczelinach
    m.part("body", "body", None, (0, 12, 0))
    for y0, y1, w in ((9, 12, 1.6), (13, 16.6, 1.75), (17.6, 21, 1.75), (21.8, 24, 2.2)):
        m.box((-w, y0, -w), (w, y1, w), smoke)
    m.box((-1.1, 6, -1.1), (1.1, 9, 1.1), smoke)
    m.box((-0.6, 3.4, -0.6), (0.6, 6, 0.6), puff)
    m.part("rdzen_glow", "static", "body", (0, 16, 0), glow=True)
    m.box((-1.2, 8.5, -1.2), (1.2, 23.5, 1.2), core)

    # klebki dymu wokol rdzenia (wolno wiruja)
    m.part("dym", "static", "body", (0, 16, 0))
    for frm, to in [((1.4, 10, -1.2), (3.2, 12.2, 1)), ((-3.4, 14, -0.6), (-1.5, 16.4, 1.6)), ((-0.8, 18.2, 1.5), (1.6, 20.4, 3.3)),
                    ((-1.2, 11.4, -3.3), (1, 13.2, -1.5)), ((1.5, 19.2, -2.4), (2.9, 21.4, -0.4)), ((-2.9, 20, -2.2), (-1.6, 22, 0))]:
        m.box(frm, to, puff)

    # ---------------------------------------------------------------- glowa
    m.part("head", "head", "body", (0, 24, 0), glow=True)

    def face(F):
        F.wrect(1, 28, 3.2, 30, sock)
        F.wrect(-3.2, 28, -1, 30, sock)
        F.wrect(-2.6, 25, 2.6, 26.6, sock)
        F.wrect(-2.2, 25.3, 2.2, 26.2, C("e8501a"))
        F.wrect(-1.2, 25.5, 1.2, 26, C("ffb02e"))
        F.wtone(-4, 24, 4, 25, -0.25)
        F.wtone(-0.5, 27, 0.5, 30, -0.12)

    def back(F):
        for y in (26, 28.5):
            F.wrect(-3, y, 3, y + 0.6, C("b0560b"))
    m.box((-4, 24, -4), (4, 32, 4), gold, {"north": face, "south": back})
    # brwi zmarszczone ku srodkowi
    m.box((0.4, 30, -4.5), (3.9, 31, -3.8), gold_d, rot=("z", 22.5, (0.4, 30.5, -4.2)))
    m.box((-3.9, 30, -4.5), (-0.4, 31, -3.8), gold_d, rot=("z", -22.5, (-0.4, 30.5, -4.2)))
    # policzki, zuchwa, plyty boczne
    sym(lambda sx, s: m.box(*X(sx, (3.6, 24.6, -4.4), (4.5, 27.6, -1.6)), gold_d))
    sym(lambda sx, s: m.box(*X(sx, (4, 27.6, -1.2), (4.6, 30.8, 2.6)), gold_d,
                            {"sides": lambda F: F.wrect(-5, 29, 5, 29.6, C("ffe680"))}))
    m.box((-3, 23.2, -4.3), (3, 24.4, -0.6), gold_d)
    # obrecz korony
    m.box((-4.3, 31.6, -4.3), (4.3, 32.5, 4.3), gold_d,
          {"sides": lambda F: [F.wrect(a, 31.6, a + 1, 32.5, C("ffe680")) for a in (-3.5, -0.5, 2.5)]})

    m.part("oczy_glow", "static", "head", (0, 29, -4.1), glow=True)

    def eye(F):
        F.rect(0, 0, F.w, F.h, C("ffe24a"))
        F.rect(F.w // 2 - 1 if F.w > 2 else 0, 0, 1, F.h, C("fffbe0"))
    sym(lambda sx, s: m.box(*X(sx, (1.3, 28.3, -4.25), (2.9, 29.7, -3.95)), hot, {"north": eye}, bevel=False))

    # plomienie korony
    m.part("korona_glow", "static", "head", (0, 32.4, 0), glow=True)
    m.box((-1, 32.4, -1), (1, 35.6, 1), flame)
    m.box((-0.5, 35.6, -0.5), (0.5, 36.6, 0.5), hot)
    for sx in (1, -1):
        for sz in (1, -1):
            m.box((sx * 2.6 - 0.6, 32.4, sz * 2.6 - 0.6), (sx * 2.6 + 0.6, 34.4, sz * 2.6 + 0.6), flame)
        m.box((sx * 1.6 - 0.5, 32.4, -3.5), (sx * 1.6 + 0.5, 33.8, -2.5), flame)

    # ---------------------------------------------------------------- pierscienie pretow (kazdy z dwoch polowek)
    rod = Mat(pal("eaa020", "f2b530", "d68a16", "f7c84a"), [4, 3, 2, 1], seed=128, bevel=(0.22, -0.32))
    rod_d = gold_d.but(seed=129, grad=None)

    def rods(spots, y0, ln, tilt, ring_seed):
        rm = rod.but(seed=ring_seed, grad=(y0, y0 + ln, -0.3, 0.18))
        for ox, oz in spots:
            if tilt and ox:
                rot = ("z", -tilt if ox > 0 else tilt, (ox, y0, oz))
            elif tilt:
                rot = ("x", tilt if oz > 0 else -tilt, (ox, y0, oz))
            else:
                rot = None
            m.box((ox - 1, y0, oz - 1), (ox + 1, y0 + ln, oz + 1), rm, rot=rot)
            for f in (0.3, 0.68):
                yy = y0 + ln * f
                m.box((ox - 1.18, yy, oz - 1.18), (ox + 1.18, yy + 0.7, oz + 1.18), rod_d, rot=rot)
            m.box((ox - 0.7, y0 + ln, oz - 0.7), (ox + 0.7, y0 + ln + 1.3, oz + 0.7), hot, rot=rot)
            m.box((ox - 0.55, y0 - 0.7, oz - 0.55), (ox + 0.55, y0, oz + 0.55), core, rot=rot)

    rings = [("gorny", 7.0, 15.0, 8.0, 22.5, 0), ("srodkowy", 5.3, 8.0, 7.5, 0, 45), ("dolny", 3.6, 1.5, 6.5, 0, 0)]
    for k, (nm, rad, y0, ln, tilt, off) in enumerate(rings):
        cy = y0 + ln / 2
        for h, spots in (("a", [(rad, 0), (-rad, 0)]), ("b", [(0, rad), (0, -rad)])):
            m.part(f"pierscien_{nm}_{h}", "static", "body", (0, cy, 0), rotation=(0, off, 0), glow=True)
            rods(spots, y0, ln, tilt, 130 + k * 2 + (h == "b"))

    # ---------------------------------------------------------------- iskry ognia i dymu, kula ognia
    for name, n0, glow in (("ogien_glow", 0, True), ("ogien2_glow", 1, True), ("ogien3_glow", 2, True), ("dym_czastki", 3, False)):
        m.part(name, "static", "body", (0, 20, 0), glow=glow)
        pts = []
        for k in range(5):
            a = math.radians(k * 72 + n0 * 29)
            rr = 2.5 + ((k + n0) % 3) * 2.2
            pts.append((math.cos(a) * rr, 14 + (k * 5 + n0 * 3) % 11, math.sin(a) * rr))
        if glow:
            sparks(m, pts, colors=("ffcf4a", "ff9a1f", "fff1a0"))
        else:
            sparks(m, pts, colors=("4a3d33", "5a4a3e", "3b302a"))

    m.part("kula_glow", "static", "head", (0, 27, -7.5), glow=True)
    fire = Mat(pal("f06a12", "e8501a", "ff9a1f", "c43c0c"), [4, 3, 2, 1], seed=140, bevel=False)
    m.ball((0, 27, -7.5), 3.6, fire)
    m.box((-0.9, 26.1, -8.4), (0.9, 27.9, -6.6), hot)
    for dx, dy in ((1.9, 0.8), (-1.8, -0.6), (0.4, 2.0), (-0.6, -1.9)):
        m.box((dx - 0.45, 27 + dy - 0.45, -7.95), (dx + 0.45, 27 + dy + 0.45, -7.05), flame)

    # ---------------------------------------------------------------- animacje
    def rise(off, speed=4.0, top=9):
        t = f"math.mod(query.life_time * {speed} + {off}, {top})"
        s = f"1 - {t} / {top + 2}"
        return {"position": [(0, [0, t, 0])], "scale": [(0, [s, s, s])]}

    loop = {
        "body": {"position": [(0, [0, "2 + math.sin(query.life_time * 90) * 1.2", 0])]},
        "dym": {"rotation": [(0, [0, "query.life_time * -40", 0])]},
        "rdzen_glow": {"scale": [(0, ["1 + math.sin(query.life_time * 400) * 0.1", 1, "1 + math.sin(query.life_time * 400) * 0.1"])]},
        "korona_glow": {"scale": [(0, ["1 - math.sin(query.life_time * 720) * 0.06", "1 + math.sin(query.life_time * 720) * 0.14",
                                       "1 - math.sin(query.life_time * 720) * 0.06"])]},
        "ogien_glow": rise(0), "ogien2_glow": rise(3), "ogien3_glow": rise(6), "dym_czastki": rise(1.5, 2.5),
        "kula_glow": {"scale": [(0, [0.01, 0.01, 0.01])]},
    }
    for k, (nm, sp) in enumerate((("gorny", 70), ("srodkowy", -55), ("dolny", 95))):
        for h, sg in (("a", 1), ("b", -1)):
            loop[f"pierscien_{nm}_{h}"] = {
                "rotation": [(0, [0, f"query.life_time * {sp}", 0])],
                "position": [(0, [0, f"{'' if sg > 0 else '-'}math.sin(query.life_time * 160 + {k * 120}) * 0.9", 0])]}
    m.anim("animation.blaze.wirowanie", 4.0, loop)
    m.anim("animation.blaze.idle", 4.0, {
        "head": {"rotation": keys((0, [0, 0, 0]), (1.3, [2, 8, 3]), (2.7, [-2, -8, -3]), (4.0, [0, 0, 0]))},
    })
    ring_burst = lambda t0: keys((0, [1, 1, 1]), (t0, [1.32, 1, 1.32]), (0.6, [1, 1, 1]))
    atk = {
        "head": {"rotation": keys((0, [0, 0, 0]), (0.1, [-14, 0, 0]), (0.24, [8, 0, 0]), (0.6, [0, 0, 0]))},
        "oczy_glow": {"scale": keys((0, [1, 1, 1]), (0.1, [1.45, 1.6, 1]), (0.6, [1, 1, 1]))},
        "korona_glow": {"scale": keys((0, [1, 1, 1]), (0.12, [1.2, 1.6, 1.2]), (0.6, [1, 1, 1]))},
        "kula_glow": {"scale": [(0, [1, 1, 1], "step"), (0.1, [100, 100, 100], "step"), (0.52, [1, 1, 1], "step")],
                      "position": [(0, [0, 0, 0]), (0.1, [0, 0, 0]), (0.52, [0, 1, -34])],
                      "rotation": [(0, ["query.anim_time * 900", 0, "query.anim_time * 600"])]},
    }
    for k, nm in enumerate(("gorny", "srodkowy", "dolny")):
        for h in "ab":
            atk[f"pierscien_{nm}_{h}"] = {"scale": ring_burst(0.12 + k * 0.04)}
    m.anim("animation.blaze.attack", 0.6, atk, loop="once")
    # zbroja: rdzen zamiast tulowia, buty unosza sie pod nim
    m.armor("chest", "body", (-4.3, 12.3, -4.3), (4.3, 23.8, 4.3))
    m.armor("waist", "body", (-3.9, 7.0, -3.9), (3.9, 12.6, 3.9))
    for side, s in (("right", 1), ("left", -1)):
        x1, x2 = sorted((s * 0.1, s * 3.3))
        m.armor("boot_" + side, "body", (x1, 0.4, -2.4), (x2, 4.4, 1.4))
    return m.save(out)


def build_snowman(out):
    import math
    m = Model("balwan", "Bałwan", 256, 256, scale=1.1)
    snow = Mat(pal("f4f8fa", "e8eff3", "dce6ec", "ffffff", "cfdbe3"), [6, 4, 3, 3, 1], seed=131, grad=(0, 17, -0.18, 0.05), bevel=(0.06, -0.14))
    coal = Mat(pal("2b2b2b", "3a3a3a", "1f1f1f"), seed=132, bevel=(0.3, -0.2))

    def ridges(p, n, f, c, r):
        a = p[0] if n[0] == 0 else p[2]
        if n[1] == 0 and int(a + 4) % 3 == 0:
            return tone(c, -0.22)
        return c
    pump = Mat(pal("e3901d", "d47f12", "ef9f2a", "c26f0c"), seed=133, grad=(17.5, 25.5, -0.2, 0.08), fx=ridges, bevel=(0.12, -0.25))
    pump_f = pump.but(bevel=None)
    stem = Mat(pal("5a6b2a", "4d5c22", "6b7d33"), seed=134)
    leafm = Mat(pal("4f9634", "5aa63c"), seed=135, bevel=False)
    wood = Mat(pal("6b4a2b", "5a3d22", "7a5733"), seed=136, bevel=(0.15, -0.2))
    scarf = Mat(pal("c8323c"), flat=True, bevel=(0.1, -0.2),
                fx=lambda p, n, f, c, r: C("f4f0e6") if int((p[0] if n[0] == 0 else p[2]) + 10) % 3 == 0 else c)

    m.part("body", "body", None, (0, 10, 0))
    m.ball((0, 4.5, 0), (10, 9, 10), snow)
    m.ball((0, 13.2, 0), (8, 7.6, 8), snow)
    for y in (14.6, 12.2):
        m.box((-0.75, y, -4.45), (0.75, y + 1.2, -3.85), coal)
    m.box((-0.8, 6, -5.45), (0.8, 7.4, -4.85), coal)
    m.box((-4.3, 16.2, -4.3), (4.3, 17.6, 4.3), scarf)
    m.part("szalik", "static", "body", (2.4, 16.8, -4.3))

    def fringe(F):
        for i in range(0, F.w, 2):
            F.px(i, F.h - 1, CLEAR)
    m.box((1.6, 11.5, -4.75), (3.4, 16.8, -4.3), scarf.but(fx=lambda p, n, f, c, r: C("f4f0e6") if int(p[1]) % 3 == 0 else c),
          {"north": fringe, "south": fringe})

    m.part("head", "head", "body", (0, 17.5, 0))
    m.box((-4, 17.5, -3), (4, 25.5, 4), pump, {"north": lambda F: F.rect(0, 0, F.w, F.h, C("3a1a04"))})
    m.plate(-4, 25.5, -4, -3, ["########", "########", "#..##..#", "#..##..#", "########", "#......#", "##.##.##", "########"],
            {"#": pump_f})
    m.box((-0.8, 25.5, -0.3), (0.8, 27.4, 1.3), stem)
    m.box((0.8, 26.6, 0.2), (2.2, 27.2, 0.8), stem)
    m.box((-2.6, 25.5, 0.6), (-0.6, 25.9, 2.6), leafm)
    m.part("twarz_glow", "static", "head", (0, 21, -3), glow=True)
    m.box((-3.5, 18, -3.1), (3.5, 25, -3.0), Mat(pal("ffd75e", "ffc23a", "ffe48a"), seed=137, bevel=False, grad=(18, 25, 0.1, -0.15)),
          faces=("north",))

    c22, s22 = math.cos(math.radians(22.5)), math.sin(math.radians(22.5))

    def arm(sx, side):
        m.part(f"arm_{side}", f"arm_{side}", "body", (4 * sx, 15, 0))
        m.box(*X(sx, (4, 14.6, -0.5), (13, 15.6, 0.5)), wood, rot=rz(sx, 22.5, (4, 15.1, 0)))
        for d, up in ((5.0, True), (7.2, False)):
            px, py = 4 + d * c22, 15.1 + d * s22
            if up:
                m.box(*X(sx, (px - 0.4, py, -0.4), (px + 0.4, py + 2.4, 0.4)), wood, rot=rz(sx, -22.5, (px, py, 0)))
            else:
                m.box(*X(sx, (px - 0.4, py - 2.2, -0.4), (px + 0.4, py, 0.4)), wood, rot=rz(sx, 22.5, (px, py, 0)))
        tip = (4 + 9 * c22, 15.1 + 9 * s22)
        it = "item_right" if sx > 0 else "item_left"
        m.part(it, it, f"arm_{side}", (tip[0] * sx, tip[1], 0))
    sym(arm)

    wob = lambda a: keys((0, [0, 0, a]), (0.35, [0, 0, -a]), (0.7, [0, 0, a]))
    m.anim("animation.balwan.walk", 0.7, {
        "body": {"rotation": wob(6), "position": keys((0, [0, 0, 0]), (0.175, [0, 0.8, 0]), (0.35, [0, 0, 0]), (0.525, [0, 0.8, 0]), (0.7, [0, 0, 0]))},
        "arm_right": {"rotation": keys((0, [0, 0, 12]), (0.35, [0, 0, -8]), (0.7, [0, 0, 12]))},
        "arm_left": {"rotation": keys((0, [0, 0, 8]), (0.35, [0, 0, -12]), (0.7, [0, 0, 8]))},
        "szalik": {"rotation": [(0, ["-20 - math.abs(math.sin(query.anim_time * 514)) * 15", 0, 0])]},
    })
    m.anim("animation.balwan.idle", 3.0, {
        "head": {"rotation": keys((0, [0, 0, 0]), (1.5, [0, 0, 5]), (3.0, [0, 0, 0]))},
        "arm_right": {"rotation": keys((0, [0, 0, 0]), (1.5, [0, 0, 6]), (3.0, [0, 0, 0]))},
        "arm_left": {"rotation": keys((0, [0, 0, 0]), (1.5, [0, 0, -6]), (3.0, [0, 0, 0]))},
    })
    m.anim("animation.balwan.szalik", 2.0, {
        "szalik": {"rotation": [(0, ["-4 + math.sin(query.life_time * 160) * 4", 0, "math.sin(query.life_time * 110) * 5"])]},
    })
    m.anim("animation.balwan.attack", 0.45, {
        "arm_right": {"rotation": keys((0, [0, 0, 0]), (0.12, [0, -40, 35]), (0.45, [0, 0, 0]))},
        "body": {"rotation": keys((0, [0, 0, 0]), (0.12, [0, 12, 0]), (0.45, [0, 0, 0]))},
    }, loop="once")
    # zbroja: napiersnik na gornej kuli, spodnie jako pas dolnej, buty wystaja spod sniegu
    m.armor("chest", "body", (-4.9, 9.2, -4.9), (4.9, 17.5, 4.9))
    m.armor("waist", "body", (-5.25, 2.2, -5.25), (5.25, 7.3, 5.25))
    for side, s in (("right", 1), ("left", -1)):
        x1, x2 = sorted((s * 0.3, s * 4.6))
        m.armor("boot_" + side, "body", (x1, -0.1, -7.0), (x2, 3.4, -1.5))
        x1, x2 = sorted((s * 3.6, s * 7.4))
        m.armor("arm_" + side, "arm_" + side, (x1, 13.6, -1.9), (x2, 18.2, 1.9))
    return m.save(out)


MODELS = [
    (build_robot, "Robot bojowy", "Opancerzony robot z ruchomym skanerem w wizjerze, świecącym rdzeniem i plecakiem odrzutowym."),
    (build_knight, "Rycerz", "Rycerz w płytowej zbroi z przyłbicą, falującą peleryną, tabardem z herbem i pióropuszem."),
    (build_dragon, "Smok", "Smok z rogami, otwieraną paszczą, świecącymi oczami, składanymi skrzydłami i ogonem z kolcami."),
    (build_cat, "Kot Łasuch", "Pręgowany kot z wąsami, ruchomymi uszami, dzwoneczkiem, świecącymi, mrugającymi oczami i machającym ogonem."),
    (build_astronaut, "Kosmonauta", "Kombinezon kosmiczny ze złotym wizjerem, panelem sterowania, butlami tlenowymi i migającą antenką."),
    (build_ninja, "Cień", "Ninja z kataną na plecach, powiewającą opaską, owijkami, naramiennikiem i świecącymi oczami."),
    (build_creeper, "Creeper", "Creeper z wgłębioną twarzą i palcami u nóżek. Przy ataku nadyma się, drży i sypie iskrami."),
    (build_zombie, "Zombie", "Ożywieniec w podartej koszuli z ruchomą szczęką, wystającą kością i wyciągniętymi rękami."),
    (build_skeleton, "Szkielet", "Kościotrup z żebrami z osobnych kości, kręgosłupem, klekoczącą żuchwą i kołczanem ze strzałami."),
    (build_enderman, "Enderman", "Smukły enderman ze świecącymi oczami i wirującymi fioletowymi cząstkami. W gniewie otwiera paszczę."),
    (build_golem, "Żelazny golem", "Potężny golem z nitowanym pancerzem, pnączami i liśćmi. Ciężki krok i cios obiema rękami."),
    (build_blaze, "Blaze", "Płonący blaze z gniewnymi oczami, koroną płomieni, dymnym rdzeniem z żarem i trzema pierścieniami prętów. Przy ataku ciska kulą ognia."),
    (build_snowman, "Bałwan", "Bałwan z rzeźbioną dynią, w której pali się światło, szalikiem i patykowatymi rękami."),
]


def build_all(out):
    return [(fn(out), name, desc) for fn, name, desc in MODELS]
