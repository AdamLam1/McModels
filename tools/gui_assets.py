#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Tekstury wlasnego GUI menu /models (jak na serwerach typu Hypixel).

Okno skrzyni (6 rzedow, 176x221 px w GUI) jest zaslaniane glifem czcionki z paczki zasobow,
wpisanym w tytul okna; nakladki (zaznaczenie, usuwanie, wyszarzenie) i teksty sa kolejnymi glifami
przesuwanymi znakami odstepu (patrz pl.mcmodels.menu.GuiTitle). Tu powstaja tylko obrazki.

Uruchom: python tools/gui_assets.py [sciezka/do/klienta/26.4.jar]
Jar (opcjonalnie) odswieza tabele znakow i szerokosci czcionki domyslnej (font_default.json),
potrzebna do pisania tekstu w dowolnym miejscu okna i do liczenia szerokosci napisow.
"""
import io
import json
import math
import os
import sys
import zipfile

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "src", "main", "resources", "pack", "gui")
W, H = 176, 221  # tlo okna skrzyni z 6 rzedami (tak rysuje je klient: 125 + 96 px)


def rgba(h, a=255):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


def lerp(a, b, t):
    t = max(0.0, min(1.0, t))
    return tuple(int(round(a[k] + (b[k] - a[k]) * t)) for k in range(4))


def shade(c, k):
    """k < 0 przyciemnia, k > 0 rozjasnia."""
    if k < 0:
        return tuple(int(c[i] * (1 + k)) for i in range(3)) + (c[3],)
    return tuple(int(c[i] + (255 - c[i]) * k) for i in range(3)) + (c[3],)


PURPLE = rgba("7c5cff")
CYAN = rgba("2ad4ff")
GOLD = rgba("ffb547")
GREEN = rgba("4fe08a")
RED = rgba("ff5468")
OUTLINE = rgba("07080d")
BG_TOP = rgba("252840")
BG_BOT = rgba("191b2a")
WELL = rgba("12131d")
WELL_DARK = rgba("0a0b11")
WELL_LIGHT = rgba("3b4062")
TEXT_DARK = rgba("0d0e15")


class Canvas:
    def __init__(self, w, h):
        self.w, self.h = w, h
        self.img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        self.p = self.img.load()

    def px(self, x, y, c):
        if not (0 <= x < self.w and 0 <= y < self.h):
            return
        if c[3] >= 255:
            self.p[x, y] = tuple(c)
            return
        if c[3] <= 0:
            return
        o = self.p[x, y]
        a = c[3] / 255.0
        oa = o[3] / 255.0
        na = a + oa * (1 - a)
        if na <= 0:
            return
        col = tuple(int(round((c[k] * a + o[k] * oa * (1 - a)) / na)) for k in range(3))
        self.p[x, y] = col + (int(round(na * 255)),)

    def set(self, x, y, c):
        if 0 <= x < self.w and 0 <= y < self.h:
            self.p[x, y] = tuple(c)

    def rect(self, x, y, w, h, c):
        for j in range(y, y + h):
            for i in range(x, x + w):
                self.px(i, j, c)

    def vgrad(self, x, y, w, h, c1, c2):
        for j in range(h):
            c = lerp(c1, c2, j / max(1, h - 1))
            for i in range(w):
                self.px(x + i, y + j, c)

    def hgrad_line(self, x, y, w, c1, c2):
        for i in range(w):
            self.px(x + i, y, lerp(c1, c2, i / max(1, w - 1)))

    def save(self, name):
        os.makedirs(OUT, exist_ok=True)
        self.img.save(os.path.join(OUT, name))


def accent_at(x, w=W):
    """Firmowy gradient fiolet -> cyjan w poprzek okna."""
    return lerp(PURPLE, CYAN, x / (w - 1))


# ------------------------------------------------------------------ elementy

def panel_mask():
    """Ksztalt tla jak w waniliowym oknie skrzyni (sciete rogi), aby spod spodu nic nie przeswitywalo."""
    cut = {(0, 0), (1, 0), (0, 1),
           (173, 0), (174, 0), (175, 0), (174, 1), (175, 1), (175, 2),
           (0, 218), (0, 219), (1, 219), (0, 220), (1, 220), (2, 220),
           (175, 219), (174, 220), (175, 220)}
    return [[(x, y) not in cut for x in range(W)] for y in range(H)]


def ring_depth(mask):
    """Odleglosc (Czebyszewa) od krawedzi ksztaltu: 0 = zewnetrzny piksel obrysu."""
    hgt, wid = len(mask), len(mask[0])
    d = [[-1] * wid for _ in range(hgt)]
    for y in range(hgt):
        for x in range(wid):
            if not mask[y][x]:
                continue
            best = 99
            for r in range(0, 4):
                hit = False
                for dy in range(-r - 1, r + 2):
                    for dx in range(-r - 1, r + 2):
                        xx, yy = x + dx, y + dy
                        if not (0 <= xx < wid and 0 <= yy < hgt) or not mask[yy][xx]:
                            hit = True
                            break
                    if hit:
                        break
                if hit:
                    best = r
                    break
            d[y][x] = best
    return d


def base_panel():
    cv = Canvas(W, H)
    mask = panel_mask()
    depth = ring_depth(mask)
    for y in range(H):
        for x in range(W):
            if not mask[y][x]:
                continue
            dd = depth[y][x]
            if dd == 0:
                c = OUTLINE
            elif dd == 1:
                c = shade(accent_at(x), 0.08)
            elif dd == 2:
                c = shade(accent_at(x), -0.45)
            else:
                c = lerp(BG_TOP, BG_BOT, y / (H - 1))
                # delikatna faktura: co czwarty piksel w szachownicy minimalnie jasniejszy
                if (x + y * 3) % 7 == 0:
                    c = shade(c, 0.025)
            cv.set(x, y, c)
    # naglowek z tytulem (tekst rysuje klient w y = 6..13)
    cv.vgrad(3, 3, W - 6, 13, rgba("2f3352"), rgba("262a44"))
    cv.hgrad_line(3, 3, W - 6, shade(PURPLE, 0.35)[:3] + (90,), shade(CYAN, 0.35)[:3] + (90,))
    cv.hgrad_line(3, 16, W - 6, PURPLE, CYAN)
    return cv


def well(cv, x, y, w=18, h=18):
    """Wglebione pole na przedmiot (jak w waniliowym GUI, ale w ciemnym motywie)."""
    cv.rect(x, y, w, h, WELL)
    cv.rect(x, y, w - 1, 1, WELL_DARK)
    cv.rect(x, y, 1, h - 1, WELL_DARK)
    cv.rect(x + 1, y + h - 1, w - 1, 1, WELL_LIGHT)
    cv.rect(x + w - 1, y + 1, 1, h - 1, WELL_LIGHT)
    cv.rect(x + 1, y + 1, w - 2, 1, rgba("0e0f17"))


def rounded(cv, x, y, w, h, fill_top, fill_bot, border, outline=OUTLINE, cut=1):
    """Prostokat z obrysem, ramka i scietymi rogami."""
    for j in range(h):
        for i in range(w):
            edge_x = min(i, w - 1 - i)
            edge_y = min(j, h - 1 - j)
            if edge_x + edge_y < cut:
                continue
            if edge_x == 0 or edge_y == 0 or edge_x + edge_y == cut:
                c = outline
            elif edge_x == 1 or edge_y == 1:
                c = border(i, j) if callable(border) else border
            else:
                c = lerp(fill_top, fill_bot, j / max(1, h - 1))
            cv.px(x + i, y + j, c)


def player_tray(cv):
    """Dolna czesc: ekwipunek gracza. Napis 'Ekwipunek' klient rysuje szarym (#404040) w (8, 128)."""
    cv.hgrad_line(3, 125, W - 6, shade(PURPLE, -0.3), shade(CYAN, -0.3))
    # jasny pasek pod napisem, zeby szary tekst klienta byl czytelny
    for j in range(127, 137):
        for i in range(4, W - 4):
            t = i / (W - 1)
            c = lerp(rgba("aa9fe6"), rgba("8ccfe2"), t)
            if j == 127:
                c = shade(c, 0.35)
            if j == 136:
                c = shade(c, -0.25)
            cv.set(i, j, c)
    for r in range(3):
        for c in range(9):
            well(cv, 7 + 18 * c, 138 + 18 * r)
    cv.hgrad_line(7, 193, 162, shade(PURPLE, -0.2)[:3] + (160,), shade(CYAN, -0.2)[:3] + (160,))
    for c in range(9):
        well(cv, 7 + 18 * c, 196)


# ------------------------------------------------------------------ ikony (12x12, 'w' = biel, 'k' = ciemny akcent; obrys dorysowuje draw_icon)

ICONS = {
    "back": [
        "............",
        ".....w......",
        "....ww......",
        "...www......",
        "..wwwwwwwww.",
        ".wwwwwwwwww.",
        ".wwwwwwwwww.",
        "..wwwwwwwww.",
        "...www......",
        "....ww......",
        ".....w......",
        "............",
    ],
    "prev": [
        "............",
        ".......ww...",
        "......www...",
        ".....wwww...",
        "....wwwww...",
        "...wwwwww...",
        "...wwwwww...",
        "....wwwww...",
        ".....wwww...",
        "......www...",
        ".......ww...",
        "............",
    ],
    "upload": [
        ".....ww.....",
        "....wwww....",
        "...wwwwww...",
        "..wwwwwwww..",
        "....wwww....",
        "....wwww....",
        "....wwww....",
        "............",
        "w..........w",
        "w..........w",
        "wwwwwwwwwwww",
        "wwwwwwwwwwww",
    ],
    "pack": [
        "....wwww....",
        "....wwww....",
        "....wwww....",
        "..wwwwwwww..",
        "...wwwwww...",
        "....wwww....",
        ".....ww.....",
        "............",
        "w..........w",
        "w..........w",
        "wwwwwwwwwwww",
        "wwwwwwwwwwww",
    ],
    "remove": [
        "............",
        ".ww......ww.",
        ".www....www.",
        "..www..www..",
        "...wwwwww...",
        "....wwww....",
        "....wwww....",
        "...wwwwww...",
        "..www..www..",
        ".www....www.",
        ".ww......ww.",
        "............",
    ],
}


def icon_reset():
    """Strzalka kolowa (przywroc)."""
    return [
        ".....w......",
        "....wwwwww..",
        "...wwwwwwww.",
        "....ww...www",
        ".....w....ww",
        "ww........ww",
        "ww........ww",
        "ww........ww",
        "www......www",
        ".www....www.",
        "..wwwwwwww..",
        "...wwwwww...",
    ]


ICONS["reset"] = icon_reset()


def draw_icon(cv, name, x, y, key_color, flip=False):
    art = ICONS[name]
    hgt, wid = len(art), len(art[0])
    get = (lambda i, j: art[j][wid - 1 - i]) if flip else (lambda i, j: art[j][i])
    # obrys 8-sasiedztwa
    for j in range(-1, hgt + 1):
        for i in range(-1, wid + 1):
            inside = 0 <= i < wid and 0 <= j < hgt and get(i, j) != "."
            if inside:
                continue
            near = False
            for dj in (-1, 0, 1):
                for di in (-1, 0, 1):
                    ii, jj = i + di, j + dj
                    if 0 <= ii < wid and 0 <= jj < hgt and get(ii, jj) != ".":
                        near = True
            if near:
                cv.px(x + i, y + j, rgba("0b0c12", 200))
    for j in range(hgt):
        for i in range(wid):
            ch = get(i, j)
            if ch == "w":
                c = rgba("ffffff") if j < hgt / 2 else rgba("e4e8ff")
                cv.px(x + i, y + j, c)
            elif ch == "k":
                cv.px(x + i, y + j, key_color)


def button(cv, x, y, color, icon=None, flip=False):
    """Wypukly przycisk 18x18 z ikona."""
    top, bot = shade(color, 0.12), shade(color, -0.45)
    rounded(cv, x, y, 18, 18, top, bot, lambda i, j: shade(color, 0.45) if j < 9 else shade(color, -0.1))
    if icon:
        # cien ikony i ikona (12x12 w srodku)
        draw_icon(cv, icon, x + 3, y + 3, shade(color, -0.35), flip)


def card(cv, x, y, w, h, c1, c2):
    border = lambda i, j: lerp(c1, c2, i / max(1, w - 1))
    rounded(cv, x, y, w, h, rgba("2c3150"), rgba("1f2238"), border, cut=2)
    # pasek tytulu karty (tekst w y+4..y+11)
    for j in range(y + 2, y + 14):
        for i in range(x + 2, x + w - 2):
            t = (i - x) / (w - 1)
            c = lerp(shade(c1, -0.55), shade(c2, -0.55), t)
            cv.px(i, j, c)
    cv.hgrad_line(x + 2, y + 14, w - 4, c1, c2)


def icon_well(cv, x, y, accent):
    rounded(cv, x, y, 18, 18, rgba("10111a"), rgba("161827"), shade(accent, -0.2), cut=2)
    cv.rect(x + 2, y + 2, 14, 1, rgba("0a0b10"))


# ------------------------------------------------------------------ tla

def bg_main():
    cv = base_panel()
    # karta Skorki 2D: kolumny 0-3, rzedy 0-2 (x 7..78, y 17..70); ikony w kolumnach 1 i 2 rzedu 1
    card(cv, 7, 18, 72, 53, CYAN, rgba("5be3ff"))
    card(cv, 97, 18, 72, 53, GOLD, rgba("ffd27a"))
    for cx in (1, 2):
        icon_well(cv, 7 + 18 * cx, 35, CYAN)
    for cx in (6, 7):
        icon_well(cv, 7 + 18 * cx, 35, GOLD)
    # kolumna srodkowa: profil gracza (glowa w slocie 13)
    for j in range(20, 69):
        a = int(120 * (1 - abs(j - 44) / 26))
        cv.px(87, j, lerp(PURPLE, CYAN, (j - 20) / 48)[:3] + (max(0, a),))
        cv.px(88, j, lerp(PURPLE, CYAN, (j - 20) / 48)[:3] + (max(0, a),))
    rounded(cv, 78, 34, 20, 20, rgba("1a1c2c"), rgba("12131d"), lambda i, j: lerp(PURPLE, CYAN, j / 19), cut=3)
    # pasek stanu (rzad 3, y 71..88): tekst w y 76..83
    rounded(cv, 7, 73, 162, 15, rgba("11121b"), rgba("161827"), rgba("2c3050"), cut=1)
    # szerokie przyciski 2x2 (rzedy 4-5, kolumny 0-3 i 5-8): ikona + podpis (podpis pisze serwer, y 94 / 112)
    specs = [(7, 89, rgba("8a6bff"), "pack"), (97, 89, rgba("3cc7ff"), "upload"),
             (7, 107, rgba("ff6a7d"), "remove"), (97, 107, rgba("ffb547"), "reset")]
    for x, y, color, ic in specs:
        border = lambda i, j, c=color: lerp(shade(c, -0.05), shade(c, -0.55), i / 71)
        rounded(cv, x, y + 1, 72, 16, shade(color, -0.6), shade(color, -0.75), border, cut=1)
        button(cv, x, y, color, ic)
    player_tray(cv)
    cv.save("bg_main.png")


def bg_list():
    cv = base_panel()
    for r in range(4):
        for c in range(9):
            well(cv, 7 + 18 * c, 17 + 18 * r)
    # pasek podpowiedzi (rzad 4): tekst w y 94..101
    rounded(cv, 7, 91, 162, 14, rgba("11121b"), rgba("161827"), rgba("2c3050"), cut=1)
    # pasek nawigacji (rzad 5, y 107..124)
    cv.rect(3, 107, W - 6, 18, rgba("000000", 40))
    cv.hgrad_line(3, 107, W - 6, shade(PURPLE, -0.35), shade(CYAN, -0.35))
    button(cv, 7, 107, rgba("ff6a7d"), "back")
    button(cv, 7 + 18 * 3, 107, rgba("8a6bff"), "prev")
    button(cv, 7 + 18 * 5, 107, rgba("8a6bff"), "prev", flip=True)
    button(cv, 7 + 18 * 8, 107, rgba("4fd9a8"), "upload")
    # znacznik strony (kolumna 4): tekst w y 112..119
    rounded(cv, 7 + 18 * 4, 107, 18, 18, rgba("10111a"), rgba("161827"), lerp(PURPLE, CYAN, 0.5), cut=2)
    player_tray(cv)
    cv.save("bg_list.png")


def overlays():
    # zaznaczenie (aktywny wybor), potwierdzenie usuwania, wyszarzenie nieaktywnego przycisku
    for name, col in (("sel", GREEN), ("del", RED)):
        cv = Canvas(18, 18)
        for j in range(18):
            for i in range(18):
                ex, ey = min(i, 17 - i), min(j, 17 - j)
                if ex + ey < 1:
                    continue
                e = min(ex, ey)
                if e == 0 or ex + ey == 1:
                    cv.set(i, j, shade(col, 0.15))
                elif e == 1:
                    cv.set(i, j, col[:3] + (150,))
                elif e == 2:
                    cv.set(i, j, col[:3] + (60,))
                else:
                    cv.set(i, j, col[:3] + (22,))
        cv.save(f"{name}.png")
    cv = Canvas(18, 18)
    for j in range(18):
        for i in range(18):
            ex, ey = min(i, 17 - i), min(j, 17 - j)
            if ex + ey >= 1:
                cv.set(i, j, rgba("0b0c14", 175))
    cv.save("dim.png")


def tooltip(vanilla=None):
    """Dymek podpowiedzi: ksztalt jak waniliowy (te same marginesy 9-slice), kolory McModels."""
    bg = Canvas(100, 100)
    fr = Canvas(100, 100)
    # tlo: prostokat 8..91 ze scietymi rogami (1 px)
    for j in range(8, 92):
        for i in range(8, 92):
            if (i in (8, 91)) and (j in (8, 91)):
                continue
            bg.set(i, j, rgba("12131f", 242))
    # ramka: obwodka 1 px na 9..90, gradient fiolet (gora) -> cyjan (dol)
    for j in range(9, 91):
        for i in range(9, 91):
            if i in (9, 90) or j in (9, 90):
                if (i in (9, 90)) and (j in (9, 90)):
                    continue
                fr.set(i, j, lerp(PURPLE, CYAN, (j - 9) / 81)[:3] + (230,))
    out = os.path.join(OUT, "tooltip")
    os.makedirs(out, exist_ok=True)
    bg.img.save(os.path.join(out, "menu_background.png"))
    fr.img.save(os.path.join(out, "menu_frame.png"))


# ------------------------------------------------------------------ czcionka domyslna (znaki + szerokosci)

def font_table(jar):
    """Kopiuje uklad znakow czcionki domyslnej i liczy szerokosci (jak BitmapProvider klienta)."""
    z = zipfile.ZipFile(jar)
    inc = json.loads(z.read("assets/minecraft/font/include/default.json").decode("utf-8"))
    providers, widths = [], {}
    for p in inc["providers"]:
        if p.get("type") != "bitmap":
            continue
        ns, path = p["file"].split(":", 1)
        img = Image.open(io.BytesIO(z.read(f"assets/{ns}/textures/{path}"))).convert("RGBA")
        rows = p["chars"]
        cw, ch = img.width // len(rows[0]), img.height // len(rows)
        height = p.get("height", 8)
        scale = height / ch
        a = img.split()[3].load()
        for r, line in enumerate(rows):
            for c, chs in enumerate(line):
                if chs in ("\u0000", " ") or chs in widths:
                    continue
                actual = 0
                for x in range(cw - 1, -1, -1):
                    if any(a[c * cw + x, r * ch + y] > 0 for y in range(ch)):
                        actual = x + 1
                        break
                widths[chs] = int(0.5 + actual * scale) + 1
        providers.append({"file": p["file"], "height": height, "ascent": p["ascent"], "chars": rows})
    widths[" "] = 4
    data = {"providers": providers, "widths": widths}
    with open(os.path.join(OUT, "font_default.json"), "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, separators=(",", ":"))
    print("czcionka:", len(widths), "znakow")


def main():
    os.makedirs(OUT, exist_ok=True)
    bg_main()
    bg_list()
    overlays()
    tooltip()
    if len(sys.argv) > 1:
        font_table(sys.argv[1])
    print("GUI ->", OUT)


if __name__ == "__main__":
    main()
