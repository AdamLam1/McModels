#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Generuje wbudowane skorki (64x64 PNG) i modele 3D (spec JSON + tekstury) do zasobow pluginu.
Uruchom: python tools/generate_assets.py   (w katalogu McModels)
"""
import json
import os
import random
import shutil
import sys
import zlib
from PIL import Image, ImageDraw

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

FACE_NAMES = ["north", "south", "east", "west", "up", "down"]


def face_rects(u, v, w, h, d):
    return {
        "east": (u, v + d, d, h),
        "north": (u + d, v + d, w, h),
        "west": (u + d + w, v + d, d, h),
        "south": (u + 2 * d + w, v + d, w, h),
        "up": (u + d, v, w, d),
        "down": (u + d + w, v, w, d),
    }


class ModelBuilder:
    def __init__(self, mid, name, tw=128, th=128, scale=1.0):
        self.id = mid
        self.name = name
        self.scale = scale
        self.tw, self.th = tw, th
        self.img = Image.new("RGBA", (tw, th), (0, 0, 0, 0))
        self.draw = ImageDraw.Draw(self.img)
        self.cx, self.cy, self.rowh = 2, 2, 0
        self.parts = []
        self.cur = None
        self.anims = []

    def anim(self, name, length, bones, loop="loop"):
        """Animacja w konwencji Blockbench. bones: {czesc: {"rotation"|"position"|"scale": [(t, [x, y, z], interp?), ...]}}.
        Wartosci moga byc liczbami albo wyrazeniami Molang (str)."""
        out = []
        for part, chans in bones.items():
            bo = {"part": part}
            for ch, keys in chans.items():
                arr = []
                for k in keys:
                    ko = {"t": float(k[0]), "v": list(k[1])}
                    if len(k) > 2 and k[2] and k[2] != "linear":
                        ko["i"] = k[2]
                    arr.append(ko)
                bo[ch] = arr
            out.append(bo)
        self.anims.append({"name": name, "loop": loop, "length": float(length), "bones": out})
        return self

    def paint_cube(self, frm, to, painter, faces=None):
        """Kostka malowana w calosci przez painter(draw, x, y, w, h, face)."""
        decor = {fn: (lambda fn_: (lambda d, x, y, w, h, base: painter(d, x, y, w, h, fn_)))(fn) for fn in FACE_NAMES}
        return self.cube(frm, to, "808080", decor, faces)

    def part(self, name, role="static", parent=None, pivot=(0, 0, 0), rotation=(0, 0, 0)):
        self.cur = {
            "name": name, "role": role, "parent": parent,
            "pivot": [float(x) for x in pivot], "rotation": [float(x) for x in rotation], "cubes": [],
        }
        self.parts.append(self.cur)
        return self

    def _alloc(self, bw, bh):
        if self.cx + bw + 2 > self.tw:
            self.cx = 2
            self.cy += self.rowh + 2
            self.rowh = 0
        if self.cy + bh + 2 > self.th:
            raise RuntimeError(f"Atlas pelny w modelu {self.id} ({self.tw}x{self.th})")
        x, y = self.cx, self.cy
        self.cx += bw + 2
        self.rowh = max(self.rowh, bh)
        return x, y

    def cube(self, frm, to, color, decor=None, faces=None):
        """Dodaje kostke. color: hex lub RGB; decor: dict face -> fn(draw, x, y, w, h) w pikselach twarzy."""
        frm = [int(round(x)) for x in frm]
        to = [int(round(x)) for x in to]
        w, h, d = to[0] - frm[0], to[1] - frm[1], to[2] - frm[2]
        assert w > 0 and h > 0 and d > 0, (frm, to)
        base = rgb(color) if isinstance(color, str) else color
        u, v = self._alloc(2 * d + 2 * w, d + h)
        rects = face_rects(u, v, w, h, d)
        sel = faces if faces else FACE_NAMES
        for fn in sel:
            x, y, fw, fh = rects[fn]
            # delikatny gradient pionowy + rozjasnienie gornej krawedzi
            for row in range(fh):
                t = row / max(1, fh - 1)
                c = adj(base, round(12 - 26 * t))
                self.draw.line([(x, y + row), (x + fw - 1, y + row)], fill=c)
            if fw > 2 and fh > 2:
                self.draw.line([(x, y), (x + fw - 1, y)], fill=adj(base, 22))
                self.draw.line([(x, y), (x, y + fh - 1)], fill=adj(base, 8))
                self.draw.line([(x + fw - 1, y), (x + fw - 1, y + fh - 1)], fill=adj(base, -20))
                self.draw.line([(x, y + fh - 1), (x + fw - 1, y + fh - 1)], fill=adj(base, -26))
            if decor and fn in decor and decor[fn]:
                decor[fn](self.draw, x, y, fw, fh, base)
        cube = {
            "from": [float(x) for x in frm],
            "to": [float(x) for x in to],
            "faces": {
                fn: {"tex": 0, "uv": [rects[fn][0], rects[fn][1], rects[fn][0] + rects[fn][2], rects[fn][1] + rects[fn][3]]}
                for fn in sel
            },
        }
        self.cur["cubes"].append(cube)
        return cube

    def save(self):
        d = os.path.join(OUT, "models", self.id)
        os.makedirs(d, exist_ok=True)
        spec = {
            "format": 1, "name": self.name, "scale": self.scale,
            "textures": [{"name": "tex.png", "width": self.tw, "height": self.th}],
            "parts": self.parts,
        }
        if self.anims:
            spec["animations"] = self.anims
        with open(os.path.join(d, "model.json"), "w", encoding="utf-8") as f:
            json.dump(spec, f, ensure_ascii=False)
        self.img.save(os.path.join(d, "tex_0.png"), "PNG")
        return self.id


# pomocniki dekoracji twarzy (x,y,w,h to prostokat twarzy w atlasie)
def box(d, x, y, w, h, dx, dy, dw, dh, color):
    d.rectangle([x + dx, y + dy, x + dx + dw - 1, y + dy + dh - 1], fill=color if len(color) == 4 else rgb(color))


def frame(d, x, y, w, h, color, inset=0):
    c = color if len(color) == 4 else rgb(color)
    x0, y0, x1, y1 = x + inset, y + inset, x + w - 1 - inset, y + h - 1 - inset
    d.line([(x0, y0), (x1, y0)], fill=c)
    d.line([(x0, y1), (x1, y1)], fill=c)
    d.line([(x0, y0), (x0, y1)], fill=c)
    d.line([(x1, y0), (x1, y1)], fill=c)


def eyes(d, x, y, w, h, eye_color, pupil_color=None, row=2, size=2, gap=2):
    """Rysuje parę oczu na twarzy (zakladajac w~8)."""
    ex1 = x + 1
    ex2 = x + w - 1 - size - (gap - 2)
    d.rectangle([ex1, y + row, ex1 + size - 1, y + row + size - 1], fill=eye_color)
    d.rectangle([ex2, y + row, ex2 + size - 1, y + row + size - 1], fill=eye_color)
    if pupil_color:
        d.point((ex1 + size - 1, y + row + size - 1), fill=pupil_color)
        d.point((ex2 + size - 1, y + row + size - 1), fill=pupil_color)


def build_robot():
    b = ModelBuilder("robot", "Robot bojowy", tw=128, th=128)
    cyan = rgb("2ad4ff")
    dark = rgb("2b3550")
    steel = rgb("b9c6dc")

    def head_decor(d, x, y, w, h, base):
        # wizjer
        box(d, x, y, w, h, 1, 2, 6, 2, "101828")
        box(d, x, y, w, h, 2, 2, 1, 2, cyan)
        box(d, x, y, w, h, 5, 2, 1, 2, cyan)
        box(d, x, y, w, h, 2, 5, 4, 1, "9fb0ca")
        # uszy/radiator
        box(d, x, y, w, h, 0, 6, 1, 2, "ff5c7a")
        box(d, x, y, w, h, 7, 6, 1, 2, cyan)

    b.part("head", "head", parent="body", pivot=(0, 24, 0))
    b.cube((-4, 24, -4), (4, 32, 4), "e8eef8", {"north": head_decor})
    # czulki
    b.cube((-2, 32, -1), (-1, 36, 0), "9fb0ca", {
        "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, 1, 1, "ff5c7a", ),
    })
    b.cube((1, 32, -1), (2, 36, 0), "9fb0ca", {
        "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, 1, 1, cyan),
    })

    def chest_decor(d, x, y, w, h, base):
        # rdzen
        box(d, x, y, w, h, 2, 2, 4, 3, "101828")
        box(d, x, y, w, h, 3, 2, 2, 3, cyan)
        box(d, x, y, w, h, 3, 3, 1, 1, "b8f4ff")
        box(d, x, y, w, h, 0, 8, 8, 1, "9fb0ca")
        box(d, x, y, w, h, 1, 10, 2, 1, "ff5c7a")
        box(d, x, y, w, h, 5, 10, 2, 1, "3ddc84")

    def back_decor(d, x, y, w, h, base):
        box(d, x, y, w, h, 2, 1, 4, 5, "b9c6dc")
        box(d, x, y, w, h, 3, 2, 2, 1, cyan)
        box(d, x, y, w, h, 3, 4, 2, 1, "6b7a94")
        box(d, x, y, w, h, 0, 8, 8, 1, "9fb0ca")

    b.part("body", "body", parent=None, pivot=(0, 12, 0))
    b.cube((-4, 12, -2), (4, 24, 2), "e8eef8", {"north": chest_decor, "south": back_decor})
    # miednica
    b.cube((-4, 10, -2), (4, 12, 2), "9fb0ca", {
        "north": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 1, 0, 2, 2, "ff5c7a"), box(d, x, y, w, h, 5, 0, 2, 2, "3ddc84")),
    })

    def arm_decor(side):
        def dec(d, x, y, w, h, base):
            box(d, x, y, w, h, 0, 1, w, 1, cyan)
            box(d, x, y, w, h, 0, 3, w, 1, "9fb0ca")
            box(d, x, y, w, h, 0, 8, w, 3, "9fb0ca")
            box(d, x, y, w, h, 1, 9, 2, 1, "6b7a94")
        return dec

    for name, role, parent, x0, x1 in [("arm_right", "arm_right", "body", 5, 9), ("arm_left", "arm_left", "body", -9, -5)]:
        b.part(name, role, parent=parent, pivot=((x0 + x1) / 2, 23, 0))
        # bark (static w tej samej czesci)
        b.cube((x0 - (0 if x0 > 0 else 1), 21, -3), (x1 + (1 if x0 > 0 else 0), 24, 3), "dfe6f2", {"north": arm_decor(1)})
        b.cube((x0, 12, -2), (x1, 21, 2), "e8eef8", {"north": arm_decor(1), "south": arm_decor(1),
                                                      "east": arm_decor(1), "west": arm_decor(1)})

    def leg_decor(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, w, 3, "9fb0ca")
        box(d, x, y, w, h, 0, 1, w, 1, cyan)
        box(d, x, y, w, h, 0, 8, w, 4, "2b3550")
        box(d, x, y, w, h, 0, 8, w, 1, cyan)

    for name, role, x0, x1 in [("leg_right", "leg_right", 1, 5), ("leg_left", "leg_left", -5, -1)]:
        b.part(name, role, parent="body", pivot=((x0 + x1) / 2, 12, 0))
        b.cube((x0, 0, -2), (x1, 11, 2), "dfe6f2", {"north": leg_decor, "south": leg_decor, "east": leg_decor, "west": leg_decor})
        b.cube((x0, 0, -3), (x1, 2, 3), "2b3550", {
            "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 1, cyan),
        })
    return b.save()


def build_knight():
    b = ModelBuilder("rycerz", "Rycerz", tw=128, th=128)
    gold = rgb("e8b93c")
    gold_d = rgb("b8862a")
    red = rgb("b8303a")
    steel_d = rgb("3b4a66")

    def helm_decor(d, x, y, w, h, base):
        # wizjer
        box(d, x, y, w, h, 1, 3, 6, 2, "141a26")
        box(d, x, y, w, h, 2, 4, 1, 1, "2ad4ff")
        box(d, x, y, w, h, 5, 4, 1, 1, "2ad4ff")
        box(d, x, y, w, h, 3, 5, 2, 1, "2b3550")
        # zloty pasek
        box(d, x, y, w, h, 0, 1, 8, 1, gold)
        box(d, x, y, w, h, 0, 7, 8, 2, gold_d)
        box(d, x, y, w, h, 3, 0, 2, 9, gold)

    def helm_side(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 1, w, 1, gold)
        box(d, x, y, w, h, 0, 7, w, 2, gold_d)
        box(d, x, y, w, h, 1, 3, w - 2, 3, "33415c")

    b.part("head", "head", parent="body", pivot=(0, 24, 0))
    b.cube((-4, 24, -4), (4, 33, 4), "9fb0ca", {"north": helm_decor, "east": helm_side, "west": helm_side})
    # grzebien / pioro na helmie
    b.cube((-1, 33, -4), (1, 37, 3), "c0392b", {
        "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 2, red),
        "east": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, w, 2, red), box(d, x, y, w, h, 0, h - 3, w, 3, "e0555e")),
        "west": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, w, 2, red), box(d, x, y, w, h, 0, h - 3, w, 3, "e0555e")),
    })

    def chest(d, x, y, w, h, base):
        box(d, x, y, w, h, 1, 1, 8, 2, gold)
        box(d, x, y, w, h, 4, 2, 2, 8, gold)
        box(d, x, y, w, h, 2, 4, 2, 3, "7fa2d6")
        box(d, x, y, w, h, 6, 4, 2, 3, "7fa2d6")
        box(d, x, y, w, h, 0, 8, 10, 1, gold_d)
        box(d, x, y, w, h, 1, 9, 8, 3, steel_d)
        box(d, x, y, w, h, 4, 9, 2, 1, gold)

    def back(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 6, 10, 1, gold_d)
        box(d, x, y, w, h, 1, 0, 8, 1, gold)

    b.part("body", "body", parent=None, pivot=(0, 12, 0))
    b.cube((-5, 12, -3), (5, 24, 3), "8fa3c2", {"north": chest, "south": back})
    # pas
    b.cube((-5, 10, -3), (5, 12, 3), "5c4a2a", {
        "north": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 4, 0, 2, 2, gold),),
    })
    # peleryna
    b.part("knight_cape", "static", parent="body", pivot=(0, 23, 3), rotation=(8, 0, 0))
    b.cube((-5, 2, 3), (5, 22, 4), "a52a34", {
        "south": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, 10, 2, gold), box(d, x, y, w, h, 0, h - 2, 10, 2, gold),
                                               box(d, x, y, w, h, 0, 5, 1, h - 5, gold_d), box(d, x, y, w, h, 9, 5, 1, h - 5, gold_d),
                                               box(d, x, y, w, h, 3, 7, 4, 4, gold), box(d, x, y, w, h, 4, 8, 2, 2, red)),
    })

    def arm_dec(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 2, w, 1, gold)
        box(d, x, y, w, h, 0, 6, w, 1, gold_d)
        box(d, x, y, w, h, 0, 9, w, 2, steel_d)

    def pauldron(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, w, 1, gold)
        box(d, x, y, w, h, 0, h - 2, w, 2, gold_d)

    for name, role, x0, x1, px in [("arm_right", "arm_right", 5, 10, 7.5), ("arm_left", "arm_left", -10, -5, -7.5)]:
        b.part(name, role, parent="body", pivot=(px, 23, 0))
        b.cube((x0 - (1 if px > 0 else 0), 22, -3), (x1 + (0 if px > 0 else 1), 26, 3), "a9bcd8",
               {"north": pauldron, "south": pauldron, "east": pauldron, "west": pauldron, "up": pauldron})
        b.cube((x0, 13, -2), (x1, 22, 2), "9fb0ca", {"north": arm_dec, "south": arm_dec, "east": arm_dec, "west": arm_dec})
        b.cube((x0 + 1, 11, -2), (x1 - 1, 13, 2), steel_d, {"north": arm_dec, "east": arm_dec, "west": arm_dec})

    # tarcza na lewym ramieniu
    b.part("knight_shield", "static", parent="arm_left", pivot=(-7.5, 23, 0))
    b.cube((-13, 8, -2), (-11, 20, 2), "7a5a2a", {
        "west": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, 4, 1, "d9a94a"), box(d, x, y, w, h, 0, h - 1, 4, 1, "d9a94a"),
                                              box(d, x, y, w, h, 0, 0, 1, h, "d9a94a"), box(d, x, y, w, h, 3, 0, 1, h, "d9a94a"),
                                              box(d, x, y, w, h, 1, 3, 2, 6, "b9c6dc"), box(d, x, y, w, h, 1, 5, 2, 2, "b8303a")),
    })

    def leg_dec(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, w, 2, "7fa2d6")
        box(d, x, y, w, h, 0, 5, w, 2, gold)
        box(d, x, y, w, h, 0, 9, w, 3, steel_d)
        box(d, x, y, w, h, 0, 9, w, 1, "2b3550")

    for name, role, x0, x1, px in [("leg_right", "leg_right", 1, 5, 3), ("leg_left", "leg_left", -5, -1, -3)]:
        b.part(name, role, parent="body", pivot=(px, 12, 0))
        b.cube((x0, 3, -2), (x1, 12, 2), "8fa3c2", {"north": leg_dec, "south": leg_dec, "east": leg_dec, "west": leg_dec})
        b.cube((x0, 0, -3), (x1, 3, 3), steel_d, {
            "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 1, gold),
            "east": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 1, gold),
            "west": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 1, gold),
        })
    return b.save()


def build_dragon():
    b = ModelBuilder("smok", "Smok", tw=128, th=128)
    scale_l = rgb("62b37e")
    belly = rgb("d3dd7a")
    bone = rgb("e8d9a8")
    mem = rgb("2f6b5a")
    mem_l = rgb("3f9174")

    def head_dec(d, x, y, w, h, base):
        # oczy
        box(d, x, y, w, h, 1, 2, 2, 1, "ffe14d")
        box(d, x, y, w, h, 5, 2, 2, 1, "ffe14d")
        box(d, x, y, w, h, 2, 2, 1, 1, "1a1a1a")
        box(d, x, y, w, h, 6, 2, 1, 1, "1a1a1a")
        # luski na czole
        for yy in range(4, 8, 2):
            for xx in range(0, 8, 2):
                box(d, x, y, w, h, xx, yy, 2, 2, "4aa06c" if (xx + yy) % 4 == 0 else "367d53")

    def snout_dec(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, 6, 1, "e8f09c")
        box(d, x, y, w, h, 1, 1, 1, 1, "5a6b2a")
        box(d, x, y, w, h, 4, 1, 1, 1, "5a6b2a")
        box(d, x, y, w, h, 1, 3, 4, 1, "3c4a1a")
        box(d, x, y, w, h, 1, 3, 1, 1, "f5f5f5")
        box(d, x, y, w, h, 4, 3, 1, 1, "f5f5f5")

    b.part("head", "head", parent="body", pivot=(0, 24, 0))
    b.cube((-4, 24, -4), (4, 32, 4), "4aa06c", {"north": head_dec})
    b.cube((-3, 24, -7), (3, 28, -4), "c9d66a", {"north": snout_dec, "east": lambda d, x, y, w, h, base: box(d, x, y, w, h, 1, 1, 2, 1, "5a6b2a"),
                                                   "west": lambda d, x, y, w, h, base: box(d, x, y, w, h, 1, 1, 2, 1, "5a6b2a")})
    for hx in (-3, 2):
        b.cube((hx, 32, -2), (hx + 1, 36, 0), bone, {
            "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 1, "fff3cc"),
        })

    def chest(d, x, y, w, h, base):
        for yy in range(0, 12, 2):
            for xx in range(0, 8, 2):
                box(d, x, y, w, h, xx, yy, 2, 2, "4aa06c" if (xx // 2 + yy // 2) % 2 == 0 else "367d53")
        box(d, x, y, w, h, 1, 2, 6, 9, belly)
        box(d, x, y, w, h, 1, 2, 6, 1, "e8f09c")
        for yy in range(4, 11, 2):
            box(d, x, y, w, h, 2, yy, 4, 1, "b3bf5e")
        box(d, x, y, w, h, 0, 0, 8, 1, scale_l)

    b.part("body", "body", parent=None, pivot=(0, 12, 0))
    b.cube((-4, 12, -3), (4, 24, 3), "3f8f5f", {"north": chest})
    b.cube((-4, 10, -3), (4, 12, 3), "367d53", {
        "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, 8, 1, belly),
    })

    def wing_dec(side):
        def dec(d, x, y, w, h, base):
            # blona ze zyłkami
            for yy in range(0, h, 3):
                box(d, x, y, w, h, 0, yy, w, 1, mem)
            box(d, x, y, w, h, 0, 0, 1, h, "367d53")
            if side > 0:
                box(d, x, y, w, h, 0, 0, w, 1, "4aa06c")
            else:
                box(d, x, y, w, h, 0, 0, w, 1, "4aa06c")
            box(d, x, y, w, h, 2, 2, 3, 3, mem_l)
            box(d, x, y, w, h, w - 5, 3, 3, 3, mem_l)
        return dec

    b.part("dragon_wings", "static", parent="body", pivot=(0, 22, 3))
    b.cube((-18, 11, 3), (-4, 23, 4), "3f9174", {"south": wing_dec(-1), "north": wing_dec(1)})
    b.cube((4, 11, 3), (18, 23, 4), "3f9174", {"south": wing_dec(1), "north": wing_dec(-1)})
    # pazury skrzydel
    b.cube((-19, 22, 3), (-18, 25, 4), bone)
    b.cube((18, 22, 3), (19, 25, 4), bone)

    # ogon
    b.part("dragon_tail", "static", parent="body", pivot=(0, 13, 3))
    b.cube((-2, 10, 3), (2, 14, 17), "3f8f5f", {
        "up": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, 4, 2, "367d53"),),
        "east": lambda d, x, y, w, h, base: [box(d, x, y, w, h, 0, yy, w, 1, "d3dd7a") for yy in range(4, h, 3)],
        "west": lambda d, x, y, w, h, base: [box(d, x, y, w, h, 0, yy, w, 1, "d3dd7a") for yy in range(4, h, 3)],
    })
    b.cube((-1, 11, 17), (1, 13, 23), "367d53", {
        "up": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, 2, 2, belly),
    })
    b.cube((-3, 14, 18), (3, 15, 22), "4aa06c", {
        "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, 6, 1, bone),
    })

    def limb_dec(d, x, y, w, h, base):
        for yy in range(1, 8, 2):
            box(d, x, y, w, h, 0, yy, w, 1, "4aa06c" if yy % 4 == 1 else "367d53")
        box(d, x, y, w, h, 0, 8, w, 2, belly)
        box(d, x, y, w, h, 0, h - 2, w, 2, bone)

    for name, role, x0, x1, px in [("arm_right", "arm_right", 4, 8, 6), ("arm_left", "arm_left", -8, -4, -6)]:
        b.part(name, role, parent="body", pivot=(px, 23, 0))
        b.cube((x0, 12, -2), (x1, 23, 2), "3f8f5f", {"north": limb_dec, "south": limb_dec, "east": limb_dec, "west": limb_dec})
        b.cube((x0 + 1, 24, -1), (x1 - 1, 27, 1), bone, {
            "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 1, "fff3cc"),
        })

    for name, role, x0, x1, px in [("leg_right", "leg_right", 0, 4, 2), ("leg_left", "leg_left", -4, 0, -2)]:
        b.part(name, role, parent="body", pivot=(px, 12, 0))
        b.cube((x0, 3, -2), (x1, 12, 2), "3f8f5f", {"north": limb_dec, "south": limb_dec, "east": limb_dec, "west": limb_dec})
        b.cube((x0, 0, -5), (x1, 3, 2), "367d53", {
            "north": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 1, 1, 2, bone), box(d, x, y, w, h, 3, 1, 1, 2, bone)),
            "up": lambda d, x, y, w, h, base: box(d, x, y, w, h, 2, 1, 4, 2, belly),
        })
    return b.save()


def build_cat():
    b = ModelBuilder("kot", "Kot Łasuch", tw=128, th=128)
    orange = rgb("f09a3e")
    dark = rgb("c97424")
    white = rgb("fff4e0")
    pink = rgb("ff8fa3")

    def head_front(d, x, y, w, h, base):
        # paski na czole
        for sx in (1, 4, 7):
            box(d, x, y, w, h, sx, 0, 1, 3, dark)
        # oczy
        for ex in (1, 6):
            box(d, x, y, w, h, ex, 4, 3, 3, "f5f5f5")
            box(d, x, y, w, h, ex + 1, 4, 1, 3, "3ddc84")
            box(d, x, y, w, h, ex + 1, 5, 1, 1, "111111")
        # biale policzki / pyszczek
        box(d, x, y, w, h, 2, 6, 6, 4, white)
        box(d, x, y, w, h, 4, 6, 2, 2, pink)
        box(d, x, y, w, h, 4, 8, 1, 1, dark)
        box(d, x, y, w, h, 3, 8, 1, 1, dark)
        box(d, x, y, w, h, 6, 8, 1, 1, dark)
        # wasy
        box(d, x, y, w, h, 0, 7, 2, 1, dark)
        box(d, x, y, w, h, 8, 7, 2, 1, dark)
        box(d, x, y, w, h, 0, 9, 2, 1, dark)
        box(d, x, y, w, h, 8, 9, 2, 1, dark)

    b.part("head", "head", parent="body", pivot=(0, 18, 0))
    b.cube((-5, 18, -5), (5, 28, 4), "f2a246", {"north": head_front})
    # uszy
    for name, x0, x1 in [("ear_l", 2, 5), ("ear_r", -5, -2)]:
        b.cube((x0, 28, -3), (x1, 32, 0), "f2a246", {
            "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 1, 1, 1, 2, pink),
        })

    def belly_front(d, x, y, w, h, base):
        for sx in (1, 4):
            box(d, x, y, w, h, sx, 0, 1, 3, dark)
        box(d, x, y, w, h, 1, 3, 6, 7, white)
        box(d, x, y, w, h, 2, 1, 4, 2, "cf3b4a")  # obroza
        box(d, x, y, w, h, 3, 2, 2, 1, "ffd75e")  # dzwoneczek

    b.part("body", "body", parent=None, pivot=(0, 8, 0))
    b.cube((-4, 8, -2), (4, 18, 2), "f09a3e", {"north": belly_front})

    def paw_dec(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, w, 2, dark)
        box(d, x, y, w, h, 0, h - 2, w, 2, white)

    for name, role, x0, x1, px in [("arm_right", "arm_right", 4, 8, 6), ("arm_left", "arm_left", -8, -4, -6)]:
        b.part(name, role, parent="body", pivot=(px, 17, 0))
        b.cube((x0, 9, -1), (x1, 17, 2), "f2a246", {"north": paw_dec, "south": paw_dec, "east": paw_dec, "west": paw_dec, "down": paw_dec})

    for name, role, x0, x1, px in [("leg_right", "leg_right", 1, 4, 2.5), ("leg_left", "leg_left", -4, -1, -2.5)]:
        b.part(name, role, parent="body", pivot=(px, 8, 0))
        b.cube((x0, 0, -2), (x1, 8, 2), "f09a3e", {
            "north": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, w, 4, white), box(d, x, y, w, h, 0, 0, w, 1, pink)),
            "south": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, w, 4, white), box(d, x, y, w, h, 0, 0, w, 1, pink)),
            "east": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 4, white),
            "west": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 4, white),
        })

    # ogon
    b.part("cat_tail", "static", parent="body", pivot=(0, 10, 2))
    b.cube((-1, 11, 2), (1, 25, 3), "f09a3e", {
        "east": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, w, 5, dark), box(d, x, y, w, h, 0, 7, w, 2, dark)),
        "west": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, w, 5, dark), box(d, x, y, w, h, 0, 7, w, 2, dark)),
    })
    b.cube((-1, 25, 2), (1, 30, 3), "fff4e0", {
        "east": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, h - 2, w, 2, "f09a3e"),
        "west": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, h - 2, w, 2, "f09a3e"),
    })
    return b.save()


def build_astronaut():
    b = ModelBuilder("astronauta", "Kosmonauta", tw=128, th=128)
    orange_c = rgb("ff8a3c")
    visor = rgb("e8a93c")

    def helmet_front(d, x, y, w, h, base):
        box(d, x, y, w, h, 1, 2, 8, 5, "e8a93c")
        box(d, x, y, w, h, 1, 2, 8, 1, "ffd77a")
        box(d, x, y, w, h, 2, 3, 2, 2, "ffe9b0")
        box(d, x, y, w, h, 6, 5, 2, 2, "c9862a")
        box(d, x, y, w, h, 2, 4, 1, 2, "c9862a")
        box(d, x, y, w, h, 1, 7, 8, 1, "9fb0ca")
        box(d, x, y, w, h, 0, 0, 10, 1, "ffffff")
        box(d, x, y, w, h, 4, 0, 2, 1, orange_c)
        box(d, x, y, w, h, 8, 1, 1, 2, "3ddc84")

    def helmet_side(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, w, 1, "ffffff")
        box(d, x, y, w, h, 1, 4, w - 2, 2, "c6cfdf")
        box(d, x, y, w, h, 4, 5, 2, 1, orange_c)

    b.part("head", "head", parent="body", pivot=(0, 24, 0))
    b.cube((-5, 24, -5), (5, 33, 5), "eef1f7", {"north": helmet_front, "east": helmet_side, "west": helmet_side})
    b.cube((-4, 23, -4), (4, 24, 4), "9fb0ca", {
        "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 1, 0, 6, 1, orange_c),
    })

    def chest(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, 10, 1, "ffffff")
        box(d, x, y, w, h, 0, 3, 10, 2, orange_c)
        box(d, x, y, w, h, 0, 3, 10, 1, "ffb072")
        box(d, x, y, w, h, 2, 6, 6, 3, "c6cfdf")
        box(d, x, y, w, h, 3, 7, 1, 1, "3ddc84")
        box(d, x, y, w, h, 5, 7, 2, 1, "6b7a94")
        box(d, x, y, w, h, 4, 9, 2, 1, "ff5c7a")
        box(d, x, y, w, h, 0, 10, 10, 2, "b9c2d4")
        box(d, x, y, w, h, 1, 11, 1, 1, "6b7a94")
        box(d, x, y, w, h, 8, 11, 1, 1, "6b7a94")

    def back_dec(d, x, y, w, h, base):
        box(d, x, y, w, h, 1, 2, 8, 9, "c6cfdf")
        box(d, x, y, w, h, 2, 3, 3, 3, "3d6bb3")
        box(d, x, y, w, h, 2, 7, 3, 3, "6b7a94")
        box(d, x, y, w, h, 6, 4, 2, 2, "3ddc84")
        box(d, x, y, w, h, 6, 8, 2, 1, orange_c)

    b.part("body", "body", parent=None, pivot=(0, 12, 0))
    b.cube((-5, 12, -3), (5, 24, 3), "eef1f7", {"north": chest, "south": back_dec})

    # plecak tlenowy
    b.part("astro_backpack", "static", parent="body", pivot=(0, 24, 3))
    b.cube((-4, 13, 3), (4, 25, 6), "dfe4ee", {
        "south": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 1, 1, 2, 9, "b9c2d4"), box(d, x, y, w, h, 5, 1, 2, 9, "b9c2d4"),
                                               box(d, x, y, w, h, 1, 1, 2, 2, orange_c), box(d, x, y, w, h, 5, 1, 2, 2, orange_c),
                                               box(d, x, y, w, h, 1, 5, 2, 1, "6b7a94"), box(d, x, y, w, h, 5, 5, 2, 1, "6b7a94")),
        "up": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 1, 1, 2, 2, "9fb0ca"), box(d, x, y, w, h, 5, 1, 2, 2, "9fb0ca")),
    })
    b.cube((3, 25, 4), (4, 30, 5), "9fb0ca", {
        "south": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 1, "ff5c7a"),
    })

    def arm_dec(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, w, 2, "f8faff")
        box(d, x, y, w, h, 0, 2, w, 1, orange_c)
        box(d, x, y, w, h, 0, 5, w, 1, "b9c2d4")
        box(d, x, y, w, h, 0, 8, w, 1, "b9c2d4")
        box(d, x, y, w, h, 0, 9, w, 2, "6b7a94")

    for name, role, x0, x1, px in [("arm_right", "arm_right", 6, 10, 8), ("arm_left", "arm_left", -10, -6, -8)]:
        b.part(name, role, parent="body", pivot=(px, 23, 0))
        b.cube((x0 - (1 if px > 0 else 0), 20, -3), (x1 + (0 if px > 0 else 1), 24, 3), "eef1f7", {
            "north": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, w, 1, "ffffff"), box(d, x, y, w, h, 0, h - 2, w, 2, orange_c)),
            "east": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, w, 1, "ffffff"), box(d, x, y, w, h, 0, h - 2, w, 2, orange_c)),
            "west": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, w, 1, "ffffff"), box(d, x, y, w, h, 0, h - 2, w, 2, orange_c)),
        })
        b.cube((x0, 12, -2), (x1, 20, 2), "eef1f7", {"north": arm_dec, "south": arm_dec, "east": arm_dec, "west": arm_dec})
        b.cube((x0, 10, -2), (x1, 12, 2), "6b7a94", {"north": arm_dec, "east": arm_dec, "west": arm_dec})

    def leg_dec(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, w, 1, "ffffff")
        box(d, x, y, w, h, 0, 2, w, 1, orange_c)
        box(d, x, y, w, h, 0, 6, w, 1, "b9c2d4")
        box(d, x, y, w, h, 0, 7, w, 2, "6b7a94")

    for name, role, x0, x1, px in [("leg_right", "leg_right", 1, 5, 3), ("leg_left", "leg_left", -5, -1, -3)]:
        b.part(name, role, parent="body", pivot=(px, 12, 0))
        b.cube((x0, 3, -2), (x1, 12, 2), "eef1f7", {"north": leg_dec, "south": leg_dec, "east": leg_dec, "west": leg_dec})
        b.cube((x0, 0, -3), (x1, 3, 3), "6b7a94", {
            "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 1, "9fb0ca"),
            "east": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 1, "9fb0ca"),
            "west": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, w, 1, "9fb0ca"),
        })
    return b.save()


def build_ninja():
    b = ModelBuilder("cien", "Cień", tw=128, th=128)
    purple = rgb("8a5cff")
    purple_l = rgb("b79cff")
    red = rgb("c0392b")

    def mask_front(d, x, y, w, h, base):
        # pas z oczami
        box(d, x, y, w, h, 0, 2, 6, 2, "c9cedc")
        box(d, x, y, w, h, 1, 2, 1, 1, "b79cff")
        box(d, x, y, w, h, 4, 2, 1, 1, "b79cff")
        box(d, x, y, w, h, 1, 3, 4, 1, "7a52e0")
        # maska
        box(d, x, y, w, h, 0, 5, 6, 3, "2a2438")
        box(d, x, y, w, h, 1, 6, 4, 1, "3a3150")
        box(d, x, y, w, h, 0, 0, 6, 1, "242733")

    def head_side(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 2, w, 2, "c9cedc")
        box(d, x, y, w, h, 0, 5, w, 3, "2a2438")
        box(d, x, y, w, h, 1, 3, w - 2, 1, purple)

    b.part("head", "head", parent="body", pivot=(0, 24, 0))
    b.cube((-3, 24, -3), (3, 32, 3), "242733", {"north": mask_front, "east": head_side, "west": head_side,
                                                  "south": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 2, w, 2, "c9cedc"), box(d, x, y, w, h, 1, 3, w - 2, 1, purple))})
    # chustka / ogon opaski z tylu glowy
    b.cube((-1, 27, 3), (1, 29, 4), purple, {"south": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, 2, 1, purple_l)})
    b.cube((1, 20, 3), (2, 28, 4), purple, {
        "south": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, 1, 2, purple_l), box(d, x, y, w, h, 0, h - 2, 1, 2, purple_l)),
    })
    b.cube((-2, 22, 3), (0, 28, 4), purple, {
        "south": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, 2, 2, purple_l), box(d, x, y, w, h, 1, 2, 1, h - 4, purple_l)),
    })

    def chest(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, 6, 1, "333748")
        box(d, x, y, w, h, 0, 2, 6, 1, purple)
        box(d, x, y, w, h, 2, 3, 2, 2, purple_l)
        box(d, x, y, w, h, 1, 5, 4, 1, "7a52e0")
        box(d, x, y, w, h, 0, 8, 6, 2, "1a1c25")  # pas
        box(d, x, y, w, h, 2, 8, 2, 2, purple)  # klamra
        box(d, x, y, w, h, 0, 10, 6, 2, "1a1c25")

    def back_dec(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, 6, 1, "333748")
        box(d, x, y, w, h, 0, 2, 6, 1, purple)
        box(d, x, y, w, h, 0, 8, 6, 2, "1a1c25")
        box(d, x, y, w, h, 1, 3, 4, 3, "2a2438")
        box(d, x, y, w, h, 2, 4, 2, 1, purple_l)

    b.part("body", "body", parent=None, pivot=(0, 12, 0))
    b.cube((-3, 12, -2), (3, 24, 2), "22242e", {"north": chest, "south": back_dec})

    # katana na plecach (obrocona wzgledem pivotu)
    b.part("ninja_katana", "static", parent="body", pivot=(0, 19, 3), rotation=(0, 0, -32))
    b.cube((-1, 2, 3), (0, 10, 4), "2a1a12", {
        "south": lambda d, x, y, w, h, base: [box(d, x, y, w, h, 0, yy, 1, 1, "d4a32c") for yy in range(0, h, 2)],
    })
    b.cube((-2, 10, 3), (1, 11, 5), "d4a32c", {
        "south": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 0, 3, 1, "ffd75e"),
    })
    b.cube((-1, 11, 3), (0, 31, 4), "cfd8ea", {
        "south": lambda d, x, y, w, h, base: (box(d, x, y, w, h, 0, 0, 1, 2, "9aa7c2"), box(d, x, y, w, h, 0, h - 3, 1, 3, "f4f8ff"),
                                               box(d, x, y, w, h, 0, 5, 1, 1, purple)),
    })

    def sleeve(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, w, 2, "333748")
        box(d, x, y, w, h, 0, 2, w, 1, purple)
        box(d, x, y, w, h, 0, 4, w, 2, "2a2438")
        box(d, x, y, w, h, 0, 8, w, 1, purple_l)
        box(d, x, y, w, h, 0, 9, w, 2, "3a3150")

    for name, role, x0, x1, px in [("arm_right", "arm_right", 3, 6, 4.5), ("arm_left", "arm_left", -6, -3, -4.5)]:
        b.part(name, role, parent="body", pivot=(px, 23, 0))
        b.cube((x0, 13, -1), (x1, 23, 2), "242733", {"north": sleeve, "south": sleeve, "east": sleeve, "west": sleeve})
        b.cube((x0, 11, -1), (x1, 13, 2), "c9cedc", {
            "north": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 1, w, 1, "6b7285"),
            "east": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 1, w, 1, "6b7285"),
            "west": lambda d, x, y, w, h, base: box(d, x, y, w, h, 0, 1, w, 1, "6b7285"),
        })

    def leg_dec(d, x, y, w, h, base):
        box(d, x, y, w, h, 0, 0, w, 1, "2f3345")
        box(d, x, y, w, h, 0, 4, w, 1, purple)
        box(d, x, y, w, h, 0, 7, w, 2, "3a3150")
        box(d, x, y, w, h, 0, 9, w, 3, "1a1c25")
        box(d, x, y, w, h, 0, 9, w, 1, "6b7285")

    for name, role, x0, x1, px in [("leg_right", "leg_right", 0, 3, 1.5), ("leg_left", "leg_left", -3, 0, -1.5)]:
        b.part(name, role, parent="body", pivot=(px, 12, 0))
        b.cube((x0, 0, -1), (x1, 12, 2), "1f2233", {"north": leg_dec, "south": leg_dec, "east": leg_dec, "west": leg_dec})
    return b.save()


# =====================================================================  MODELE MOBOW
# Wlasne tekstury (rysowane proceduralnie) w klimacie mobow z Minecrafta, z animacjami Blockbench.

def rnd(*key):
    """Deterministyczny generator losowy - te same tekstury przy kazdym uruchomieniu."""
    return random.Random(zlib.crc32("|".join(str(k) for k in key).encode("utf-8")))


def mottle(d, x, y, w, h, palette, key, weights=None, shade=(8, -16)):
    """Wypelnia twarz kostki 'szumem' z palety (jak tekstury w Minecrafcie) z lekkim cieniem od gory do dolu."""
    r = rnd(key, x, y, w, h)
    for yy in range(h):
        t = yy / max(1, h - 1)
        delta = round(shade[0] + (shade[1] - shade[0]) * t)
        for xx in range(w):
            c = r.choices(palette, weights)[0]
            d.point((x + xx, y + yy), fill=adj(c, delta))


def pset(d, x, y, pts, color):
    c = color if isinstance(color, tuple) else rgb(color)
    for (px, py) in pts:
        d.point((x + px, y + py), fill=c)


def hline(d, x, y, x0, x1, yy, color):
    c = color if isinstance(color, tuple) else rgb(color)
    d.line([(x + x0, y + yy), (x + x1, y + yy)], fill=c)


def vline(d, x, y, xx, y0, y1, color):
    c = color if isinstance(color, tuple) else rgb(color)
    d.line([(x + xx, y + y0), (x + xx, y + y1)], fill=c)


def P(*hexes):
    return [rgb(h) for h in hexes]


# ---------------------------------------------------------------- Creeper
def build_creeper():
    b = ModelBuilder("creeper", "Creeper", tw=128, th=128, scale=1.15)
    greens = P("5fbe4c", "4fa63f", "72d05b", "41913a", "8ade72", "367a2e", "a7e893", "c6d8bd")
    wts = [6, 6, 4, 3, 2, 2, 1, 1]
    dark, darker = rgb("1c241a"), rgb("0b0f0a")

    def skin(key):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, greens, (key, face), wts)
        return paint

    def head(d, x, y, w, h, face):
        mottle(d, x, y, w, h, greens, ("head", face), wts, shade=(10, -10))
        if face == "north":
            # oczy
            box(d, x, y, w, h, 1, 2, 2, 2, dark)
            box(d, x, y, w, h, 5, 2, 2, 2, dark)
            pset(d, x, y, [(2, 3), (5, 3)], darker)
            # paszcza
            box(d, x, y, w, h, 3, 4, 2, 1, dark)
            box(d, x, y, w, h, 2, 5, 4, 2, dark)
            box(d, x, y, w, h, 3, 5, 2, 2, darker)
            pset(d, x, y, [(2, 7), (5, 7)], dark)

    def leg(key):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, greens, (key, face), wts, shade=(4, -24))
            if face not in ("up", "down"):
                hline(d, x, y, 0, w - 1, h - 1, adj(rgb("2b5e24"), 0))
        return paint

    # pivot tulowia na ziemi: nadymanie (skala) rosnie w gore, nogi nie wchodza w ziemie
    b.part("body", "body", parent=None, pivot=(0, 0, 0))
    b.paint_cube((-4, 6, -2), (4, 18, 2), skin("body"))
    b.part("head", "head", parent="body", pivot=(0, 18, 0))
    b.paint_cube((-4, 18, -4), (4, 26, 4), head)
    for name, role, x0, z0, pv in [("leg_right", "leg_right", 0, -6, (2, 6, -2)), ("leg_left", "leg_left", -4, -6, (-2, 6, -2)),
                                    ("noga_tyl_prawa", "static", 0, 2, (2, 6, 2)), ("noga_tyl_lewa", "static", -4, 2, (-2, 6, 2))]:
        b.part(name, role, parent="body", pivot=pv)
        b.paint_cube((x0, 0, z0), (x0 + 4, 6, z0 + 4), leg(name))

    gait = lambda a: [(0, [a, 0, 0], "catmullrom"), (0.3, [-a, 0, 0], "catmullrom"), (0.6, [a, 0, 0], "catmullrom")]
    b.anim("animation.creeper.walk", 0.6, {
        "leg_right": {"rotation": gait(28)}, "noga_tyl_lewa": {"rotation": gait(28)},
        "leg_left": {"rotation": gait(-28)}, "noga_tyl_prawa": {"rotation": gait(-28)},
        "head": {"rotation": [(0, [0, 0, 2], "catmullrom"), (0.3, [0, 0, -2], "catmullrom"), (0.6, [0, 0, 2], "catmullrom")]},
    })
    b.anim("animation.creeper.idle", 3.0, {
        "head": {"rotation": [(0, [0, 0, 0], "catmullrom"), (1.5, [3, 6, 0], "catmullrom"), (3.0, [0, 0, 0], "catmullrom")]},
        "body": {"scale": [(0, [1, 1, 1], "catmullrom"), (1.5, [1.02, 1.03, 1.02], "catmullrom"), (3.0, [1, 1, 1], "catmullrom")]},
    })
    # "atak" = nadymanie sie jak przed wybuchem
    swell = [(0, [1, 1, 1]), (0.12, [1.18, 1.12, 1.18], "catmullrom"), (0.24, [1.08, 1.05, 1.08], "catmullrom"),
             (0.36, [1.22, 1.15, 1.22], "catmullrom"), (0.6, [1, 1, 1], "catmullrom")]
    b.anim("animation.creeper.attack", 0.6, {"body": {"scale": swell}}, loop="once")
    b.anim("animation.creeper.sneak", 1.0, {
        "leg_right": {"rotation": [(0, [-12, 0, 0])]}, "leg_left": {"rotation": [(0, [-12, 0, 0])]},
        "noga_tyl_prawa": {"rotation": [(0, [12, 0, 0])]}, "noga_tyl_lewa": {"rotation": [(0, [12, 0, 0])]},
    })
    return b.save()


# ---------------------------------------------------------------- Zombie
def build_zombie():
    b = ModelBuilder("zombie", "Zombie", tw=128, th=128)
    skin = P("5f9d4a", "4f8a3e", "6aab53", "44783a", "77b25f")
    skin_w = [5, 4, 2, 2, 1]
    shirt = P("2e9aa6", "288893", "37aab6", "1f747e")
    pants = P("4646a8", "3c3c94", "5050b8", "35357f")
    shoe = P("5a5a5a", "4b4b4b", "666666")
    eye = rgb("1d2a1b")

    def head(d, x, y, w, h, face):
        mottle(d, x, y, w, h, skin, ("zhead", face), skin_w, shade=(8, -12))
        if face == "up":
            mottle(d, x, y, w, h, P("3e6a32", "355d2b", "48773a"), ("zhair", face))
        elif face == "north":
            hline(d, x, y, 0, 7, 0, rgb("3e6a32"))
            hline(d, x, y, 1, 2, 2, rgb("3f6e33"))
            hline(d, x, y, 5, 6, 2, rgb("3f6e33"))
            box(d, x, y, w, h, 1, 3, 2, 1, eye)
            box(d, x, y, w, h, 5, 3, 2, 1, eye)
            pset(d, x, y, [(2, 3), (5, 3)], rgb("0f1a10"))
            box(d, x, y, w, h, 3, 4, 2, 2, rgb("4a7f3c"))
            pset(d, x, y, [(3, 5), (4, 5)], rgb("3b6630"))
            hline(d, x, y, 2, 5, 6, rgb("2a3d24"))
            pset(d, x, y, [(3, 7), (4, 7)], rgb("2a3d24"))
        elif face in ("east", "west", "south"):
            hline(d, x, y, 0, 7, 0, rgb("3e6a32"))
            hline(d, x, y, 0, 7, 1, rgb("3e6a32"))
            if face == "south":
                hline(d, x, y, 1, 6, 2, rgb("3e6a32"))

    def body(d, x, y, w, h, face):
        mottle(d, x, y, w, h, shirt, ("zshirt", face), [4, 4, 2, 2])
        if face in ("north", "south"):
            r = rnd("tear", face)
            # podarty dol koszuli
            for xx in range(w):
                for yy in range(h - 1 - r.randint(0, 2), h):
                    d.point((x + xx, y + yy), fill=r.choice(skin))
            if face == "north":
                hline(d, x, y, 2, 5, 0, rgb("1a636b"))
                pset(d, x, y, [(3, 1), (4, 1)], rgb("1a636b"))
                pset(d, x, y, [(5, 5), (6, 5), (5, 6)], r.choice(skin))
                pset(d, x, y, [(1, 8), (2, 8)], r.choice(skin))
        elif face in ("east", "west"):
            hline(d, x, y, 0, w - 1, h - 1, skin[1])

    def arm(key):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, skin, (key, face), skin_w, shade=(4, -14))
            if face not in ("up", "down"):
                r = rnd(key, "sleeve", face)
                for xx in range(w):
                    for yy in range(0, 4 + r.randint(0, 1)):
                        d.point((x + xx, y + yy), fill=r.choice(shirt))
            elif face == "up":
                mottle(d, x, y, w, h, shirt, (key, "upsh"))
        return paint

    def leg(key):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, pants, (key, face), [4, 4, 2, 2], shade=(6, -12))
            if face not in ("up", "down"):
                for yy in (h - 2, h - 1):
                    for xx in range(w):
                        d.point((x + xx, y + yy), fill=rnd(key, xx, yy, face).choice(shoe))
            elif face == "down":
                mottle(d, x, y, w, h, shoe, (key, "sole"))
        return paint

    b.part("body", "body", parent=None, pivot=(0, 12, 0))
    b.paint_cube((-4, 12, -2), (4, 24, 2), body)
    b.part("head", "head", parent="body", pivot=(0, 24, 0))
    b.paint_cube((-4, 24, -4), (4, 32, 4), head)
    for name, role, x0, px in [("arm_right", "arm_right", 4, 5), ("arm_left", "arm_left", -8, -5)]:
        b.part(name, role, parent="body", pivot=(px, 22, 0))
        b.paint_cube((x0, 12, -2), (x0 + 4, 24, 2), arm(name))
    for name, role, x0, px in [("leg_right", "leg_right", 0, 2), ("leg_left", "leg_left", -4, -2)]:
        b.part(name, role, parent="body", pivot=(px, 12, 0))
        b.paint_cube((x0, 0, -2), (x0 + 4, 12, 2), leg(name))

    # rece zawsze wyciagniete przed siebie, lekko sie chwieja
    b.anim("animation.zombie.rece", 2.0, {
        "arm_right": {"rotation": [(0, ["-84 + math.sin(query.life_time * 110) * 3", 0, "2 + math.cos(query.life_time * 90) * 2"])]},
        "arm_left": {"rotation": [(0, ["-84 - math.sin(query.life_time * 110) * 3", 0, "-2 - math.cos(query.life_time * 90) * 2"])]},
    })
    # chwiejny chod: rece nie machaja (jak u zombie w grze), glowa i tulow sie kolysza
    sway = lambda a: [(0, [0, 0, a], "catmullrom"), (0.5, [0, 0, -a], "catmullrom"), (1.0, [0, 0, a], "catmullrom")]
    step = lambda a: [(0, [a, 0, 0], "catmullrom"), (0.5, [-a, 0, 0], "catmullrom"), (1.0, [a, 0, 0], "catmullrom")]
    b.anim("animation.zombie.walk", 1.0, {
        "leg_right": {"rotation": step(30)}, "leg_left": {"rotation": step(-30)},
        "arm_right": {"rotation": [(0, [0, 0, 0])]}, "arm_left": {"rotation": [(0, [0, 0, 0])]},
        "head": {"rotation": sway(5)}, "body": {"rotation": sway(-3)},
    })
    b.anim("animation.zombie.idle", 4.0, {
        "head": {"rotation": [(0, [0, 0, 0], "catmullrom"), (1.4, [4, 0, 6], "catmullrom"), (2.6, [2, -8, -3], "catmullrom"),
                              (4.0, [0, 0, 0], "catmullrom")]},
    })
    b.anim("animation.zombie.attack", 0.5, {
        "arm_right": {"rotation": [(0, [0, 0, 0]), (0.15, [-28, 0, 0], "catmullrom"), (0.5, [0, 0, 0], "catmullrom")]},
        "arm_left": {"rotation": [(0, [0, 0, 0]), (0.2, [-22, 0, 0], "catmullrom"), (0.5, [0, 0, 0], "catmullrom")]},
    }, loop="once")
    return b.save()


# ---------------------------------------------------------------- Szkielet
def build_skeleton():
    b = ModelBuilder("szkielet", "Szkielet", tw=128, th=128)
    bone = P("d9d9d9", "c8c8c8", "bdbdbd", "e8e8e8", "adadad")
    bw = [5, 4, 3, 2, 1]
    sock, deep = rgb("2e2e2e"), rgb("141414")

    def skull(d, x, y, w, h, face):
        mottle(d, x, y, w, h, bone, ("skull", face), bw, shade=(12, -10))
        if face == "north":
            box(d, x, y, w, h, 1, 3, 2, 2, sock)
            box(d, x, y, w, h, 5, 3, 2, 2, sock)
            pset(d, x, y, [(2, 4), (5, 4)], deep)
            pset(d, x, y, [(3, 5), (4, 5)], rgb("4a4a4a"))
            hline(d, x, y, 1, 6, 6, rgb("3a3a3a"))
            pset(d, x, y, [(2, 6), (4, 6), (6, 6)], rgb("d0d0d0"))
            hline(d, x, y, 2, 5, 7, rgb("8f8f8f"))
        elif face in ("east", "west"):
            pset(d, x, y, [(5, 5), (6, 5), (5, 6)], rgb("8a8a8a"))

    def bones(key, joints=()):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, bone, (key, face), bw, shade=(6, -14))
            if face not in ("up", "down"):
                for j in joints:
                    hline(d, x, y, 0, w - 1, j, rgb("9a9a9a"))
        return paint

    def spine(d, x, y, w, h, face):
        mottle(d, x, y, w, h, P("a9a9a9", "999999", "b8b8b8"), ("spine", face))
        if face not in ("up", "down"):
            for yy in range(1, h, 2):
                hline(d, x, y, 0, w - 1, yy, rgb("7d7d7d"))

    def rib(key):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, bone, (key, face), bw, shade=(10, -6))
            if face == "north":
                pset(d, x, y, [(w // 2 - 1, 0), (w // 2, 0)], rgb("a0a0a0"))
        return paint

    b.part("body", "body", parent=None, pivot=(0, 12, 0))
    b.paint_cube((-1, 12, -1), (1, 24, 1), spine)
    for i, yy in enumerate((22, 20, 18, 16)):
        b.paint_cube((-4, yy, -2), (4, yy + 1, 2), rib(f"rib{i}"))
    b.paint_cube((-4, 23, -2), (4, 24, 2), rib("shoulder"))
    b.paint_cube((-4, 12, -2), (4, 14, 2), bones("pelvis"))
    b.part("head", "head", parent="body", pivot=(0, 24, 0))
    b.paint_cube((-4, 24, -4), (4, 32, 4), skull)
    for name, role, x0, px in [("arm_right", "arm_right", 4, 5), ("arm_left", "arm_left", -6, -5)]:
        b.part(name, role, parent="body", pivot=(px, 22, 0))
        b.paint_cube((x0, 12, -1), (x0 + 2, 24, 1), bones(name, joints=(6,)))
    for name, role, x0, px in [("leg_right", "leg_right", 1, 2), ("leg_left", "leg_left", -3, -2)]:
        b.part(name, role, parent="body", pivot=(px, 12, 0))
        b.paint_cube((x0, 0, -1), (x0 + 2, 12, 1), bones(name, joints=(5,)))

    # rozglada sie czujnie i lekko klekocze szczeka (drganie glowy)
    b.anim("animation.szkielet.idle", 3.2, {
        "head": {"rotation": [(0, [0, 0, 0], "catmullrom"), (0.8, [-4, 14, 3], "catmullrom"), (1.6, [0, 0, 0], "catmullrom"),
                              (2.4, [-4, -14, -3], "catmullrom"), (3.2, [0, 0, 0], "catmullrom")]},
    })
    b.anim("animation.szkielet.attack", 0.4, {
        "head": {"rotation": [(0, [0, 0, 0]), (0.1, [-10, 0, 0], "catmullrom"), (0.4, [0, 0, 0], "catmullrom")]},
    }, loop="once")
    return b.save()


# ---------------------------------------------------------------- Enderman
def build_enderman():
    b = ModelBuilder("enderman", "Enderman", tw=128, th=128)
    black = P("161616", "1b1b1b", "121212", "201e24", "1d1822", "2a1f33")
    bw = [6, 5, 4, 2, 2, 1]
    eye_o, eye_i, glow = rgb("d35cf5"), rgb("f6c8ff"), rgb("5e2479")

    def head(d, x, y, w, h, face):
        mottle(d, x, y, w, h, black, ("ehead", face), bw, shade=(6, -4))
        if face == "north":
            for ex in (0, 5):
                hline(d, x, y, ex, ex + 2, 4, eye_o)
                pset(d, x, y, [(ex + 1, 4)], eye_i)
                hline(d, x, y, ex, ex + 2, 5, glow)
                pset(d, x, y, [(ex + 1, 3)], glow)

    def dark(key):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, black, (key, face), bw, shade=(4, -6))
        return paint

    b.part("body", "body", parent=None, pivot=(0, 24, 0))
    b.paint_cube((-4, 24, -2), (4, 36, 2), dark("ebody"))
    b.part("head", "head", parent="body", pivot=(0, 36, 0))
    b.paint_cube((-4, 36, -4), (4, 44, 4), head)
    for name, role, x0, px in [("arm_right", "arm_right", 4, 5), ("arm_left", "arm_left", -6, -5)]:
        b.part(name, role, parent="body", pivot=(px, 35, 0))
        b.paint_cube((x0, 8, -1), (x0 + 2, 36, 1), dark(name))
    for name, role, x0, px in [("leg_right", "leg_right", 0, 1.5), ("leg_left", "leg_left", -3, -1.5)]:
        b.part(name, role, parent="body", pivot=(px, 24, 0))
        b.paint_cube((x0, 0, -1), (x0 + 3, 24, 1), dark(name))

    # dlugie, plynne kroki
    step = lambda a: [(0, [a, 0, 0], "catmullrom"), (0.6, [-a, 0, 0], "catmullrom"), (1.2, [a, 0, 0], "catmullrom")]
    b.anim("animation.enderman.walk", 1.2, {
        "leg_right": {"rotation": step(22)}, "leg_left": {"rotation": step(-22)},
        "arm_right": {"rotation": step(-16)}, "arm_left": {"rotation": step(16)},
    })
    b.anim("animation.enderman.idle", 2.4, {
        "head": {"rotation": [(0, [0, 0, 0], "catmullrom"), (1.2, [0, 0, 4], "catmullrom"), (2.4, [0, 0, 0], "catmullrom")]},
        "arm_right": {"rotation": [(0, [0, 0, 2], "catmullrom"), (1.2, [0, 0, 5], "catmullrom"), (2.4, [0, 0, 2], "catmullrom")]},
        "arm_left": {"rotation": [(0, [0, 0, -2], "catmullrom"), (1.2, [0, 0, -5], "catmullrom"), (2.4, [0, 0, -2], "catmullrom")]},
    })
    # gniew: glowa drzy, rece unosza sie
    b.anim("animation.enderman.attack", 0.7, {
        "head": {"position": [(0, ["math.sin(query.anim_time * 2400) * 0.6", "math.cos(query.anim_time * 2000) * 0.4", 0])],
                 "rotation": [(0, [0, 0, 0]), (0.1, [-12, 0, 0], "catmullrom"), (0.7, [0, 0, 0], "catmullrom")]},
        "arm_right": {"rotation": [(0, [0, 0, 0]), (0.2, [-40, 0, 12], "catmullrom"), (0.7, [0, 0, 0], "catmullrom")]},
        "arm_left": {"rotation": [(0, [0, 0, 0]), (0.2, [-40, 0, -12], "catmullrom"), (0.7, [0, 0, 0], "catmullrom")]},
    }, loop="once")
    return b.save()


# ---------------------------------------------------------------- Zelazny golem
def build_golem():
    b = ModelBuilder("golem", "Żelazny golem", tw=128, th=128)
    iron = P("d6d0c6", "c7c0b4", "bab2a5", "aaa294", "e3ddd3", "9c9487")
    iw = [6, 6, 4, 3, 2, 1]
    vine = P("3f7d2a", "4f9634", "2f6220", "5aa63c")
    crack = rgb("7d766b")

    def iron_face(key, vines=0, cracks=2):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, iron, (key, face), iw, shade=(10, -16))
            r = rnd(key, "detail", face)
            if face in ("up", "down"):
                return
            for _ in range(cracks):
                cx, cy = r.randrange(w), r.randrange(h)
                for _ in range(r.randint(2, 4)):
                    if 0 <= cx < w and 0 <= cy < h:
                        d.point((x + cx, y + cy), fill=crack)
                    cx += r.choice((-1, 0, 1))
                    cy += 1
            for _ in range(vines):
                vx = r.randrange(w)
                ln = r.randint(h // 3, h - 1)
                for yy in range(ln):
                    d.point((x + vx, y + yy), fill=r.choice(vine))
                    if r.random() < 0.3 and vx + 1 < w:
                        d.point((x + vx + 1, y + yy), fill=r.choice(vine))
                    if r.random() < 0.15:
                        vx = max(0, min(w - 1, vx + r.choice((-1, 1))))
        return paint

    def head(d, x, y, w, h, face):
        iron_face("ghead", vines=0, cracks=1)(d, x, y, w, h, face)
        if face == "north":
            hline(d, x, y, 0, 7, 3, rgb("6e665b"))
            hline(d, x, y, 1, 6, 4, rgb("8c8478"))
            box(d, x, y, w, h, 1, 5, 2, 1, rgb("2a1410"))
            box(d, x, y, w, h, 5, 5, 2, 1, rgb("2a1410"))
            pset(d, x, y, [(2, 5), (5, 5)], rgb("a3281c"))
            hline(d, x, y, 2, 5, 9, rgb("8c8478"))

    b.part("body", "body", parent=None, pivot=(0, 13, 0))
    b.paint_cube((-9, 18, -6), (9, 30, 5), iron_face("gchest", vines=3, cracks=4))
    b.paint_cube((-5, 13, -3), (5, 18, 3), iron_face("gwaist", vines=1, cracks=1))
    b.part("head", "head", parent="body", pivot=(0, 28, -2))
    b.paint_cube((-4, 28, -7), (4, 38, 1), head)
    b.paint_cube((-1, 29, -9), (1, 33, -7), iron_face("gnose", cracks=0))
    for name, role, x0, px, vines in [("arm_right", "arm_right", 9, 11, 2), ("arm_left", "arm_left", -13, -11, 0)]:
        b.part(name, role, parent="body", pivot=(px, 28, 0))
        b.paint_cube((x0, 1, -3), (x0 + 4, 30, 3), iron_face(name, vines=vines, cracks=3))
    for name, role, x0, px, vines in [("leg_right", "leg_right", 1, 3.5, 0), ("leg_left", "leg_left", -6, -3.5, 1)]:
        b.part(name, role, parent="body", pivot=(px, 13, 0))
        b.paint_cube((x0, 0, -2), (x0 + 5, 13, 3), iron_face(name, vines=vines, cracks=2))

    # ciezki krok: rece wahaja sie szeroko, tulow sie kolysze
    step = lambda a: [(0, [a, 0, 0], "catmullrom"), (0.7, [-a, 0, 0], "catmullrom"), (1.4, [a, 0, 0], "catmullrom")]
    b.anim("animation.golem.walk", 1.4, {
        "leg_right": {"rotation": step(24)}, "leg_left": {"rotation": step(-24)},
        "arm_right": {"rotation": step(-30)}, "arm_left": {"rotation": step(30)},
        "body": {"rotation": [(0, [0, 0, 2], "catmullrom"), (0.7, [0, 0, -2], "catmullrom"), (1.4, [0, 0, 2], "catmullrom")]},
    })
    b.anim("animation.golem.idle", 5.0, {
        "head": {"rotation": [(0, [0, 0, 0], "catmullrom"), (2.0, [3, 10, 0], "catmullrom"), (3.5, [3, -6, 0], "catmullrom"),
                              (5.0, [0, 0, 0], "catmullrom")]},
        "body": {"scale": [(0, [1, 1, 1], "catmullrom"), (2.5, [1.015, 1.02, 1.015], "catmullrom"), (5.0, [1, 1, 1], "catmullrom")]},
    })
    # uderzenie obiema rekami z gory
    b.anim("animation.golem.attack", 0.8, {
        "arm_right": {"rotation": [(0, [0, 0, 0]), (0.22, [-120, 0, 0], "catmullrom"), (0.42, [-20, 0, 0], "catmullrom"), (0.8, [0, 0, 0], "catmullrom")]},
        "arm_left": {"rotation": [(0, [0, 0, 0]), (0.22, [-120, 0, 0], "catmullrom"), (0.42, [-20, 0, 0], "catmullrom"), (0.8, [0, 0, 0], "catmullrom")]},
        "body": {"rotation": [(0, [0, 0, 0]), (0.22, [-6, 0, 0], "catmullrom"), (0.42, [6, 0, 0], "catmullrom"), (0.8, [0, 0, 0], "catmullrom")]},
    }, loop="once")
    return b.save()


# ---------------------------------------------------------------- Blaze
def build_blaze():
    b = ModelBuilder("blaze", "Blaze", tw=128, th=128)
    gold = P("ffd23a", "ffbf1f", "f7a61b", "ffe27a", "e8901a")
    gw = [5, 5, 3, 2, 2]
    smoke = P("4a3b2e", "5b4836", "3a2e24", "6b5340")
    ember = P("ff9a1f", "ffcf4a")

    def head(d, x, y, w, h, face):
        mottle(d, x, y, w, h, gold, ("bhead", face), gw, shade=(14, -18))
        if face == "north":
            hline(d, x, y, 0, 7, 2, rgb("c8700f"))
            box(d, x, y, w, h, 1, 3, 2, 1, rgb("3a1704"))
            box(d, x, y, w, h, 5, 3, 2, 1, rgb("3a1704"))
            pset(d, x, y, [(1, 3), (6, 3)], rgb("6b2a06"))
            hline(d, x, y, 2, 5, 5, rgb("b85c0c"))
            hline(d, x, y, 1, 6, 6, rgb("8a3f07"))
        elif face == "up":
            mottle(d, x, y, w, h, P("ffe27a", "fff1b0", "ffd23a"), ("btop", face))

    def core(d, x, y, w, h, face):
        mottle(d, x, y, w, h, smoke, ("bcore", face), shade=(-4, -20))
        r = rnd("embers", face)
        for _ in range(4):
            d.point((x + r.randrange(w), y + r.randrange(h)), fill=r.choice(ember))

    def rod(key):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, P("f6b52a", "ffd34d", "eaa020"), (key, face), shade=(12, -14))
            if face not in ("up", "down"):
                for yy in range(2, h, 3):
                    hline(d, x, y, 0, w - 1, yy, rgb("b8670f"))
        return paint

    b.part("body", "body", parent=None, pivot=(0, 12, 0))
    b.paint_cube((-2, 10, -2), (2, 24, 2), core)
    b.part("head", "head", parent="body", pivot=(0, 24, 0))
    b.paint_cube((-4, 24, -4), (4, 32, 4), head)
    rings = [("pierscien_gorny", 7, 15), ("pierscien_srodkowy", 5, 8), ("pierscien_dolny", 3, 1)]
    for ri, (name, rad, y0) in enumerate(rings):
        b.part(name, "static", parent="body", pivot=(0, y0 + 4, 0))
        for k, (ox, oz) in enumerate([(rad, 0), (-rad, 0), (0, rad), (0, -rad)]):
            b.paint_cube((ox - 1, y0, oz - 1), (ox + 1, y0 + 8, oz + 1), rod((name, k)))

    # pierscienie pretow wiruja w rozne strony, cialo unosi sie i opada
    b.anim("animation.blaze.wirowanie", 4.0, {
        "pierscien_gorny": {"rotation": [(0, [0, "query.life_time * 70", 0])]},
        "pierscien_srodkowy": {"rotation": [(0, [0, "query.life_time * -55", 0])],
                               "position": [(0, [0, "math.sin(query.life_time * 140) * 0.8", 0])]},
        "pierscien_dolny": {"rotation": [(0, [0, "query.life_time * 95", 0])],
                            "position": [(0, [0, "math.sin(query.life_time * 140 + 90) * 0.8", 0])]},
        "body": {"position": [(0, [0, "1.5 + math.sin(query.life_time * 90) * 1.2", 0])]},
    })
    b.anim("animation.blaze.attack", 0.5, {
        "pierscien_gorny": {"scale": [(0, [1, 1, 1]), (0.15, [1.35, 1, 1.35], "catmullrom"), (0.5, [1, 1, 1], "catmullrom")]},
        "pierscien_srodkowy": {"scale": [(0, [1, 1, 1]), (0.2, [1.35, 1, 1.35], "catmullrom"), (0.5, [1, 1, 1], "catmullrom")]},
        "head": {"rotation": [(0, [0, 0, 0]), (0.12, [-14, 0, 0], "catmullrom"), (0.5, [0, 0, 0], "catmullrom")]},
    }, loop="once")
    return b.save()


# ---------------------------------------------------------------- Balwan
def build_snowman():
    b = ModelBuilder("balwan", "Bałwan", tw=128, th=128, scale=1.1)
    snow = P("f4f8fa", "e8eff3", "dce6ec", "ffffff", "cfdbe3")
    sw = [6, 4, 3, 3, 1]
    pump = P("e3901d", "d47f12", "ef9f2a", "c26f0c")
    stick = P("6b4a2b", "5a3d22", "7a5733")

    def snowball(key, buttons=False):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, snow, (key, face), sw, shade=(6, -20))
            if buttons and face == "north":
                for yy in (2, 5):
                    box(d, x, y, w, h, w // 2 - 1, yy, 2, 2, rgb("2b2b2b"))
                    pset(d, x, y, [(w // 2 - 1, yy)], rgb("4a4a4a"))
        return paint

    def pumpkin(d, x, y, w, h, face):
        mottle(d, x, y, w, h, pump, ("pump", face), shade=(10, -16))
        if face in ("north", "south", "east", "west"):
            for xx in (1, 3, 4, 6):
                vline(d, x, y, xx, 0, h - 1, adj(pump[3], -8))
        if face == "up":
            mottle(d, x, y, w, h, P("c97a14", "b86c0e", "d98a1c"), ("pumptop", face))
        if face == "north":
            # wyrzezbiona twarz
            for ex in (1, 5):
                box(d, x, y, w, h, ex, 2, 2, 2, rgb("2b1403"))
                pset(d, x, y, [(ex, 2)], rgb("ffcf4a"))
            pset(d, x, y, [(1, 5), (2, 6), (3, 6), (4, 6), (5, 6), (6, 5), (3, 5), (4, 5)], rgb("2b1403"))
            pset(d, x, y, [(2, 5), (5, 5)], rgb("2b1403"))

    def wood(key):
        def paint(d, x, y, w, h, face):
            mottle(d, x, y, w, h, stick, (key, face))
        return paint

    b.part("body", "body", parent=None, pivot=(0, 10, 0))
    b.paint_cube((-5, 0, -5), (5, 10, 5), snowball("dol"))
    b.paint_cube((-4, 10, -4), (4, 18, 4), snowball("gora", buttons=True))
    b.part("head", "head", parent="body", pivot=(0, 18, 0))
    b.paint_cube((-4, 18, -4), (4, 26, 4), pumpkin)
    b.paint_cube((-1, 26, -1), (1, 28, 1), wood("ogonek"))
    for name, role, side in [("arm_right", "arm_right", 1), ("arm_left", "arm_left", -1)]:
        b.part(name, role, parent="body", pivot=(side * 4, 16, 0))
        x0, x1 = (4, 13) if side > 0 else (-13, -4)
        b.paint_cube((x0, 15, 0), (x1, 16, 1), wood(name))
        tip = 11 if side > 0 else -12
        b.paint_cube((tip, 16, 0), (tip + 1, 18, 1), wood((name, "galazka")))
        tip2 = 9 if side > 0 else -10
        b.paint_cube((tip2, 13, 0), (tip2 + 1, 15, 1), wood((name, "galazka2")))
        b.part("item_right" if side > 0 else "item_left", "item_right" if side > 0 else "item_left", parent=name,
               pivot=(side * 12, 15, 0))

    # chod: bez nog - balwan sie kiwa i podskakuje, rece-patyki machaja na boki
    wob = lambda a: [(0, [0, 0, a], "catmullrom"), (0.35, [0, 0, -a], "catmullrom"), (0.7, [0, 0, a], "catmullrom")]
    b.anim("animation.balwan.walk", 0.7, {
        "body": {"rotation": wob(6), "position": [(0, [0, 0, 0], "catmullrom"), (0.175, [0, 0.8, 0], "catmullrom"),
                                                 (0.35, [0, 0, 0], "catmullrom"), (0.525, [0, 0.8, 0], "catmullrom"), (0.7, [0, 0, 0], "catmullrom")]},
        "arm_right": {"rotation": [(0, [0, 0, 12], "catmullrom"), (0.35, [0, 0, -8], "catmullrom"), (0.7, [0, 0, 12], "catmullrom")]},
        "arm_left": {"rotation": [(0, [0, 0, 8], "catmullrom"), (0.35, [0, 0, -12], "catmullrom"), (0.7, [0, 0, 8], "catmullrom")]},
    })
    b.anim("animation.balwan.idle", 3.0, {
        "head": {"rotation": [(0, [0, 0, 0], "catmullrom"), (1.5, [0, 0, 5], "catmullrom"), (3.0, [0, 0, 0], "catmullrom")]},
        "arm_right": {"rotation": [(0, [0, 0, 0], "catmullrom"), (1.5, [0, 0, 6], "catmullrom"), (3.0, [0, 0, 0], "catmullrom")]},
        "arm_left": {"rotation": [(0, [0, 0, 0], "catmullrom"), (1.5, [0, 0, -6], "catmullrom"), (3.0, [0, 0, 0], "catmullrom")]},
    })
    # rzut sniezka: prawa reka zamach w gore
    b.anim("animation.balwan.attack", 0.45, {
        "arm_right": {"rotation": [(0, [0, 0, 0]), (0.12, [0, -40, 35], "catmullrom"), (0.45, [0, 0, 0], "catmullrom")]},
        "body": {"rotation": [(0, [0, 0, 0]), (0.12, [0, 12, 0], "catmullrom"), (0.45, [0, 0, 0], "catmullrom")]},
    }, loop="once")
    return b.save()


def build_catalog(models):
    models_cat = []
    for mid, name, desc in models:
        models_cat.append({
            "id": mid, "name": name, "description": desc,
            "spec": f"models/{mid}/model.json", "textures": [f"models/{mid}/tex_0.png"],
        })
    return models_cat


def main():
    if os.path.isdir(OUT):
        shutil.rmtree(OUT)
    os.makedirs(OUT, exist_ok=True)
    skins_cat = make_skins()
    # modele
    model_defs = [
        (build_robot(), "Robot bojowy", "Opancerzony robot z antenkami, świecącym rdzeniem i niebieskim wizjerem."),
        (build_knight(), "Rycerz", "Rycerz w pełnej zbroi z czerwonym pióropuszem, peleryną i tarczą."),
        (build_dragon(), "Smok", "Skrzydlaty smok z zielonymi łuskami, rogami, ogonem i pazurami."),
        (build_cat(), "Kot Łasuch", "Puszysty pomarańczowy kot z dzwoneczkiem na obroży i długim ogonem."),
        (build_astronaut(), "Kosmonauta", "Kombinezon kosmiczny ze złotym wizjerem i plecakiem tlenowym."),
        (build_ninja(), "Cień", "Szybki ninja w ciemnym stroju z fioletowymi akcentami i kataną na plecach."),
        (build_creeper(), "Creeper", "Syczący zielony wybuchowiec na czterech nóżkach. Przy ataku nadyma się jak przed wybuchem."),
        (build_zombie(), "Zombie", "Ożywieniec w podartej koszuli. Chodzi chwiejnym krokiem z wyciągniętymi rękami."),
        (build_skeleton(), "Szkielet", "Kościotrup z ażurowymi żebrami i cienkimi kośćmi. Czujnie się rozgląda, świetny z łukiem."),
        (build_enderman(), "Enderman", "Wysoka, smukła postać o fioletowych oczach. Przy ataku drży i unosi długie ręce."),
        (build_golem(), "Żelazny golem", "Potężny obrońca wioski porośnięty pnączami. Ciężki krok i uderzenie obiema rękami."),
        (build_blaze(), "Blaze", "Płomienna głowa unosząca się nad trzema wirującymi pierścieniami żarzących się prętów."),
        (build_snowman(), "Bałwan", "Śnieżny golem w dyniowej głowie z patykowatymi rękami. Kiwa się i podskakuje przy chodzeniu."),
    ]
    models_cat = build_catalog(model_defs)
    with open(os.path.join(OUT, "catalog.json"), "w", encoding="utf-8") as f:
        json.dump({"skins": skins_cat, "models": models_cat}, f, ensure_ascii=False, indent=2)
    print(f"Wygenerowano {len(skins_cat)} skorek i {len(models_cat)} modeli do {OUT}")


if __name__ == "__main__":
    main()
