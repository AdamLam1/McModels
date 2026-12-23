#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Generuje wbudowane skorki (64x64 PNG) i modele 3D (spec JSON + tekstury) do zasobow pluginu.
Modele 3D sa opisane w tools/models3d.py (narzedzia: tools/mm3d.py).
Uruchom: python tools/generate_assets.py   (w katalogu McModels)
"""
import json
import os
import random
import shutil
import sys
import zlib
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import models3d  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "src", "main", "resources", "builtin")


def adj(color, delta):
    r, g, b, a = color
    return (max(0, min(255, r + delta)), max(0, min(255, g + delta)), max(0, min(255, b + delta)), a)


def rgb(hexstr, a=255):
    hexstr = hexstr.lstrip("#")
    return (int(hexstr[0:2], 16), int(hexstr[2:4], 16), int(hexstr[4:6], 16), a)


# =====================================================================  SKORKI

class SkinCanvas:
    """Plotska 64x64 z prostymi pomocnikami do malowania skorek w stylu Minecraft."""

    def __init__(self, base):
        self.img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        self.d = ImageDraw.Draw(self.img)
        self.base = rgb(base)
        self.skin_model = "CLASSIC"

    def rect(self, x, y, w, h, color):
        self.d.rectangle([x, y, x + w - 1, y + h - 1], fill=color)

    def px(self, x, y, color):
        self.d.point((x, y), fill=color)

    def grad(self, x, y, w, h, top=10, bottom=-12):
        for r in range(h):
            t = r / max(1, h - 1)
            c = adj(self.base, round(top + (bottom - top) * t))
            self.rect(x, y + r, w, 1, c)

    def box(self, x, y, w, h, top=10, bottom=-12, zipper=None):
        self.grad(x, y, w, h, top, bottom)
        if zipper is not None:
            self.rect(x + w // 2, y, 1, h, zipper)

    # rysowanie czesci ciala w ukladzie skorki 64x64
    def head(self, top_light=12, bottom=-14):
        for (x, y) in [(8, 0), (16, 0), (0, 8), (8, 8), (16, 8), (24, 8)]:
            self.grad(x, y, 8, 8, top_light, bottom)

    def body(self):
        for (x, y, w, h) in [(20, 16, 8, 4), (28, 16, 8, 4), (16, 16, 4, 12), (20, 20, 8, 12), (28, 16, 4, 12), (32, 20, 8, 12)]:
            self.grad(x, y, w, h, 10, -14)

    def arm(self, right=True):
        if right:
            rects = [(40, 16, 4, 4), (44, 16, 4, 4), (40, 20, 4, 12), (44, 20, 4, 12), (48, 20, 4, 12), (52, 20, 4, 12)]
        else:
            rects = [(32, 48, 4, 4), (36, 48, 4, 4), (32, 52, 4, 12), (36, 52, 4, 12), (40, 52, 4, 12), (44, 52, 4, 12)]
        for (x, y, w, h) in rects:
            self.grad(x, y, w, h, 8, -10)

    def leg(self, right=True):
        if right:
            rects = [(0, 0, 0, 0)]  # placeholder
            # prawa noga: (0,16).. standard
            rects = [(4, 16, 4, 4), (8, 16, 4, 4), (0, 20, 4, 12), (4, 20, 4, 12), (8, 20, 4, 12), (12, 20, 4, 12)]
        else:
            rects = [(20, 48, 4, 4), (24, 48, 4, 4), (16, 52, 4, 12), (20, 52, 4, 12), (24, 52, 4, 12), (28, 52, 4, 12)]
        for (x, y, w, h) in rects:
            self.grad(x, y, w, h, 8, -10)

    def overlay_head(self):
        self.d.rectangle([40, 8, 47, 15], fill=(0, 0, 0, 0))
        self.d.rectangle([48, 8, 55, 15], fill=(0, 0, 0, 0))
        self.d.rectangle([32, 8, 39, 15], fill=(0, 0, 0, 0))
        self.d.rectangle([40, 0, 47, 7], fill=(0, 0, 0, 0))
        self.d.rectangle([48, 0, 55, 7], fill=(0, 0, 0, 0))
        self.d.rectangle([56, 8, 63, 15], fill=(0, 0, 0, 0))

    def save(self, path):
        self.img.save(path, "PNG")


def face_basics(s, skin_rgb, skin_dark, eye_white, pupil, mouth=None):
    """Twarz na przodzie glowy (8,8)."""
    b = s.base
    # cienie przy krawedziach
    s.rect(8, 8, 8, 1, adj(b, 14))
    s.rect(8, 15, 8, 1, adj(b, -16))
    # oczy: (9,11)-(10,12) i (13,11)-(14,12)
    for ex in (9, 13):
        s.rect(ex, 11, 2, 2, eye_white)
        s.px(ex + (1 if ex == 13 else 0), 12, pupil)
        s.px(ex + (1 if ex == 13 else 0), 11, adj(pupil, 30))
    # brew / cien pod wlosami
    s.rect(8, 10, 8, 1, adj(b, -18))
    # nos
    s.px(11, 13, adj(b, -25) if skin_dark is None else skin_dark)
    s.px(12, 13, adj(b, -25) if skin_dark is None else skin_dark)
    if mouth:
        s.rect(10, 14, 4, 1, mouth)
    else:
        s.rect(11, 14, 2, 1, adj(b, -35))


def make_skins():
    skins = []

    # --- 1. Straznik (krolewski gwardzista) ---
    s = SkinCanvas("3b5d8f")
    # zbroja: stalowy niebieski + zloty
    s.head()
    s.overlay_head()
    for (x, y) in [(8, 0), (16, 0)]:
        s.grad(x, y, 8, 8, 25, -10)
    # helm: przod
    s.rect(8, 8, 8, 8, rgb("4a6fa6"))
    s.rect(8, 8, 8, 2, rgb("7fa2d6"))
    s.rect(9, 11, 6, 1, rgb("1a2233"))
    s.rect(9, 12, 6, 1, rgb("22304d"))
    s.rect(11, 13, 2, 3, rgb("3b5d8f"))
    s.rect(8, 14, 3, 2, rgb("e8b93c"))
    s.rect(13, 14, 3, 2, rgb("e8b93c"))
    s.rect(11, 15, 2, 1, rgb("b8862a"))
    # tyl helmu
    s.rect(24, 8, 8, 8, rgb("3f5f91"))
    s.rect(24, 8, 8, 2, rgb("6b8fc2"))
    s.rect(25, 11, 6, 4, rgb("2c446b"))
    # boki
    for x in (0, 16):
        s.rect(x, 8, 8, 8, rgb("456a9e"))
        s.rect(x, 8, 8, 2, rgb("7094c8"))
        s.rect(x + 3, 11, 2, 4, rgb("2c446b"))
    # zloty grzebien (overlay)
    s.rect(40 + 3, 1, 2, 6, rgb("e8b93c"))
    s.rect(48 + 3, 1, 2, 6, rgb("d4a32c"))
    s.rect(8 + 3, 8 + 0, 2, 2, rgb("ffd75e"))
    # cialo
    s.body()
    # piers: napierśnik
    s.rect(20, 20, 8, 7, rgb("4a6fa6"))
    s.rect(20, 20, 8, 1, rgb("86a9dd"))
    s.rect(23, 21, 2, 6, rgb("e8b93c"))
    s.rect(20, 27, 8, 1, rgb("b8862a"))
    s.rect(20, 28, 8, 4, rgb("2c3e5e"))
    s.rect(20, 28, 8, 1, rgb("e8b93c"))
    # plecy: peleryna? herb
    s.rect(32, 20, 8, 10, rgb("34507c"))
    s.rect(35, 22, 2, 5, rgb("e8b93c"))
    s.px(35, 23, rgb("b8862a"))
    s.rect(32, 28, 8, 1, rgb("e8b93c"))
    # barki / rece
    s.arm(True); s.arm(False)
    for (x, y) in [(40, 20), (44, 20), (48, 20), (52, 20), (32, 52), (36, 52), (40, 52), (44, 52)]:
        s.rect(x, y, 4, 3, rgb("7fa2d6"))
        s.rect(x, y + 3, 4, 1, rgb("e8b93c"))
        s.rect(x, y + 8, 4, 1, rgb("b8862a"))
        s.rect(x, y + 9, 4, 3, rgb("2c3e5e"))
    # nogi
    s.leg(True); s.leg(False)
    for (x, y) in [(0, 20), (4, 20), (8, 20), (12, 20), (16, 52), (20, 52), (24, 52), (28, 52)]:
        s.rect(x, y, 4, 2, rgb("4a6fa6"))
        s.rect(x, y + 2, 4, 1, rgb("e8b93c"))
        s.rect(x, y + 7, 4, 5, rgb("27354f"))
        s.rect(x, y + 7, 4, 1, rgb("7fa2d6"))
    s.rect(20, 20, 8, 12, rgb("4a6fa6"))  # nadpisz przod po arm
    s.rect(20, 20, 8, 1, rgb("86a9dd"))
    s.rect(23, 21, 2, 6, rgb("e8b93c"))
    s.rect(21, 23, 2, 2, rgb("2ad4ff"))
    s.rect(25, 23, 2, 2, rgb("2ad4ff"))
    s.rect(20, 27, 8, 1, rgb("b8862a"))
    s.rect(20, 28, 8, 4, rgb("2c3e5e"))
    skins.append(("straznik", "Straznik", "Królewski gwardzista w stalowej zbroi ze złotymi zdobieniami.", s))

    # --- 2. Neon ---
    s = SkinCanvas("171a2b")
    s.head()
    s.overlay_head()
    # kaptur
    for (x, y) in [(8, 0), (16, 0), (0, 8), (24, 8)]:
        s.rect(x, y, 8, 8, rgb("141628"))
        s.rect(x, y, 8, 1, rgb("23284a"))
    s.rect(0, 8, 8, 2, rgb("7c5cff"))
    s.rect(24, 8, 8, 2, rgb("7c5cff"))
    s.rect(8, 8, 8, 8, rgb("1b1f38"))
    s.rect(8, 8, 8, 3, rgb("23284a"))
    # neonowy wizjer
    s.rect(9, 10, 6, 3, rgb("0b1020"))
    s.rect(9, 11, 6, 2, rgb("2ad4ff"))
    s.rect(10, 11, 1, 2, rgb("b8f4ff"))
    s.rect(13, 11, 2, 1, rgb("7c5cff"))
    s.rect(8, 13, 8, 1, rgb("7c5cff"))
    # maska
    s.rect(9, 14, 6, 2, rgb("0f1224"))
    s.rect(11, 14, 2, 1, rgb("2ad4ff"))
    # uszy kaptura (overlay)
    s.rect(40 + 1, 1, 2, 3, rgb("7c5cff"))
    s.rect(48 + 5, 1, 2, 3, rgb("2ad4ff"))
    # cialo - bluza z neonami
    s.body()
    s.rect(20, 20, 8, 12, rgb("171a2b"))
    s.rect(20, 20, 8, 1, rgb("23284a"))
    s.rect(20, 22, 8, 2, rgb("7c5cff"))
    s.rect(21, 22, 2, 2, rgb("b7a6ff"))
    s.rect(20, 25, 8, 1, rgb("2ad4ff"))
    s.rect(23, 26, 2, 2, rgb("2ad4ff"))
    s.rect(20, 30, 8, 2, rgb("0e1020"))
    # kieszen
    s.rect(21, 27, 6, 2, rgb("23284a"))
    s.rect(20, 27, 1, 4, rgb("2ad4ff"))
    s.rect(27, 27, 1, 4, rgb("2ad4ff"))
    # plecy
    s.rect(32, 20, 8, 12, rgb("171a2b"))
    s.rect(32, 20, 8, 1, rgb("23284a"))
    s.rect(34, 22, 4, 3, rgb("7c5cff"))
    s.rect(35, 23, 2, 1, rgb("2ad4ff"))
    s.rect(32, 28, 8, 1, rgb("2ad4ff"))
    # rekawy
    s.arm(True); s.arm(False)
    for (x, y) in [(40, 20), (44, 20), (48, 20), (52, 20), (32, 52), (36, 52), (40, 52), (44, 52)]:
        s.rect(x, y, 4, 12, rgb("171a2b"))
        s.rect(x, y, 4, 1, rgb("23284a"))
        s.rect(x, y + 3, 4, 2, rgb("7c5cff") if x in (40, 48, 32, 40) else rgb("2ad4ff"))
        s.rect(x, y + 8, 4, 1, rgb("2ad4ff"))
        s.rect(x, y + 9, 4, 3, rgb("0e1020"))
        s.rect(x, y + 11, 4, 1, rgb("2ad4ff"))
    # spodnie
    s.leg(True); s.leg(False)
    for (x, y) in [(0, 20), (4, 20), (8, 20), (12, 20), (16, 52), (20, 52), (24, 52), (28, 52)]:
        s.rect(x, y, 4, 12, rgb("1f2238"))
        s.rect(x, y, 4, 1, rgb("2b3050"))
        s.rect(x, y + 5, 4, 1, rgb("7c5cff"))
        s.rect(x, y + 8, 4, 4, rgb("101220"))
        s.rect(x, y + 8, 4, 1, rgb("2ad4ff"))
    skins.append(("neon", "Neon", "Tajemniczy biegacz w kapturze z neonowym wizjerem.", s))

    # --- 3. Ninja ---
    s = SkinCanvas("22242e")
    s.head()
    s.rect(8, 8, 8, 8, rgb("242733"))
    s.rect(8, 8, 8, 2, rgb("333748"))
    # oczy
    s.rect(9, 10, 2, 1, rgb("f5f5ff")); s.rect(13, 10, 2, 1, rgb("f5f5ff"))
    s.px(10, 10, rgb("e04141")); s.px(13, 10, rgb("e04141"))
    s.rect(8, 11, 8, 1, rgb("1a1c25"))
    # maska z czerwonym szalikiem
    s.rect(8, 12, 8, 4, rgb("b8303a"))
    s.rect(8, 12, 8, 1, rgb("e0555e"))
    s.rect(8, 15, 8, 1, rgb("8a1f28"))
    s.rect(10, 13, 4, 1, rgb("d1444d"))
    # boki i tyl glowy
    s.rect(0, 8, 8, 8, rgb("1c1e28")); s.rect(16, 8, 8, 8, rgb("1c1e28")); s.rect(24, 8, 8, 8, rgb("1c1e28"))
    s.rect(0, 13, 8, 3, rgb("b8303a")); s.rect(16, 13, 8, 3, rgb("b8303a"))
    s.rect(24, 12, 8, 4, rgb("a52a34"))
    s.rect(24, 12, 8, 1, rgb("e0555e"))
    # cialo
    s.body()
    s.rect(20, 20, 8, 12, rgb("22242e"))
    s.rect(20, 20, 8, 1, rgb("333748"))
    s.rect(20, 20, 2, 5, rgb("b8303a"))
    s.rect(26, 20, 2, 5, rgb("b8303a"))
    s.rect(24, 21, 1, 8, rgb("15161d"))
    s.rect(20, 28, 8, 1, rgb("b8303a"))
    s.rect(20, 29, 8, 3, rgb("1a1c25"))
    s.rect(32, 20, 8, 12, rgb("1c1e28"))
    s.rect(32, 20, 8, 1, rgb("2c2f3d"))
    s.rect(34, 22, 4, 4, rgb("b8303a"))
    s.rect(32, 28, 8, 1, rgb("b8303a"))
    # pas z katana na plecach
    s.rect(33, 21, 1, 10, rgb("0f1016"))
    s.rect(34, 22, 1, 7, rgb("c9cedc"))
    s.rect(34, 22, 1, 1, rgb("f2f5ff"))
    s.rect(35, 28, 2, 1, rgb("8a6a2a"))
    s.arm(True); s.arm(False)
    for (x, y) in [(40, 20), (44, 20), (48, 20), (52, 20), (32, 52), (36, 52), (40, 52), (44, 52)]:
        s.rect(x, y, 4, 12, rgb("22242e"))
        s.rect(x, y, 4, 1, rgb("333748"))
        s.rect(x, y + 2, 4, 2, rgb("b8303a"))
        s.rect(x, y + 7, 4, 1, rgb("15161d"))
        s.rect(x, y + 8, 4, 3, rgb("c9cedc"))
        s.rect(x, y + 11, 4, 1, rgb("8c93a5"))
    s.leg(True); s.leg(False)
    for (x, y) in [(0, 20), (4, 20), (8, 20), (12, 20), (16, 52), (20, 52), (24, 52), (28, 52)]:
        s.rect(x, y, 4, 12, rgb("1c1e28"))
        s.rect(x, y, 4, 1, rgb("2b2e3c"))
        s.rect(x, y + 5, 4, 1, rgb("b8303a"))
        s.rect(x, y + 8, 4, 4, rgb("13141b"))
        s.rect(x, y + 8, 4, 1, rgb("333748"))
    skins.append(("ninja", "Cień Ninja", "Cichy wojownik nocy z czerwonym szalikiem.", s))

    # --- 4. Czarodziej ---
    s = SkinCanvas("5d3fa8")
    s.head()
    s.overlay_head()
    # twarz + broda
    s.rect(8, 8, 8, 8, rgb("e8b98f"))
    face_basics(s, rgb("e8b98f"), rgb("c8956a"), rgb("f7fbff"), rgb("3a5bc7"), rgb("8a4b3a"))
    # broda
    s.rect(8, 13, 8, 1, rgb("eef1ff"))
    s.rect(9, 14, 6, 1, rgb("dfe4f7"))
    # wlosy siwe po bokach/tyl
    for x in (0, 16, 24):
        s.rect(x, 8, 8, 8, rgb("dfe4f7"))
        s.rect(x, 8, 8, 2, rgb("f4f6ff"))
        s.rect(x, 14, 8, 2, rgb("bfc7e0"))
    # czapka (overlay): gwiazdy
    s.rect(40, 2, 8, 6, rgb("4a2d8f"))
    s.rect(40, 8, 8, 8, rgb("4a2d8f"))
    s.rect(40, 8, 8, 2, rgb("e8b93c"))
    for i, (dx, dy) in enumerate([(1, 1), (4, 3), (6, 0), (2, 5), (5, 6), (7, 4)]):
        s.rect(40 + dx, 8 + dy, 2, 1, rgb("ffd75e"))
        s.rect(40 + dx + (0 if dy % 2 else 0), 8 + dy - 1, 1, 3, rgb("ffd75e"))
    s.rect(8, 0, 8, 8, rgb("4a2d8f")); s.rect(16, 0, 8, 8, rgb("3d2478"))
    s.rect(8, 0, 8, 2, rgb("5d3fa8"))
    # cialo: szata
    s.body()
    s.rect(20, 20, 8, 12, rgb("5d3fa8"))
    s.rect(20, 20, 8, 1, rgb("7c5cff"))
    s.rect(20, 21, 8, 2, rgb("e8b93c"))
    s.rect(23, 21, 2, 8, rgb("4a2d8f"))
    s.rect(21, 22, 1, 6, rgb("e8b93c")); s.rect(26, 22, 1, 6, rgb("e8b93c"))
    s.rect(20, 26, 8, 1, rgb("7c5cff"))
    s.rect(24, 26, 1, 1, rgb("2ad4ff"))
    s.rect(20, 30, 8, 2, rgb("3d2478"))
    s.rect(32, 20, 8, 12, rgb("4a2d8f"))
    s.rect(32, 20, 8, 1, rgb("6b4bc0"))
    # gwiazdy na plecach
    for (dx, dy) in [(2, 3), (5, 5), (3, 8)]:
        s.rect(32 + dx, 20 + dy, 1, 3, rgb("ffd75e")); s.rect(31 + dx, 21 + dy, 3, 1, rgb("ffd75e"))
    s.arm(True); s.arm(False)
    for (x, y) in [(40, 20), (44, 20), (48, 20), (52, 20), (32, 52), (36, 52), (40, 52), (44, 52)]:
        s.rect(x, y, 4, 12, rgb("5d3fa8"))
        s.rect(x, y, 4, 1, rgb("7c5cff"))
        s.rect(x, y + 2, 4, 2, rgb("e8b93c"))
        s.rect(x, y + 8, 4, 1, rgb("3d2478"))
        s.rect(x, y + 9, 4, 3, rgb("e8b98f"))
    s.leg(True); s.leg(False)
    for (x, y) in [(0, 20), (4, 20), (8, 20), (12, 20), (16, 52), (20, 52), (24, 52), (28, 52)]:
        s.rect(x, y, 4, 12, rgb("3d2478"))
        s.rect(x, y, 4, 1, rgb("5d3fa8"))
        s.rect(x, y + 8, 4, 4, rgb("2a1a55"))
        s.rect(x, y + 8, 4, 1, rgb("7c5cff"))
    skins.append(("czarodziej", "Arcymag", "Potężny czarodziej w gwieździstej szacie i brodatej czapce.", s))

    # --- 5. Pirat ---
    s = SkinCanvas("8a2f2f")
    s.head()
    s.overlay_head()
    s.rect(8, 8, 8, 8, rgb("d99c6b"))
    face_basics(s, rgb("d99c6b"), rgb("b47b4f"), rgb("f7fbff"), rgb("4a3520"), rgb("6b3e2a"))
    # broda
    s.rect(8, 14, 8, 2, rgb("3a2418"))
    s.rect(9, 13, 6, 1, rgb("4a2f1f"))
    # opaska na oko
    s.rect(8, 10, 8, 2, rgb("1a1a1f"))
    s.rect(8, 10, 8, 1, rgb("33333c"))
    # oko prawe (widoczne)
    s.rect(9, 10, 1, 1, rgb("1a1a1f"))
    # wlosy
    s.rect(0, 8, 8, 6, rgb("3a2418")); s.rect(16, 8, 8, 6, rgb("3a2418")); s.rect(24, 8, 8, 7, rgb("3a2418"))
    s.rect(24, 14, 8, 2, rgb("4a2f1f"))
    s.rect(8, 0, 8, 8, rgb("3a2418")); s.rect(16, 0, 8, 8, rgb("2e1c12"))
    # kapelusz pirata (overlay)
    for x in range(40, 48):
        for y in range(8, 16):
            s.px(x, y, rgb("24242c"))
    s.rect(40, 8, 8, 2, rgb("e8b93c"))
    s.rect(42, 10, 4, 5, rgb("24242c")); s.rect(43, 11, 2, 3, rgb("f2f2f2"))
    s.rect(43, 12, 2, 1, rgb("24242c"))
    # cialo: plaszcz
    s.body()
    s.rect(20, 20, 8, 12, rgb("8a2f2f"))
    s.rect(20, 20, 8, 1, rgb("b54444"))
    s.rect(20, 21, 2, 9, rgb("e8b93c")); s.rect(26, 21, 2, 9, rgb("e8b93c"))
    s.rect(21, 22, 1, 7, rgb("f5e6c8")); s.rect(26, 22, 1, 7, rgb("f5e6c8"))
    s.rect(23, 22, 2, 8, rgb("f1f1f1"))
    s.rect(23, 23, 2, 1, rgb("c9c9c9")); s.rect(23, 25, 2, 1, rgb("c9c9c9")); s.rect(23, 27, 2, 1, rgb("c9c9c9"))
    s.rect(20, 30, 8, 2, rgb("1f1f28"))
    s.rect(23, 30, 2, 2, rgb("e8b93c"))
    s.rect(32, 20, 8, 12, rgb("712424"))
    s.rect(32, 20, 8, 1, rgb("9a3a3a"))
    s.rect(34, 22, 4, 4, rgb("e8b93c")); s.rect(35, 23, 2, 2, rgb("1f1f28"))
    # rekawy
    s.arm(True); s.arm(False)
    for (x, y) in [(40, 20), (44, 20), (48, 20), (52, 20), (32, 52), (36, 52), (40, 52), (44, 52)]:
        s.rect(x, y, 4, 12, rgb("8a2f2f"))
        s.rect(x, y, 4, 1, rgb("b54444"))
        s.rect(x, y + 1, 4, 1, rgb("e8b93c"))
        s.rect(x, y + 6, 4, 2, rgb("f5e6c8"))
        s.rect(x, y + 9, 4, 3, rgb("d99c6b"))
    s.leg(True); s.leg(False)
    for (x, y) in [(0, 20), (4, 20), (8, 20), (12, 20), (16, 52), (20, 52), (24, 52), (28, 52)]:
        s.rect(x, y, 4, 12, rgb("2a2a3a"))
        s.rect(x, y, 4, 1, rgb("3c3c52"))
        s.rect(x, y + 8, 4, 4, rgb("3a2418"))
        s.rect(x, y + 8, 4, 1, rgb("5c3d2a"))
    skins.append(("pirat", "Kapitan Piratów", "Stary wilk morski w czerwonym płaszczu i pirackim kapeluszu.", s))

    # --- 6. Robot skorka ---
    s = SkinCanvas("dfe6f2")
    s.head(); s.overlay_head()
    # panel glowy
    s.rect(8, 8, 8, 8, rgb("e8eef8"))
    s.rect(8, 8, 8, 1, rgb("ffffff"))
    s.rect(9, 9, 6, 1, rgb("b9c6dc"))
    s.rect(9, 10, 6, 3, rgb("101828"))
    s.rect(10, 11, 1, 1, rgb("2ad4ff")); s.rect(11, 11, 1, 1, rgb("2ad4ff"))
    s.rect(13, 11, 1, 1, rgb("2ad4ff")); s.rect(14, 11, 1, 1, rgb("2ad4ff"))
    s.rect(8, 14, 8, 2, rgb("b9c6dc"))
    for x in range(9, 15, 2):
        s.rect(x, 14, 1, 1, rgb("6b7a94"))
    # boki glowy - radiatory
    for x in (0, 16, 24):
        s.rect(x, 8, 8, 8, rgb("d5deec"))
        s.rect(x, 8, 8, 1, rgb("f4f8ff"))
        s.rect(x + 1, 10, 6, 1, rgb("9fb0ca"))
        s.rect(x + 1, 12, 6, 1, rgb("9fb0ca"))
        s.rect(x + 1, 14, 6, 1, rgb("9fb0ca"))
    s.rect(24, 10, 8, 4, rgb("b9c6dc"))
    s.rect(26, 11, 4, 2, rgb("2ad4ff"))
    # czulki (overlay)
    s.rect(40 + 3, 1, 2, 5, rgb("9fb0ca"))
    s.rect(48 + 3, 1, 2, 5, rgb("9fb0ca"))
    s.rect(40 + 3, 0, 2, 1, rgb("ff5c7a"))
    s.rect(48 + 3, 0, 2, 1, rgb("2ad4ff"))
    # cialo
    s.body()
    s.rect(20, 20, 8, 12, rgb("e8eef8"))
    s.rect(20, 20, 8, 1, rgb("ffffff"))
    s.rect(20, 21, 8, 3, rgb("c3d0e4"))
    s.rect(20, 24, 8, 4, rgb("17a8cc"))
    s.rect(21, 25, 2, 2, rgb("d6f8ff")); s.rect(25, 25, 2, 2, rgb("d6f8ff"))
    s.rect(23, 25, 2, 2, rgb("0e7d9c"))
    s.rect(20, 28, 8, 1, rgb("9fb0ca"))
    s.rect(21, 29, 2, 2, rgb("ff5c7a"))
    s.rect(25, 29, 2, 2, rgb("3ddc84"))
    s.rect(20, 31, 8, 1, rgb("b9c6dc"))
    s.rect(32, 20, 8, 12, rgb("d5deec"))
    s.rect(32, 20, 8, 1, rgb("f4f8ff"))
    s.rect(33, 22, 6, 6, rgb("b9c6dc"))
    s.rect(34, 24, 4, 2, rgb("2ad4ff"))
    s.rect(32, 29, 8, 1, rgb("9fb0ca"))
    s.arm(True); s.arm(False)
    for (x, y) in [(40, 20), (44, 20), (48, 20), (52, 20), (32, 52), (36, 52), (40, 52), (44, 52)]:
        s.rect(x, y, 4, 12, rgb("dfe6f2"))
        s.rect(x, y, 4, 1, rgb("ffffff"))
        s.rect(x, y + 2, 4, 1, rgb("9fb0ca"))
        s.rect(x, y + 5, 4, 2, rgb("17a8cc"))
        s.rect(x, y + 9, 4, 3, rgb("aebdd4"))
    s.leg(True); s.leg(False)
    for (x, y) in [(0, 20), (4, 20), (8, 20), (12, 20), (16, 52), (20, 52), (24, 52), (28, 52)]:
        s.rect(x, y, 4, 12, rgb("dfe6f2"))
        s.rect(x, y, 4, 1, rgb("ffffff"))
        s.rect(x, y + 4, 4, 1, rgb("9fb0ca"))
        s.rect(x, y + 8, 4, 4, rgb("aebdd4"))
        s.rect(x, y + 8, 4, 1, rgb("2ad4ff"))
    skins.append(("robot_skin", "Android", "Biały robot z niebieskim wizjerem i świecącym rdzeniem.", s))

    # --- 7. Krol ---
    s = SkinCanvas("6b2d8f")
    s.head(); s.overlay_head()
    s.rect(8, 8, 8, 8, rgb("e6b68c"))
    face_basics(s, rgb("e6b68c"), rgb("c48f66"), rgb("f7fbff"), rgb("4a6b3a"), rgb("7a3b2a"))
    # broda krolewska
    s.rect(8, 14, 8, 2, rgb("6b4a2f"))
    s.rect(9, 13, 6, 1, rgb("7f5a3a"))
    # wlosy
    s.rect(0, 8, 8, 8, rgb("4a2f1c")); s.rect(16, 8, 8, 8, rgb("4a2f1c")); s.rect(24, 8, 8, 8, rgb("3a2415"))
    s.rect(8, 0, 8, 8, rgb("4a2f1c")); s.rect(16, 0, 8, 8, rgb("3a2415"))
    # korona (overlay)
    for x in range(40, 48):
        for y in range(8, 16):
            s.px(x, y, rgb("e8b93c"))
    s.rect(40, 13, 8, 3, rgb("d4a32c"))
    for x in (40, 43, 45, 48 - 1):
        s.rect(x, 9, 1, 4, rgb("ffd75e"))
    for x in (41, 44, 46):
        s.rect(x, 11, 1, 2, rgb("d4a32c"))
    s.rect(40, 14, 8, 1, rgb("8a1f28"))
    s.rect(43, 14, 2, 1, rgb("2ad4ff"))
    # cialo: krolewski plaszcz
    s.body()
    s.rect(20, 20, 8, 12, rgb("6b2d8f"))
    s.rect(20, 20, 8, 1, rgb("8d46b5"))
    # futrzany kolnierz
    s.rect(20, 21, 8, 2, rgb("f2f2f2")); s.rect(20, 21, 8, 1, rgb("ffffff")); s.rect(20, 22, 8, 1, rgb("d4d4dc"))
    s.rect(23, 23, 2, 9, rgb("e8b93c"))
    s.rect(20, 23, 1, 9, rgb("e8b93c")); s.rect(27, 23, 1, 9, rgb("e8b93c"))
    s.rect(21, 24, 6, 1, rgb("8a1f28")); s.rect(21, 26, 6, 1, rgb("8a1f28"))
    s.rect(24, 24, 1, 6, rgb("ff5c7a"))
    s.rect(20, 30, 8, 2, rgb("e8b93c"))
    s.rect(22, 30, 1, 2, rgb("2ad4ff")); s.rect(25, 30, 1, 2, rgb("ff5c7a"))
    # plecy - czerwony plaszcz
    s.rect(32, 20, 8, 12, rgb("8a1f28"))
    s.rect(32, 20, 8, 1, rgb("b8303a"))
    s.rect(32, 21, 8, 2, rgb("f2f2f2"))
    s.rect(35, 24, 2, 6, rgb("e8b93c"))
    s.px(35, 25, rgb("6b2d8f")); s.px(36, 27, rgb("6b2d8f"))
    s.arm(True); s.arm(False)
    for (x, y) in [(40, 20), (44, 20), (48, 20), (52, 20), (32, 52), (36, 52), (40, 52), (44, 52)]:
        s.rect(x, y, 4, 12, rgb("6b2d8f"))
        s.rect(x, y, 4, 2, rgb("f2f2f2"))
        s.rect(x, y + 2, 4, 1, rgb("e8b93c"))
        s.rect(x, y + 8, 4, 1, rgb("e8b93c"))
        s.rect(x, y + 9, 4, 3, rgb("e6b68c"))
    s.leg(True); s.leg(False)
    for (x, y) in [(0, 20), (4, 20), (8, 20), (12, 20), (16, 52), (20, 52), (24, 52), (28, 52)]:
        s.rect(x, y, 4, 12, rgb("3d1a55"))
        s.rect(x, y, 4, 1, rgb("5a2b7a"))
        s.rect(x, y + 8, 4, 4, rgb("2a1218"))
        s.rect(x, y + 8, 4, 1, rgb("e8b93c"))
    skins.append(("krol", "Król", "Władca w purpurowej szacie, gronostajowym płaszczu i złotej koronie.", s))

    # --- 8. Smok (smokowiec) ---
    s = SkinCanvas("3f8f5f")
    s.head(); s.overlay_head()
    # łuski na glowie
    for (x, y) in [(8, 0), (16, 0), (0, 8), (16, 8), (24, 8)]:
        for yy in range(0, 8, 2):
            for xx in range(0, 8, 2):
                s.rect(x + xx, y + yy, 2, 2, rgb("4aa06c") if (xx + yy) % 4 == 0 else rgb("367d53"))
                s.px(x + xx, y + yy, rgb("62b37e"))
    # przod pyska
    s.rect(8, 8, 8, 8, rgb("4aa06c"))
    s.rect(8, 8, 8, 1, rgb("73c48f"))
    s.rect(8, 12, 8, 4, rgb("c9d66a"))  # jasny pysk
    s.rect(8, 13, 8, 1, rgb("a8b654"))
    # oczy jak u gada
    for ex in (9, 13):
        s.rect(ex, 10, 2, 1, rgb("ffe14d"))
        s.px(ex + 1, 10, rgb("1a1a1a"))
    # nozdrza
    s.px(10, 13, rgb("5a6b2a")); s.px(13, 13, rgb("5a6b2a"))
    s.rect(9, 15, 6, 1, rgb("3c4a1a"))
    # rogi (overlay) - na boki/gora
    for (x, y) in [(40, 1), (52, 2), (42, 9), (54, 9), (34, 10), (36, 0), (48, 0), (50, 11)]:
        s.rect(x, y, 2, 3, rgb("e8d9a8"))
    # cialo: luski + jasny brzuch
    s.body()
    s.rect(20, 20, 8, 12, rgb("3f8f5f"))
    for yy in range(0, 12, 2):
        for xx in range(0, 8, 2):
            s.rect(20 + xx, 20 + yy, 2, 2, rgb("4aa06c") if (xx // 2 + yy // 2) % 2 == 0 else rgb("367d53"))
    s.rect(21, 22, 6, 9, rgb("d3dd7a"))
    s.rect(21, 22, 6, 1, rgb("e8f09c"))
    for yy in range(24, 31, 2):
        s.rect(22, yy, 4, 1, rgb("b3bf5e"))
    s.rect(20, 20, 8, 1, rgb("62b37e"))
    s.rect(20, 30, 8, 2, rgb("2c6b44"))
    # plecy - skrzydla (rysunek)
    s.rect(32, 20, 8, 12, rgb("367d53"))
    s.rect(33, 21, 2, 10, rgb("8a5a3a"))
    s.rect(35, 21, 4, 3, rgb("a8b654")); s.rect(35, 25, 4, 2, rgb("a8b654")); s.rect(35, 28, 3, 2, rgb("a8b654"))
    s.rect(35, 21, 1, 9, rgb("c9d66a"))
    s.rect(38, 22, 1, 8, rgb("2c6b44"))
    # rece z pazurami
    s.arm(True); s.arm(False)
    for (x, y) in [(40, 20), (44, 20), (48, 20), (52, 20), (32, 52), (36, 52), (40, 52), (44, 52)]:
        s.rect(x, y, 4, 12, rgb("3f8f5f"))
        s.rect(x, y, 4, 1, rgb("62b37e"))
        for yy in range(1, 7, 2):
            s.rect(x, y + yy, 4, 2, rgb("4aa06c") if yy % 4 == 1 else rgb("367d53"))
        s.rect(x, y + 8, 4, 2, rgb("d3dd7a"))
        s.rect(x, y + 10, 4, 2, rgb("e8d9a8"))
        s.rect(x + 1, y + 11, 1, 1, rgb("5a4a3a")); s.rect(x + 2, y + 11, 1, 1, rgb("5a4a3a"))
    s.leg(True); s.leg(False)
    for (x, y) in [(0, 20), (4, 20), (8, 20), (12, 20), (16, 52), (20, 52), (24, 52), (28, 52)]:
        s.rect(x, y, 4, 12, rgb("3f8f5f"))
        s.rect(x, y, 4, 1, rgb("62b37e"))
        for yy in range(1, 8, 2):
            s.rect(x, y + yy, 4, 2, rgb("4aa06c") if yy % 4 == 1 else rgb("367d53"))
        s.rect(x, y + 8, 4, 4, rgb("d3dd7a"))
        s.rect(x, y + 11, 4, 1, rgb("e8d9a8"))
    skins.append(("smoczek", "Smok", "Smokolud z zielonymi łuskami, rogami i skrzydłami na plecach.", s))

    # --- 9. Astronauta ---
    s = SkinCanvas("eef1f7")
    s.head(); s.overlay_head()
    s.rect(8, 8, 8, 8, rgb("eef1f7"))
    s.rect(8, 8, 8, 1, rgb("ffffff"))
    # zlote lustro wizjera
    s.rect(9, 9, 6, 5, rgb("e8a93c"))
    s.rect(9, 9, 6, 1, rgb("ffd77a"))
    s.rect(10, 10, 2, 2, rgb("ffe9b0"))
    s.rect(12, 12, 3, 2, rgb("c9862a"))
    s.rect(9, 14, 6, 1, rgb("6b7a94"))
    # boki/tyl
    for x in (0, 16, 24):
        s.rect(x, 8, 8, 8, rgb("dfe4ee"))
        s.rect(x, 8, 8, 1, rgb("f8faff"))
        s.rect(x, 13, 8, 1, rgb("b9c2d4"))
    s.rect(24, 10, 8, 3, rgb("c6cfdf"))
    s.rect(26, 11, 4, 1, rgb("ff8a3c"))
    # cialo: kombinezon
    s.body()
    s.rect(20, 20, 8, 12, rgb("eef1f7"))
    s.rect(20, 20, 8, 1, rgb("ffffff"))
    s.rect(20, 23, 8, 2, rgb("ff8a3c"))
    s.rect(20, 23, 8, 1, rgb("ffb072"))
    s.rect(22, 26, 4, 3, rgb("c6cfdf"))
    s.rect(23, 27, 1, 1, rgb("3ddc84")); s.rect(24, 27, 2, 1, rgb("6b7a94"))
    s.rect(20, 30, 8, 2, rgb("b9c2d4"))
    # plecak (na plecach)
    s.rect(32, 20, 8, 12, rgb("dfe4ee"))
    s.rect(32, 20, 8, 1, rgb("f8faff"))
    s.rect(33, 22, 6, 7, rgb("c6cfdf"))
    s.rect(34, 23, 4, 2, rgb("3d6bb3"))
    s.rect(34, 26, 2, 2, rgb("ff8a3c"))
    s.rect(37, 26, 1, 2, rgb("3ddc84"))
    s.rect(32, 30, 8, 2, rgb("9aa5b8"))
    s.arm(True); s.arm(False)
    for (x, y) in [(40, 20), (44, 20), (48, 20), (52, 20), (32, 52), (36, 52), (40, 52), (44, 52)]:
        s.rect(x, y, 4, 12, rgb("eef1f7"))
        s.rect(x, y, 4, 2, rgb("f8faff"))
        s.rect(x, y + 2, 4, 1, rgb("ff8a3c"))
        s.rect(x, y + 5, 4, 1, rgb("b9c2d4"))
        s.rect(x, y + 9, 4, 3, rgb("c6cfdf"))
        s.rect(x, y + 11, 4, 1, rgb("6b7a94"))
    s.leg(True); s.leg(False)
    for (x, y) in [(0, 20), (4, 20), (8, 20), (12, 20), (16, 52), (20, 52), (24, 52), (28, 52)]:
        s.rect(x, y, 4, 12, rgb("eef1f7"))
        s.rect(x, y, 4, 1, rgb("ffffff"))
        s.rect(x, y + 3, 4, 1, rgb("ff8a3c"))
        s.rect(x, y + 7, 4, 1, rgb("b9c2d4"))
        s.rect(x, y + 8, 4, 4, rgb("c6cfdf"))
        s.rect(x, y + 8, 4, 1, rgb("6b7a94"))
    skins.append(("astronauta", "Kosmonauta", "Biały kombinezon kosmiczny ze złotym wizjerem i plecakiem tlenowym.", s))

    # zapis
    os.makedirs(os.path.join(OUT, "skins"), exist_ok=True)
    cat = []
    for sid, name, desc, canvas in skins:
        fn = f"skins/{sid}.png"
        canvas.save(os.path.join(OUT, "skins", f"{sid}.png"))
        cat.append({"id": sid, "name": name, "description": desc, "model": canvas.skin_model, "file": fn})
    return cat


# =====================================================================  MODELE 3D

def build_catalog(models):
    models_cat = []
    for mid, name, desc in models:
        models_cat.append({
            "id": mid, "name": name, "description": desc,
            "spec": f"models/{mid}/model.json", "textures": [f"models/{mid}/tex_0.png"],
        })
    return models_cat


def main():
    # modele innych autorow (z polem "credit") robi workshop_models.py - zostaja bez zmian
    foreign = []
    if os.path.isdir(OUT):
        with open(os.path.join(OUT, "catalog.json"), encoding="utf-8") as f:
            foreign = [m for m in json.load(f)["models"] if m.get("credit")]
        keep = {m["id"] for m in foreign}
        for name in os.listdir(os.path.join(OUT, "models")):
            if name not in keep:
                shutil.rmtree(os.path.join(OUT, "models", name))
        shutil.rmtree(os.path.join(OUT, "skins"), ignore_errors=True)
    os.makedirs(OUT, exist_ok=True)
    skins_cat = make_skins()
    # modele 3D (tools/models3d.py)
    model_defs = models3d.build_all(OUT)
    models_cat = build_catalog(model_defs) + foreign
    with open(os.path.join(OUT, "catalog.json"), "w", encoding="utf-8") as f:
        json.dump({"skins": skins_cat, "models": models_cat}, f, ensure_ascii=False, indent=2)
    print(f"Wygenerowano {len(skins_cat)} skorek i {len(models_cat)} modeli do {OUT}")


if __name__ == "__main__":
    main()
