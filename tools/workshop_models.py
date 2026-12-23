"""Modele 14-20 z Blockbench Workshop: python3 workshop_models.py <folder z plikami .bbmodel> [id ...]

Zapisuje src/main/resources/builtin/models/<id>/. Autorzy i licencje: LICENCJE-MODELI.md.
"""
import json
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

from workshop import Bone, Cube, Source, box, build, euler, mesh_boxes, rot, split_y

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../src/main/resources/builtin/models')
NEW = (-1, -1)  # pliki w formacie 5.0 maja nieodwrocone osie klatek


def wave(amp, length, n=1, phase=0.):
    """Sinusoida z n pelnymi okresami w petli o podanej dlugosci."""
    amp = np.asarray(amp, float)
    return lambda t: amp * math.sin(2 * math.pi * (n * t / length + phase))


def add(*fns):
    return lambda t: sum(f(t) for f in fns)


def const(*v):
    return lambda t: np.asarray(v, float)


def fade(fn, length, inn=.15, out=.2):
    return lambda t: fn(t) * min(1., t / inn, (length - t) / out)


def mirrored(pose):
    """Poza z zamieniona prawa i lewa strona."""
    out = {}
    for k, v in pose.items():
        k = k.replace('right', '#').replace('left', 'right').replace('#', 'left')
        out[k] = (v[0], v[1], v[2]) if k.endswith('*') else (-v[0], v[1], v[2]) if k.endswith('@') else (v[0], -v[1], -v[2])
    return out


def merge(*poses):
    out = {}
    for p in poses:
        for k, v in p.items():
            out[k] = np.asarray(v, float) + out.get(k, 0)
    return out


def glowing(src, tex, mask, bones=None, solid=.6, lift=.05):
    """Swiecace piksele: kostka prawie cala w masce swieci w calosci, a pozostale dostaja cienka swiecaca warstwe.

    mask(rgb 0..1 HxWx3) -> maska HxW. Dodaje teksture z samymi swiecacymi pikselami."""
    im = np.asarray(src.textures[tex])
    m = mask(im[..., :3] / 255.) & (im[..., 3] > 25)
    h, w = m.shape
    layer = np.where(m[..., None], im, 0).astype('uint8')
    ti = len(src.textures)
    used = False
    for b in src.bones.values():
        if bones is not None and not bones(b.name):
            continue
        for c in list(b.cubes):
            hit = {}
            for n, (t, uv, fr) in c.faces.items():
                x0, x1 = sorted((uv[0] * w, uv[2] * w))
                y0, y1 = sorted((uv[1] * h, uv[3] * h))
                if t == tex:
                    a = m[int(y0 + .01):max(int(y0 + .01) + 1, math.ceil(y1 - .01)), int(x0 + .01):max(int(x0 + .01) + 1, math.ceil(x1 - .01))]
                    hit[n] = a.mean() if a.size else 0.
            if not hit or max(hit.values()) < .02:
                continue
            if np.mean(list(hit.values())) >= solid:
                c.glow = True
                continue
            faces = {n: (ti, c.faces[n][1], c.faces[n][2]) for n, v in hit.items() if v >= .02}
            b.cubes.append(Cube(c.a - lift, c.b + lift, c.o, c.r, faces, True, 'swiatlo'))
            used = True
    if used:
        src.textures.append(Image.fromarray(layer))
        src.uvsize.append(src.uvsize[tex])
        src.emissive.append(True)


def hsv(rgb):
    mx, mn = rgb.max(-1), rgb.min(-1)
    d = np.maximum(mx - mn, 1e-6)
    r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]
    h = np.where(mx == r, (g - b) / d % 6, np.where(mx == g, (b - r) / d + 2, (r - g) / d + 4)) * 60
    return h, (mx - mn) / np.maximum(mx, 1e-6), mx


LEGS = [('leg_right', 'shin_right', 'foot_right'), ('leg_left', 'shin_left', 'foot_left')]


def joints(b, depth, chest='chest', head='head', arms=(6, -4), sit_y=9.5, sneak_lean=-16, elbow=1.):
    """Wspolne ruchy modeli z kolanami i lokciami: kucanie, chod w kucki, skok, obrazenia, siedzenie."""
    feet = ['foot_right', 'foot_left']
    low = b.crouch(LEGS, depth, forward=-depth * .25)
    down = {**low, 'pelvis@': (0, -depth, depth * .25), chest: (sneak_lean, 0, 0), head: (-sneak_lean * .8, 0, 0),
            'arm_right': (-sneak_lean + arms[0], 0, 6), 'arm_left': (-sneak_lean + arms[0], 0, -6), 'forearm_right': (24 * elbow, 0, 0), 'forearm_left': (24 * elbow, 0, 0)}
    a = b.make('sneak', 2.4, {**{k.rstrip('@'): {('position' if k[-1] == '@' else 'rotation'): const(*v)} for k, v in down.items() if k != chest},
                              chest: {'rotation': add(const(*down[chest]), wave((1.2, 0, 0), 2.4))}}, 'loop')
    b.ground(a, 'pelvis', feet)
    a = b.added('sneak_walk', 'walk', down, .75)
    b.ground(a, 'pelvis', feet)
    half = {k: np.asarray(v, float) * .55 for k, v in down.items()}
    air = {'pelvis@': (0, 1, 0), chest: (6, 0, 0), head: (4, 0, 0), 'arm_right': (24, 0, 34), 'arm_left': (24, 0, -34), 'forearm_right': (30, 0, 0), 'forearm_left': (30, 0, 0),
           'leg_right': (46, 0, 0), 'shin_right': (-58, 0, 0), 'foot_right': (10, 0, 0), 'leg_left': (14, 0, 0), 'shin_left': (-40, 0, 0), 'foot_left': (-8, 0, 0)}
    b.poses('jump', [(0, half), (.13, merge(air, {'arm_right': (30, 0, 10), 'arm_left': (30, 0, -10)})), (.45, air), (.6, half), (.8, {})])
    hip = b.parts['leg_right']['pivot'][1]
    sit = {'pelvis@': (0, sit_y - hip, 0), 'leg_right': (82, 0, 9), 'leg_left': (82, 0, -9), 'shin_right': (-74, 0, 0), 'shin_left': (-74, 0, 0),
           chest: (-4, 0, 0), 'arm_right': (32 * elbow, 0, 4), 'arm_left': (32 * elbow, 0, -4), 'forearm_right': (34 * elbow, 0, -8), 'forearm_left': (34 * elbow, 0, 8)}
    b.poses('sit', [(0, sit), (1.6, merge(sit, {chest: (2, 0, 0), 'arm_right': (3, 0, 0), 'arm_left': (3, 0, 0)})), (3.2, sit)], loop='loop')


def flight(b, pose, moves, length=2.4):
    """Lot (elytra i tryb kreatywny): rece i nogi ulozone wzdluz lotu i lekko kolysane; moves = {czesc: (amplituda, faza)}."""
    ids = dict.fromkeys([*pose, *moves])
    b.make('fly', length, {k: {'rotation': add(const(*pose.get(k, (0, 0, 0))), *([wave(moves[k][0], length, 1, moves[k][1])] if k in moves else []))}
                           for k in ids}, 'loop')


def both(name, x, y=0., z=0.):
    """Ta sama poza prawej i lewej czesci (odbicie lustrzane)."""
    return {name + '_right': (x, y, z), name + '_left': (x, -y, -z)}


def lunge(b, legs, lean, base='body', head='head', extra=None):
    """Kucanie modeli z nogami bez kolan: niski wykrok zamiast wsuwania nog w tulow."""
    pose = {'leg_right': (legs, 0, 3), 'leg_left': (-legs, 0, -3), base: (-lean, 0, 0), head: (lean * .85, 0, 0), **(extra or {})}
    b.poses('sneak', [(0, pose), (1.3, merge(pose, {base: (1.2, 0, 0)})), (2.6, pose)], loop='loop')
    b.ground(b.anims[-1], 'root')
    still = {k: v for k, v in pose.items() if not k.startswith('leg')}
    # krok w kucki: nogi stale rozstawione szerzej niz w marszu, tulow nisko
    b.ground(b.added('sneak_walk', 'walk', still, 1.), 'root')


# ------------------------------------------------------------------ 16 Redstone Golem

def redstone(folder):
    src = Source(folder + '/redstone-golem-minecraft-dungeons.bbmodel')
    overlay = np.asarray(src.textures[1])[..., 3]
    for b in src.bones.values():  # swiecace zyly: osobna warstwa tekstury tuz nad kamieniem
        for c in list(b.cubes):
            faces = {}
            for n, (t, uv, fr) in c.faces.items():
                x0, x1 = sorted((uv[0] * 256, uv[2] * 256))
                y0, y1 = sorted((uv[1] * 256, uv[3] * 256))
                if overlay[int(y0):math.ceil(y1), int(x0):math.ceil(x1)].max(initial=0) > 25:
                    faces[n] = (1, uv, fr)
            if faces:
                b.cubes.append(Cube(c.a - .05, c.b + .05, c.o, c.r, faces, True, 'swiatlo'))
    # w pliku strony sa nazwane od widza, w grze +X to prawa strona postaci
    side = {'left': 'right', 'right': 'left'}
    keep = {'redstone_golem': ('root', 'static'), 'redstone_golem_hip': ('hips', 'body'), 'redstone_golem_torso': ('torso', 'static'),
            'redstone_golem_core': ('core', 'static'), 'redstone_golem_head': ('head', 'head')}
    for a, b in side.items():
        keep[f'redstone_golem_leg_{a}'] = (f'leg_{b}', f'leg_{b}')
        keep[f'redstone_golem_arm_{a}'] = (f'arm_{b}', f'arm_{b}')
        keep[f'redstone_golem_forearm_{a}'] = (f'forearm_{b}', 'static')
        for i in (1, 2, 3):
            keep[f'redstone_golem_finger_{a}_{i}'] = (f'finger_{b}_{i}', 'static')
    b = build(src, 'Redstone Golem', .64, keep, signs=NEW)
    s = .64
    b.anim('redstone_golem_idle_animation_1', 'idle', 1.25)
    b.anim('redstone_golem_walk_animation_1', 'walk', 1.8)
    b.anim('redstone_golem_walk_animation_1', 'run', 2.4, gain={'leg_right': 1.25, 'leg_left': 1.25, 'arm_right': 1.35, 'arm_left': 1.35})

    grab = {f'finger_{d}_{i}': (0, 0, (-14 if i < 3 else 14) * m) for d, m in (('right', 1), ('left', -1)) for i in (1, 2, 3)}
    up = {'torso': (12, 0, 0), 'head': (-6, 0, 0), 'arm_right': (150, 0, 10), 'arm_left': (150, 0, -10), 'forearm_right': (35, 0, -14),
          'forearm_left': (35, 0, 14), 'core*': (1.08, 1.08, 1.12), **grab}
    slam = {'root@': (0, -1.2, 0), 'hips': (-10, 0, 0), 'torso': (-24, 0, 0), 'head': (20, 0, 0), 'arm_right': (62, 0, -6), 'arm_left': (62, 0, 6),
            'forearm_right': (12, 0, -8), 'forearm_left': (12, 0, 8), 'leg_right': (14, 0, 4), 'leg_left': (-16, 0, -4), 'core*': (1.2, 1.2, 1.35), **grab}
    b.poses('attack_1', [(0, {}), (.24, up), (-.36, slam), (.55, slam), (.95, {})])
    wind = {'hips': (0, 10, 0), 'torso': (6, -26, 0), 'head': (0, 20, 0), 'arm_right': (-35, 0, 48), 'forearm_right': (70, 0, 0),
            'arm_left': (30, 0, -14), 'forearm_left': (25, 0, 0), **grab}
    punch = {'hips': (-6, -10, 0), 'torso': (-14, 36, 0), 'head': (8, -28, 0), 'arm_right': (92, 0, -16), 'forearm_right': (4, 0, -8),
             'arm_left': (-30, 0, -24), 'forearm_left': (30, 0, 0), 'leg_right': (-14, 0, 2), 'leg_left': (14, 0, -2), **grab}
    b.poses('attack_2', [(0, {}), (.2, wind), (-.32, punch), (.48, punch), (.85, {})])
    b.poses('hurt', [(0, {}), (-.08, {'torso': (13, 6, 3), 'head': (14, -8, -4), 'arm_right': (-22, 0, 14), 'arm_left': (-22, 0, -14), 'core*': (.8, .8, .8)}),
                     (.22, {'torso': (-7, -3, -1), 'head': (-6, 4, 2), 'arm_right': (10, 0, 4), 'arm_left': (10, 0, -4)}), (.42, {})])
    b.poses('jump', [(0, {'root@': (0, -1.5, 0), 'torso': (-10, 0, 0)}), (.12, {'torso': (8, 0, 0), 'arm_right': (30, 0, 26), 'arm_left': (30, 0, -26), 'leg_right': (18, 0, 0), 'leg_left': (-14, 0, 0)}),
                     (.4, {'torso': (-4, 0, 0), 'arm_right': (48, 0, 34), 'arm_left': (48, 0, -34), 'forearm_right': (20, 0, 0), 'forearm_left': (20, 0, 0), 'leg_right': (24, 0, 0), 'leg_left': (-20, 0, 0)}), (.7, {})])
    sit = {'root@': (0, 9.5 - 19 * s, 0), 'leg_right': (84, 0, 8), 'leg_left': (84, 0, -8), 'arm_right': (34, 0, 6), 'arm_left': (34, 0, -6),
           'forearm_right': (22, 0, -6), 'forearm_left': (22, 0, 6)}
    b.poses('sit', [(0, sit), (1.5, merge(sit, {'torso': (2, 0, 0), 'arm_right': (3, 0, 0), 'arm_left': (3, 0, 0)})), (3, sit)], loop='loop')

    lunge(b, 34, 20, 'torso', extra={'arm_right': (22, 0, 8), 'arm_left': (30, 0, -8), 'forearm_right': (14, 0, 0), 'forearm_left': (14, 0, 0)})

    # rozsypanie sie na bloki: kazdy blok spada osobno i osiada na ziemi
    down = {  # czesc: (obrot koncowy, srodek x, z, opoznienie, wysokosc podparcia)
        'torso': ((-90, 0, 0), 0, -3, .1, 0), 'hips': ((-14, 24, 0), 3, 20, .02, 0), 'head': ((-172, 28, 8), 5, -27, .16, 0),
        'arm_right': ((-90, 26, 20), 25, -6, .2, 0), 'arm_left': ((-90, -38, -90), -26, 4, .26, 0), 'forearm_right': ((-90, -52, 0), 30, -22, .3, 0),
        'forearm_left': ((-80, 70, 90), -29, -16, .34, 0), 'leg_right': ((-90, 8, 0), 13, 27, 0, 0), 'leg_left': ((-90, -30, 90), -15, 26, .05, 0),
        'core': ((-90, 0, 45), 0, 2, .22, 20 * s)}
    solid = [p for p in down]
    rest = {p: np.concatenate([c.corners() for c in b.parts[p]['cubes']]) for p in solid}

    def crumble(t):
        w = {'root': (np.eye(3), np.zeros(3))}
        for p in solid:
            e, x, z, delay, base = down[p]
            c0 = (rest[p].min(0) + rest[p].max(0)) / 2
            m1 = rot(e)
            y1 = base - ((rest[p] - c0) @ m1.T)[:, 1].min()
            tt = max(0., t - delay)
            fall = max(c0[1] - y1, .5)
            T = math.sqrt(2 * fall / 260) + .12
            q = min(1., tt / T)
            y = max(y1, c0[1] - .5 * 260 * tt * tt) if c0[1] > y1 else c0[1] + (y1 - c0[1]) * q
            if tt > T:  # male odbicie
                y += 1.6 * max(0., math.sin(min(1., (tt - T) / .22) * math.pi)) * (fall > 6)
            m = rot(np.array(e) * q ** 1.4)
            w[p] = (m, np.array([c0[0] + (x - c0[0]) * q, y, c0[2] + (z - c0[2]) * q]) - m @ c0)
        for p, part in b.parts.items():  # palce trzymaja sie przedramion
            if p.startswith('finger'):
                w[p] = w[part['parent']]
        return w
    b.rig_world('death', 1.6, crumble, loop='hold')
    b.rig_world('emote_rozsypka', 3.4, lambda t: crumble(min(t, 1.3) if t < 2.1 else max(0., 1.3 * (1 - (t - 2.1) / 1.1))))

    beat = lambda d: {'torso': (8, 8 * d, 0), 'head': (10, -6 * d, 0), 'arm_right': (62 if d > 0 else 38, 0, 10), 'arm_left': (62 if d < 0 else 38, 0, -10),
                      'forearm_right': (88, 0, -66 if d > 0 else -28), 'forearm_left': (88, 0, 66 if d < 0 else 28), 'core*': (1.15, 1.15, 1.3), **grab}
    roar = {'torso': (16, 0, 0), 'head': (24, 0, 0), 'arm_right': (-10, 0, 52), 'arm_left': (-10, 0, -52), 'forearm_right': (40, 0, 0), 'forearm_left': (40, 0, 0), 'core*': (1.35, 1.35, 1.7), **grab}
    b.poses('emote_bicie_w_piers', [(0, {}), *[(.35 + .19 * i, beat(1 if i % 2 else -1)) for i in range(8)], (2.0, roar), (2.7, roar), (3.1, {})],
            add={'head': fade(lambda t: np.array([0, 5 * math.sin(t * 38), 0]) * (1.9 < t < 2.75), 3.1)})
    b.poses('emote_taniec', [(.0, {'root@': (0, 0, 0), 'torso': (0, 18, 8), 'arm_right': (150, 0, 12), 'arm_left': (20, 0, -30), 'forearm_left': (60, 0, 0), 'head': (0, -14, -6), 'leg_left': (0, 0, -8)}),
                             (.4, {'root@': (0, -1.5, 0), 'torso': (-6, 0, 0)}),
                             (.8, {'root@': (0, 0, 0), 'torso': (0, -18, -8), 'arm_left': (150, 0, -12), 'arm_right': (20, 0, 30), 'forearm_right': (60, 0, 0), 'head': (0, 14, 6), 'leg_right': (0, 0, 8)}),
                             (1.2, {'root@': (0, -1.5, 0), 'torso': (-6, 0, 0)}),
                             (1.6, {'root@': (0, 0, 0), 'torso': (0, 18, 8), 'arm_right': (150, 0, 12), 'arm_left': (20, 0, -30), 'forearm_left': (60, 0, 0), 'head': (0, -14, -6), 'leg_left': (0, 0, -8)})], loop='loop')
    look = lambda d: {'torso': (0, 10 * d, 0), 'head': (-4, 28 * d, 0)}
    flight(b, {**both('arm', -20, 0, 34), **both('forearm', 16), 'leg_right': (-14, 0, 5), 'leg_left': (-5, 0, -5)}, {'arm_right': ((2, 0, 3), .1), 'arm_left': ((2, 0, -3), .1), 'leg_right': ((3, 0, 1), 0.), 'leg_left': ((3, 0, -1), .5)}, 2.8)
    b.poses('fidget', [(0, {}), (.6, look(1)), (1.4, look(1)), (2.2, look(-1)), (3, look(-1)), (3.6, {})])

    for d, m in (('right', 1), ('left', -1)):
        b.grip(d, f'forearm_{d}', np.array([m * 31, 7, -2]) * s)
        b.wrap(f'arm_{d}', f'arm_{d}', .3, 1, .7)
        b.wrap(f'arm_{d}', f'forearm_{d}', .15, .72, .7)
        b.wrap(f'leg_{d}', f'leg_{d}', .3, .97, .5)
        b.wrap(f'boot_{d}', f'leg_{d}', 0, .36, .8)
    b.wrap('helmet', 'head', .3, 1, .8)
    # napiersnik zostawia odkryty rdzen na plecach
    b.wrap('chest', 'torso', .3, 1, (.6, .7, .6), pad=(0, 0, 0, 0, 0, -.65))
    b.wrap('waist', 'hips', 0, 1, (.6, 0, .6))
    b.extra = {'item_scale': 1.3}
    return b, src.textures


# ------------------------------------------------------------------ 17 Runestone Warden Golem

def runestone(folder):
    src = Source(folder + '/runestone-warden-golem.bbmodel')

    def rune(rgb):
        h, sat, v = hsv(rgb)
        return (h > 165) & (h < 205) & (v > .62) & (sat > .18)
    glowing(src, 0, rune)
    keep = {'root': ('root', 'static'), 'pelvis': ('pelvis', 'body'), 'abdomen': ('abdomen', 'static'), 'chest': ('chest', 'static'), 'core': ('core', 'static'),
            'ringA': ('ring_a', 'static'), 'ringB': ('ring_b', 'static'), 'head': ('head', 'head'), 'jaw': ('jaw', 'static')}
    for k, d in (('R', 'right'), ('L', 'left')):
        keep.update({f'leg{k}0': (f'leg_{d}', f'leg_{d}'), f'leg{k}1': (f'shin_{d}', 'static'), f'leg{k}2': (f'foot_{d}', 'static'),
                     f'arm{k}0': (f'arm_{d}', f'arm_{d}'), f'arm{k}1': (f'forearm_{d}', 'static'), f'fist{k}': (f'hand_{d}', 'static'),
                     f'vineS{k}0': (f'vine_{d}', 'static'), f'vineB{k}0': (f'vine_back_{d}', 'static'), f'vineB{k}1': (f'vine_tip_{d}', 'static')})
    s = .64
    b = build(src, 'Runestone Warden', s, keep, signs=NEW)
    b.anim('idle', 'idle')
    b.anim('walk', 'walk', 2.1)
    b.anim('walk', 'run', 2.7, gain={'leg_right': 1.2, 'leg_left': 1.2, 'arm_right': 1.4, 'arm_left': 1.4, 'abdomen': 1.5})
    b.anim('attack_1', 'attack_1', [(0, 0), (.22, .8), (.37, 1.3), (.6, 1.75), (1., 2.4)])
    b.anim('attack_2', 'attack_2', [(0, 0), (.2, .65), (.34, 1.08), (.55, 1.5), (.9, 2.)])
    b.anim('special', 'emote_moc', 1.15)
    b.anim('death', 'death', [(0, 0), (.7, 1.5), (1.9, 3.2)], loop='hold')
    joints(b, 3.4)
    b.poses('hurt', [(0, {}), (-.08, {'chest': (12, 7, 3), 'head': (12, -9, -4), 'jaw': (-14, 0, 0), 'arm_right': (-20, 0, 12), 'arm_left': (-20, 0, -12), 'ring_a*': (1.25, 1.25, 1.25)}),
                     (.22, {'chest': (-6, -3, -1), 'head': (-5, 4, 2), 'arm_right': (8, 0, 3), 'arm_left': (8, 0, -3)}), (.42, {})])
    look = lambda d: {'chest': (0, 9 * d, 0), 'head': (-3, 26 * d, 4 * d), 'arm_right': (4, 0, 2), 'arm_left': (4, 0, -2)}
    palm = {'chest': (-3, 6, 0), 'head': (-16, -16, 0), 'arm_right': (38, 0, -4), 'forearm_right': (62, 0, -16), 'hand_right': (0, 40, 0)}
    flight(b, {**both('arm', -20, 0, 30), **both('forearm', 20), **both('hand', 12), 'leg_right': (-14, 0, 6), 'leg_left': (-4, 0, -6), 'shin_right': (-12, 0, 0), 'shin_left': (-20, 0, 0), **both('foot', -26)},
           {'arm_right': ((2, 0, 3), .1), 'arm_left': ((2, 0, -3), .1), 'leg_right': ((3, 0, 1), 0.), 'leg_left': ((3, 0, -1), .5), 'vine_right': ((5, 0, 3), .2), 'vine_left': ((5, 0, 3), .4)}, 2.8)
    b.poses('fidget', [(0, {}), (.6, look(1)), (1.2, look(1)), (2., palm), (3.2, palm), (3.9, {})], add={'hand_right': lambda t: np.array([0, 0, 9 * math.sin(t * 9)]) * (2 < t < 3.2)})
    guard = {**b.crouch(LEGS, 2.4), 'pelvis@': (0, -2.4, 0), 'chest': (-6, 0, 0), 'head': (4, 0, 0), 'arm_right': (58, 0, -12), 'arm_left': (58, 0, 12),
             'forearm_right': (72, 0, -30), 'forearm_left': (72, 0, 30)}
    b.poses('emote_straznik', [(0, guard), (1.5, merge(guard, {'chest': (-2, 0, 0), 'pelvis@': (0, 0, 0)})), (3, guard)], loop='loop',
            add={'ring_a': wave((0, 0, 40), 3), 'ring_b': wave((0, 0, -40), 3)})
    swing = lambda d: {'pelvis@': (1.2 * d, -.6, 0), 'pelvis': (0, 0, 5 * d), 'leg_right': (0, 0, -5 * d), 'leg_left': (0, 0, -5 * d), 'chest': (0, 14 * d, 6 * d), 'head': (0, -12 * d, -8 * d),
                       'arm_right': (128 if d > 0 else 14, 0, 14), 'arm_left': (128 if d < 0 else 14, 0, -14), 'forearm_right': (30, 0, 0), 'forearm_left': (30, 0, 0)}
    dip = {**b.crouch(LEGS, 2), 'pelvis@': (0, -2, 0), 'arm_right': (60, 0, 20), 'arm_left': (60, 0, -20), 'forearm_right': (50, 0, 0), 'forearm_left': (50, 0, 0)}
    b.poses('emote_taniec', [(0, swing(1)), (.4, dip), (.8, swing(-1)), (1.2, dip), (1.6, swing(1))], loop='loop')

    for d, m in (('right', 1), ('left', -1)):
        b.grip(d, f'hand_{d}', np.array([m * 18, 13, -5]) * s)
        b.wrap(f'arm_{d}', f'arm_{d}', .22, .92, .8)
        b.wrap(f'arm_{d}', f'forearm_{d}', .05, .9, .7)
        b.wrap(f'leg_{d}', f'leg_{d}', .05, .9, .5)
        b.wrap(f'leg_{d}', f'shin_{d}', .1, 1, .35)
        b.wrap(f'boot_{d}', f'foot_{d}', 0, 1, .55, size=.15)
    b.wrap('helmet', 'head', .3, 1, .7)
    # napiersnik zlozony z czterech plyt zostawia otwarta wneke ze swiecacym rdzeniem
    for x0, x1, y0, y1, z0, z1 in ((-13, 13, 33, 48.7, -1, 8.4), (5.6, 13, 33, 49, -7.4, -1), (-13, -5.6, 33, 49, -7.4, -1), (-5.6, 5.6, 43, 48.4, -7.2, -1)):
        b.plate('chest', 'chest', np.array([x0, y0, z0]) * s - .55, np.array([x1, y1, z1]) * s + .55)
    b.wrap('waist', 'pelvis', 0, 1, .5)
    b.extra = {'item_scale': 1.35}
    return b, src.textures


# ------------------------------------------------------------------ 19 Frostmaw Yeti

def yeti(folder):
    src = Source(folder + '/frostmaw-yeti-alpha.bbmodel')

    def ice(rgb):
        h, sat, v = hsv(rgb)
        return (h > 165) & (h < 215) & (v > .75) & (sat > .3)
    glowing(src, 0, ice, bones=lambda n: n == 'head')
    for n, bone in src.bones.items():
        if n.startswith(('crystal', 'spike', 'armspike')):
            for c in bone.cubes:
                c.glow = True
    keep = {'root': ('root', 'static'), 'pelvis': ('pelvis', 'body'), 'spine': ('spine', 'static'), 'chest': ('chest', 'static'), 'neck': ('neck', 'static'),
            'head': ('head', 'head'), 'brow': ('brow', 'static'), 'jaw': ('jaw', 'static')}
    for k, d in (('R', 'right'), ('L', 'left')):
        keep.update({f'leg{k}0': (f'leg_{d}', f'leg_{d}'), f'leg{k}1': (f'shin_{d}', 'static'), f'foot{k}': (f'foot_{d}', 'static'), f'toes{k}': (f'toes_{d}', 'static'),
                     f'arm{k}0': (f'arm_{d}', f'arm_{d}'), f'arm{k}1': (f'forearm_{d}', 'static'), f'hand{k}': (f'hand_{d}', 'static'), f'crystal{k}': (f'crystal_{d}', 'static')})
    s = .6
    b = build(src, 'Frostmaw Yeti', s, keep, signs=NEW)
    b.anim('idle', 'idle')
    b.anim('walk', 'walk', 1.7)
    b.anim('walk', 'run', 2.3, gain={'leg_right': 1.2, 'leg_left': 1.2, 'arm_right': 1.2, 'arm_left': 1.2, 'spine': 1.6, 'root': 1.4})
    b.anim('attack_1', 'attack_1', [(0, 0), (.22, .75), (.37, 1.2), (.6, 1.6), (1., 2.2)])
    b.anim('attack_2', 'attack_2', [(0, 0), (.2, .66), (.34, 1.08), (.55, 1.4), (.9, 1.9)])
    b.anim('special', 'emote_ryk', 1.15)
    b.anim('death', 'death', [(0, 0), (.9, 1.9), (2., 3.6)], loop='hold')
    hands = [('arm_right', 'forearm_right', 'hand_right'), ('arm_left', 'forearm_left', 'hand_left')]
    low = {**b.crouch(LEGS, 3.6), **b.crouch(hands, 3.6, back=True), 'pelvis@': (0, -3.6, 0), 'head': (8, 0, 0)}
    b.poses('sneak', [(0, low), (1.4, merge(low, {'head': (0, 6, 0), 'spine': (.8, 0, 0)})), (2.8, low)], loop='loop')
    b.ground(b.anims[-1], 'pelvis')
    b.ground(b.added('sneak_walk', 'walk', low, .7), 'pelvis')
    rear = {'spine': (34, 0, 0), 'chest': (10, 0, 0), 'neck': (-18, 0, 0), 'head': (-8, 0, 0), 'jaw': (-22, 0, 0)}
    air = merge(rear, {'pelvis@': (0, 1.5, 0), 'arm_right': (70, 0, 26), 'arm_left': (70, 0, -26), 'forearm_right': (20, 0, 0), 'forearm_left': (20, 0, 0), 'leg_right': (30, 0, 6),
                       'leg_left': (12, 0, -6), 'shin_right': (-46, 0, 0), 'shin_left': (-30, 0, 0), 'foot_right': (18, 0, 0), 'foot_left': (20, 0, 0)})
    half = {k: np.asarray(v, float) * .6 for k, v in low.items()}
    b.poses('jump', [(0, half), (.14, air), (.45, air), (.62, half), (.85, {})])
    b.poses('hurt', [(0, {}), (-.08, {'spine': (10, 5, 0), 'neck': (10, -10, 4), 'head': (8, -8, 8), 'jaw': (-28, 0, 0), 'brow': (0, 0, 0), 'arm_right': (-6, 0, 0), 'arm_left': (-6, 0, 0)}),
                     (.24, {'spine': (-4, -2, 0), 'neck': (-4, 4, -2), 'jaw': (-10, 0, 0)}), (.44, {})])
    hip = b.parts['leg_right']['pivot'][1]
    sit = {'pelvis@': (0, 8.5 - hip, 2), 'pelvis': (14, 0, 0), 'spine': (30, 0, 0), 'chest': (6, 0, 0), 'neck': (-26, 0, 0), 'head': (-14, 0, 0), 'leg_right': (52, 0, 14), 'leg_left': (52, 0, -14),
           'shin_right': (-28, 0, 0), 'shin_left': (-28, 0, 0), 'foot_right': (-14, 0, 0), 'foot_left': (-14, 0, 0), 'arm_right': (-4, 0, 6), 'arm_left': (-4, 0, -6),
           'forearm_right': (38, 0, -6), 'forearm_left': (38, 0, 6)}
    breath = merge(sit, {'chest': (2.5, 0, 0), 'arm_right': (3, 0, 0), 'arm_left': (3, 0, 0), 'head': (-2, 0, 0)})
    b.poses('sit', [(0, sit), (1.7, breath), (3.4, sit)], loop='loop')
    b.poses('emote_siad', [(0, sit), (1.7, breath), (3.4, sit)], loop='loop', add={'jaw': lambda t: np.array([-26 * max(0., math.sin((t - .3) * 2.2)) ** 3, 0, 0])})
    b.ground(b.anims[-1], 'pelvis', only_up=False)
    sniff = lambda d: {'neck': (-8, 16 * d, 0), 'head': (10, 18 * d, 5 * d), 'spine': (0, 4 * d, 0)}
    flight(b, {**both('arm', 6, 0, 66), **both('forearm', 12, 0, 10), 'leg_right': (-12, 0, 13), 'leg_left': (-4, 0, -13), 'shin_right': (-16, 0, 0), 'shin_left': (-26, 0, 0), **both('foot', -24)},
           {'arm_right': ((2, 0, 7), .1), 'arm_left': ((2, 0, -7), .1), 'forearm_right': ((0, 0, 6), -.05), 'forearm_left': ((0, 0, -6), -.05), 'leg_right': ((3, 0, 1), 0.), 'leg_left': ((3, 0, -1), .5)}, 2.4)
    b.poses('fidget', [(0, {}), (.7, sniff(1)), (1.5, sniff(1)), (2.2, sniff(-1)), (3.1, sniff(-1)), (3.8, {})],
            add={'jaw': lambda t: np.array([-7 * max(0., math.sin(t * 9)) * (.7 < t < 3.1), 0, 0])})
    hop = lambda d: {'spine': (30, 0, 0), 'chest': (6, 14 * d, 6 * d), 'neck': (-18, -8 * d, 0), 'head': (-6, -8 * d, -8 * d), 'pelvis': (0, 0, 6 * d), 'leg_right': (0, 0, -6 * d), 'leg_left': (0, 0, -6 * d),
                     'arm_right': (100 if d > 0 else 10, 0, 22), 'arm_left': (100 if d < 0 else 10, 0, -22), 'forearm_right': (46, 0, 0), 'forearm_left': (46, 0, 0), 'jaw': (-14, 0, 0)}
    dip = {**b.crouch(LEGS, 3), 'pelvis@': (0, -3, 0), 'spine': (24, 0, 0), 'neck': (-14, 0, 0), 'arm_right': (50, 0, 26), 'arm_left': (50, 0, -26), 'forearm_right': (60, 0, 0), 'forearm_left': (60, 0, 0)}
    b.poses('emote_taniec', [(0, hop(1)), (.4, dip), (.8, hop(-1)), (1.2, dip), (1.6, hop(1))], loop='loop')

    for d, m in (('right', 1), ('left', -1)):
        b.grip(d, f'hand_{d}', np.array([m * 17, 5, -17]) * s)
        b.wrap(f'arm_{d}', f'arm_{d}', .3, 1, .7)
        b.wrap(f'arm_{d}', f'forearm_{d}', .1, .85, .7)
        b.wrap(f'leg_{d}', f'leg_{d}', .2, 1, .5)
        b.wrap(f'leg_{d}', f'shin_{d}', .2, 1, .4)
        b.wrap(f'boot_{d}', f'foot_{d}', 0, 1, .6)
    b.wrap('helmet', 'head', .4, 1, .6, size=.03)
    b.wrap('chest', 'chest', .1, 1, .7)
    b.wrap('waist', 'pelvis', 0, 1, .5)
    b.extra = {'item_scale': 1.4, 'height': 37}
    return b, src.textures


# ------------------------------------------------------------------ 20 Santa

def gift_texture():
    im = Image.new('RGBA', (32, 16))
    d = ImageDraw.Draw(im)
    for x, (base, dark, ribbon, shade) in ((0, ((38, 126, 62), (28, 100, 48), (236, 196, 70), (196, 152, 44))), (16, ((190, 36, 44), (156, 26, 36), (244, 240, 232), (206, 200, 192)))):
        d.rectangle((x, 0, x + 15, 15), base)
        for i in range(16):
            for j in range(16):
                if (i * 7 + j * 5) % 11 == 0:
                    d.point((x + i, j), dark)
        d.rectangle((x, 15, x + 15, 15), dark)
        d.rectangle((x + 6, 0, x + 9, 15), ribbon)
        d.rectangle((x, 6, x + 15, 9), ribbon)
        d.rectangle((x + 9, 0, x + 9, 15), shade)
        d.rectangle((x, 9, x + 15, 9), shade)
    return im


def gift(tex, at, size, variant=0):
    u = variant * .5
    x, y, z = at
    h = size / 2
    side = {'*': (u, 0, u + .5, 1)}
    rib = {'*': (u + .19, 0, u + .3, .3)}
    k = size / 8
    return [box((x - h, y, z - h), (x + h, y + size * .85, z + h), tex, side), box((x - h - .25 * k, y + size * .66, z - h - .25 * k), (x + h + .25 * k, y + size * .9, z + h + .25 * k), tex, side),
            box((x - 2.4 * k, y + size * .9, z - .6 * k), (x - .4 * k, y + size * 1.12, z + .6 * k), tex, rib), box((x + .4 * k, y + size * .9, z - .6 * k), (x + 2.4 * k, y + size * 1.12, z + .6 * k), tex, rib)]


def santa(folder):
    src = Source(folder + '/santa.bbmodel')
    src.textures[0] = src.textures[0].resize((512, 512), Image.BOX)
    src.textures.append(gift_texture())
    keep = {'root': ('root', 'static'), 'body': ('body', 'body'), 'belly': ('belly', 'static'), 'torso': ('torso', 'static'), 'head': ('head', 'head'), 'hat_tip': ('hat_tip', 'static'),
            'beard': ('beard', 'static'), 'brows': ('brows', 'static'), 'sack': ('sack', 'static')}
    for d in ('right', 'left'):
        keep.update({f'{d}_arm': (f'arm_{d}', f'arm_{d}'), f'{d}_leg': (f'leg_{d}', f'leg_{d}'), f'{d}_boot': (f'boot_{d}', 'static')})
    s = .74
    b = build(src, 'Święty Mikołaj', s, keep)
    b.anim('idle', 'idle')
    b.anim('walk', 'walk', 1.25)
    b.anim('run', 'run', 1.15)
    b.anim('attack', 'attack_1', 1.35)
    b.anim('jump', 'jump', 1.35)
    b.anim('ride_sleigh', 'sit')
    b.anim('hurt', 'hurt')
    b.anim('death', 'death', loop='hold')
    flight(b, {**both('arm', 0, 0, 74), 'leg_right': (-10, 0, 4), 'leg_left': (-3, 0, -4), 'beard': (-6, 0, 0), 'hat_tip': (-16, 0, 0)},
           {'arm_right': ((0, 0, 9), 0.), 'arm_left': ((0, 0, 9), 0.), 'body': ((0, 0, 4), 0.), 'hat_tip': ((4, 0, 12), .2), 'beard': ((4, 0, 0), .3), 'leg_right': ((5, 0, 0), .1), 'leg_left': ((5, 0, 0), .6)}, 2.4)
    b.anim('look_around', 'fidget', loop='once')
    for a, n in (('wave', 'machanie'), ('laugh', 'smiech'), ('dance', 'taniec'), ('throw_gift', 'rzut_prezentem'), ('give_gift', 'prezent'), ('sleep', 'drzemka'),
                 ('clap', 'brawa'), ('celebrate', 'radosc'), ('bow', 'uklon'), ('shiver', 'dreszcze')):
        b.anim(a, 'emote_' + n)
    lunge(b, 34, 16, extra={'arm_right': (28, 0, 0), 'arm_left': (28, 0, 0), 'hat_tip': (0, 0, -10)})
    # drugi cios: zamach workiem z prezentami
    b.poses('attack_2', [(0, {}), (.2, {'body': (6, -34, 0), 'head': (-4, 26, 0), 'arm_right': (-60, 0, 10), 'arm_left': (30, 0, 6), 'sack': (-16, 0, -24), 'hat_tip': (0, 0, 14), 'leg_right': (-10, 0, 0), 'leg_left': (10, 0, 0)}),
                         (-.32, {'body': (-14, 40, 0), 'head': (10, -30, 0), 'arm_right': (104, 0, -40), 'arm_left': (-30, 0, 0), 'sack': (12, 0, 26), 'hat_tip': (0, 0, -20), 'leg_right': (12, 0, 0), 'leg_left': (-12, 0, 0)}),
                         (.45, {'body': (-10, 34, 0), 'head': (8, -26, 0), 'arm_right': (90, 0, -34), 'arm_left': (-24, 0, 0), 'sack': (4, 0, 10), 'leg_right': (10, 0, 0), 'leg_left': (-10, 0, 0)}), (.75, {})])
    # prezent pojawia sie w dloniach tylko w emotkach z prezentem
    b.prop('gift', 'root', (0, 14, 0), gift(1, (0, 14 - 2.6, 0), 8 * s, 1))
    b.prop('gift_throw', 'root', (0, 14, 0), gift(1, (0, 14 - 2, 0), 6 * s, 0))
    hand = lambda w, d: w[f'arm_{d}'][0] @ (b.parts[f'arm_{d}']['pivot'] + [0, -14.5 * s, -1.2]) + w[f'arm_{d}'][1]
    ramp = lambda t, a, c: min(1., max(0., (t - a) / (c - a)))
    a = next(x for x in b.anims if x['name'] == 'emote_prezent')
    b.follow(a, 'gift', lambda t, w: (hand(w, 'right') + hand(w, 'left')) / 2 + [0, .5, -1.5], lambda t: ramp(t, .25, .5) - ramp(t, 1.7, 1.9))
    a = next(x for x in b.anims if x['name'] == 'emote_rzut_prezentem')
    free = .55
    start = hand(b.world(a, free), 'right')

    def fly(t, w):
        if t <= free:
            return hand(w, 'right')
        u = t - free
        return np.array([start[0] * (1 - u), start[1] + 26 * u - 95 * u * u, start[2] - 62 * u])
    b.follow(a, 'gift_throw', fly, lambda t: ramp(t, 0, .15) - ramp(t, 1.05, 1.25))
    b.hide_effects()

    for d, m in (('right', 1), ('left', -1)):
        b.grip(d, f'arm_{d}', b.parts[f'arm_{d}']['pivot'] + [0, -13 * s, -1.5])
        b.wrap(f'arm_{d}', f'arm_{d}', .38, 1, .75)
        b.wrap(f'leg_{d}', f'leg_{d}', .3, 1, .4)
        b.wrap(f'boot_{d}', f'boot_{d}', 0, 1, .7)
    # helm otacza futrzany otok, a czapka wystaje z niego gora
    b.plate('helmet', 'head', np.array([-7.3, 38.2, -6.2]) * s - .7, np.array([7.3, 44, 7.2]) * s + .7)
    b.wrap('chest', 'torso', .32, 1, .6, pad=(1.1, 0, 1.9, 1.1, 0, .6))
    b.wrap('waist', 'belly', .02, .5, .55)
    b.extra = {'height': 32.5}
    return b, src.textures


# ------------------------------------------------------------------ 15 Morghul

def morghul(folder):
    src = Source(folder + '/morghul-bestia-otchlani.bbmodel', mesh_boxes)
    for n, bone in src.bones.items():
        if n.startswith('FX_launched'):
            bone.cubes = []
    for i in (0, 1):  # trzy szpony ruszaja sie razem
        for f in (0, 2):
            src.reparent(f'claw_finger_{f}_{i}', f'claw_finger_1_{i}')
    keep = {'root': ('root', 'static'), 'pelvis': ('pelvis', 'body'), 'abdomen': ('abdomen', 'static'), 'chest': ('chest', 'static'), 'neck': ('neck', 'static'), 'head': ('head', 'head'), 'jaw': ('jaw', 'static'),
            'core': ('core', 'static'), 'eclipse_ring': ('ring', 'static'), 'claw_finger_1_0': ('claws', 'static'), 'claw_finger_1_1': ('claw_tips', 'static'),
            'tail_0': ('tail_1', 'static'), 'tail_1': ('tail_2', 'static'), 'tail_3': ('tail_3', 'static'), 'tail_5': ('tail_4', 'static'),
            'FX_roar_pulse': ('fx_roar', 'static'), 'FX_core_beam': ('fx_beam', 'static'), 'FX_enrage_orbit': ('fx_orbit', 'static'), 'FX_ground_shockwave': ('fx_wave', 'static')}
    for k, d in (('R', 'right'), ('L', 'left')):
        keep.update({f'leg_{k}_upper': (f'leg_{d}', f'leg_{d}'), f'leg_{k}_lower': (f'shin_{d}', 'static'), f'foot_{k}': (f'foot_{d}', 'static'),
                     f'arm_{k}_upper': (f'arm_{d}', f'arm_{d}'), f'arm_{k}_lower': (f'forearm_{d}', 'static'), f'hand_{k}': (f'hand_{d}', 'static')})
        for i in range(3):
            keep[f'launcher_{k}{i}'] = (f'spike_{d}_{i}', 'static')
    s = .19
    b = build(src, 'Morghul, Bestia Otchłani', s, keep, shift=(0, 11.2 * s, 0), signs=NEW)
    for p, f in (('fx_roar', 330), ('fx_beam', 108), ('fx_orbit', 135), ('fx_wave', 330)):
        b.effect(p, f)
    tail = {'tail_1': 1.2, 'tail_2': 1.6, 'tail_3': 1.8, 'tail_4': 1.8}
    b.anim('idle', 'idle', gain=tail)
    b.anim('walk', 'walk', 1.35, gain={**tail, 'leg_right': 1.25, 'leg_left': 1.25, 'shin_right': 1.2, 'shin_left': 1.2})
    b.anim('walk', 'run', 1.8, gain={**tail, 'leg_right': 1.5, 'leg_left': 1.5, 'shin_right': 1.4, 'shin_left': 1.4, 'arm_right': 1.8, 'arm_left': 1.8, 'chest': 1.6})
    b.anim('ground_slam', 'attack_1', [(0, 0), (.24, .75), (.38, 1.12), (.7, 1.7), (1.1, 2.7)], gain=tail)
    b.anim('claw_grab', 'attack_2', [(0, 0), (.2, .7), (.38, 1.35), (.62, 2.), (1., 3.)], gain=tail)
    b.anim('hit', 'hurt', 2., gain=tail)
    b.anim('death', 'death', [(0, 0), (.7, 1.3), (1.6, 2.9), (2.2, 5.)], loop='hold')
    b.anim('core_beam', 'emote_promien', 1.15)
    b.anim('abyss_roar', 'emote_ryk')
    b.anim('enrage', 'emote_szal', 1.1)
    joints(b, 2.6, arms=(-6, 6), sneak_lean=-12, elbow=.2)
    look = lambda d: {'neck': (0, 12 * d, 0), 'head': (4, 22 * d, 8 * d), 'chest': (0, 6 * d, 0), 'tail_1': (0, -10 * d, 0), 'tail_2': (0, -14 * d, 0), 'tail_3': (0, -14 * d, 0)}
    flight(b, {**both('arm', -16, 0, 34), **both('forearm', 22), 'leg_right': (-18, 0, 7), 'leg_left': (-8, 0, -7), 'shin_right': (-14, 0, 0), 'shin_left': (-22, 0, 0), **both('foot', -22), 'tail_1': (26, 0, 0), 'tail_2': (14, 0, 0), 'tail_3': (8, 0, 0)},
           {'arm_right': ((2, 0, 3), .1), 'arm_left': ((2, 0, -3), .1), 'leg_right': ((3, 0, 1), 0.), 'leg_left': ((3, 0, -1), .5), **{f'tail_{i}': ((3, 7, 0), .3 - .12 * i) for i in (1, 2, 3, 4)}}, 2.8)
    b.poses('fidget', [(0, {}), (.7, look(1)), (1.5, look(1)), (2.3, look(-1)), (3.2, look(-1)), (4, {})],
            add={'claws': lambda t: np.array([-14 * max(0., math.sin(t * 7)) * (.7 < t < 3.2), 0, 0]), 'jaw': lambda t: np.array([-9 * max(0., math.sin(t * 2.2)), 0, 0])})
    for d, m in (('right', 1), ('left', -1)):
        b.grip(d, f'hand_{d}', np.array([m * (80 if d == 'right' else 88), 48, -62]) * s + [0, 11.2 * s, 0])
        b.wrap(f'arm_{d}', f'arm_{d}', .3, 1, .4, size=.3)
        b.wrap(f'arm_{d}', f'forearm_{d}', .1, .85, .4, size=.3)
        b.wrap(f'leg_{d}', f'leg_{d}', .1, .9, .3, size=.3)
        b.wrap(f'leg_{d}', f'shin_{d}', .25, .95, .3, size=.3)
        b.wrap(f'boot_{d}', f'foot_{d}', 0, .75, .5, size=.3)
    b.wrap('helmet', 'head', .42, 1, .5, size=.3)
    b.wrap('chest', 'chest', .15, .95, .5, size=.3)
    b.wrap('waist', 'pelvis', .1, .9, .5, size=.3)
    b.hide_effects()
    b.extra = {'item_scale': 1.4, 'height': 33}
    return b, src.textures


# ------------------------------------------------------------------ 18 Hatsune Miku

def stage_texture():
    """Por (zielen i biel) i mikrofon."""
    im = Image.new('RGBA', (16, 16))
    d = ImageDraw.Draw(im)
    for y in range(16):  # kolumny 0-3 lodyga, 4-7 liscie
        t = y / 15
        for x in range(4):
            c = np.array([120, 178, 84]) * (1 - t) + np.array([240, 246, 226]) * t
            d.point((x, y), tuple(int(v) for v in c * (1 - .06 * (x % 2))))
            c = np.array([44, 122, 54]) * (1 - t) + np.array([112, 176, 80]) * t
            d.point((4 + x, y), tuple(int(v) for v in c * (1 - .1 * (x % 2))))
    d.rectangle((8, 0, 11, 7), (58, 62, 76))
    d.rectangle((8, 3, 11, 3), (57, 197, 187))
    d.rectangle((9, 0, 9, 7), (82, 88, 104))
    for x in range(4):
        for y in range(4):
            d.point((12 + x, y), (206, 210, 220) if (x + y) % 2 else (150, 156, 170))
    return im


def miku(folder):
    src = Source(folder + '/hatsune-miku-retry-now.bbmodel')
    src.textures.append(stage_texture())
    for d, m in (('right', 1), ('left', -1)):  # dlugie kucyki w trzech odcinkach, zeby falowaly
        ext = src.bones[f'{d}Extension']
        cubes, ext.cubes = ext.cubes, []
        mid = src.bones[f'{d}_2'] = Bone(f'{d}_2', f'{d}Extension', (m * 5.3, 26.2, 3.7), (0, 0, 0))
        end = src.bones[f'{d}_3'] = Bone(f'{d}_3', f'{d}_2', (m * 6.1, 17.6, 4.2), (0, 0, 0))
        for c in cubes:
            if c.b[1] - c.a[1] > 20:
                for bone, piece in zip((ext, mid, end), split_y(c, [26.2, 17.6], .7)):
                    bone.cubes.append(piece)
            else:
                ext.cubes.append(c)
    for d in ('left', 'right'):  # powieki tuz przed twarza
        src.bones[f'{d}Eyelid'].cubes = [c.moved(np.eye(3), np.array([0, 0, -.04])) for c in src.bones[f'{d}Eyelid'].cubes]
    keep = {'Root': ('root', 'static'), 'Body': ('body', 'body'), 'Head': ('head', 'head'), 'L': ('bow_left', 'static'), 'R': ('bow_right', 'static')}
    for d, D in (('right', 'Right'), ('left', 'Left')):
        keep.update({f'{D} Arm': (f'arm_{d}', f'arm_{d}'), f'{D} Leg': (f'leg_{d}', f'leg_{d}'), f'{d}Eyelid': (f'lid_{d}', 'static'), f'{d}Extension': (f'hair_{d}_1', 'static'),
                     f'{d}_2': (f'hair_{d}_2', 'static'), f'{d}_3': (f'hair_{d}_3', 'static'), f'{d}Ribbon': (f'ribbon_{d}', 'static')})
    s = .92
    b = build(src, 'Hatsune Miku', s, keep)
    hairs = [(f'hair_{d}_{i}', m, i) for d, m in (('right', 1), ('left', -1)) for i in (1, 2, 3)]

    def hair(back=0., side=0., curl=0.):
        """Ustawienie kucykow: back = do tylu, side = na boki, curl = podwiniecie koncow (stopnie)."""
        return {n: (-(back * (.5, .3, .2)[i - 1] + curl * (i - 2)), 0, m * side * (.5, .3, .2)[i - 1]) for n, m, i in hairs}

    def sway(length, n, x, z, lag=.13, phase=0.):
        """Falowanie: kazdy kolejny odcinek rusza sie z opoznieniem."""
        return {k: wave((x * (.6 + .3 * i), 0, z * (.6 + .3 * i)), length, n, phase - lag * i) for k, m, i in hairs}

    def tracks(length, base, *moving):
        ids = dict.fromkeys([*base, *[k for d in moving for k in d]])
        out = {}
        for k in ids:
            ch = {'@': 'position', '*': 'scale'}.get(k[-1], 'rotation')
            fns = [const(*base[k])] if k in base else []
            out.setdefault(k.rstrip('@*'), {})[ch] = add(*fns, *[d[k] for d in moving if k in d])
        return out
    blink = lambda t: np.array([0, -1.95 * s * max(max(0., 1 - abs(t - c) / .1) for c in (1.2, 3.35, 3.6)), 0])
    b.make('mruganie', 4.8, {'lid_right': {'position': blink}, 'lid_left': {'position': blink}}, 'loop', override=False)
    L = 4.
    b.make('idle', L, tracks(L, {'arm_right': (2, 0, 5), 'arm_left': (2, 0, -5), 'head': (1, 0, 0)}, sway(L, 1, 1.6, 1.8),
                             {'body': wave((.9, 0, 0), L, 2), 'head': wave((1.2, 0, 2.4), L, 1, .1), 'arm_right': wave((1.5, 0, 1.6), L, 2, .1), 'arm_left': wave((1.5, 0, -1.6), L, 2, .1),
                              'ribbon_right': wave((3, 0, 2), L, 1, .3), 'ribbon_left': wave((3, 0, -2), L, 1, .3)}), 'loop')

    def gait(name, L, leg, arm, lean, bob, hb, hs, out):
        w = lambda amp, n=1, ph=0.: wave(amp, L, n, ph)
        hop = lambda t: np.array([0, bob * abs(math.sin(2 * math.pi * t / L)), 0])
        b.make(name, L, tracks(L, {'body': (-lean, 0, 0), 'head': (lean * .85, 0, 0), 'arm_right': (lean, 0, out), 'arm_left': (lean, 0, -out), 'ribbon_right': (-lean, 0, 0), 'ribbon_left': (-lean, 0, 0),
                                   **hair(hb, 6)}, sway(L, 2, hs, 0, .16), sway(L, 1, 0, hs * .7, .12),
                               {'root@': hop, 'leg_right': w((leg, 0, 0)), 'leg_left': w((-leg, 0, 0)), 'arm_right': w((-arm, 0, 0)), 'arm_left': w((arm, 0, 0)),
                                'body': w((0, 5, 1.5)), 'head': w((0, -4, -1.5)), 'ribbon_right': w((9, 0, 5), 2, .2), 'ribbon_left': w((9, 0, -5), 2, .2)}), 'loop')
    gait('walk', .72, 38, 34, 3, 1.1, 12, 5, 7)
    gait('run', .56, 56, 62, 13, 2.4, 52, 8, 12)

    b.poses('jump', [(0, {'root@': (0, -.6, 0), **hair(4)}), (.13, {'arm_right': (20, 0, 60), 'arm_left': (20, 0, -60), 'leg_right': (30, 0, 0), 'leg_left': (-24, 0, 0), **hair(-6, 10, -6)}),
                     (.42, {'arm_right': (10, 0, 118), 'arm_left': (10, 0, -118), 'leg_right': (44, 0, 0), 'leg_left': (-34, 0, 0), 'head': (8, 0, 0), 'ribbon_right': (-40, 0, 12), 'ribbon_left': (-40, 0, -12), **hair(-10, 95, 0)}),
                     (.68, {**hair(10, 20)}), (.85, {})])
    slash0 = {'body': (4, -30, 0), 'head': (0, 24, 0), 'arm_right': (150, 0, 26), 'arm_left': (20, 0, -24), 'leg_right': (-14, 0, 0), 'leg_left': (14, 0, 0), **hair(-6, 20)}
    slash1 = {'body': (-10, 38, 0), 'head': (6, -30, 0), 'arm_right': (62, 0, -46), 'arm_left': (-36, 0, -22), 'leg_right': (18, 0, 0), 'leg_left': (-20, 0, 0), **hair(30, 34)}
    b.poses('attack_1', [(0, {}), (.16, slash0), (-.26, slash1), (.4, merge(slash1, {'body': (0, 4, 0)})), (.65, {})])
    kick0 = {'root': (0, -18, 0), 'body': (-6, 0, 0), 'leg_right': (-34, 0, 0), 'arm_right': (30, 0, 30), 'arm_left': (30, 0, -30), 'head': (0, 14, 0), **hair(-8, 8)}
    kick1 = {'root': (0, 22, 0), 'body': (24, 0, 0), 'leg_right': (104, 0, 8), 'leg_left': (-6, 0, 0), 'arm_right': (-30, 0, 46), 'arm_left': (40, 0, -70), 'head': (-14, -16, 0), **hair(34, 26)}
    b.poses('attack_2', [(0, {}), (.16, kick0), (-.28, kick1), (.42, kick1), (.7, {})])
    b.poses('attack_3', [(0, {}), (.14, {'root': (0, -40, 0), 'arm_right': (80, 0, 40), 'arm_left': (60, 0, 20), 'body': (-6, 0, 0)}),
                         (.44, {'root': (0, 320, 0), 'root@': (0, 2.6, 0), 'arm_right': (70, 0, 84), 'arm_left': (0, 0, -84), 'leg_left': (-20, 0, -10), 'ribbon_right': (-50, 0, 20), 'ribbon_left': (-50, 0, -20), **hair(0, 120)}),
                         (.66, {'root': (0, 360, 0), 'arm_right': (30, 0, 30), 'arm_left': (0, 0, -30), **hair(0, 40)}), (.85, {'root': (0, 360, 0)})])
    b.poses('hurt', [(0, {}), (-.07, {'body': (12, 8, 4), 'head': (10, -12, -8), 'arm_right': (-20, 0, 26), 'arm_left': (-20, 0, -26), 'lid_right@': (0, -1.8, 0), 'lid_left@': (0, -1.8, 0), **hair(-26, 14)}),
                     (.22, {'body': (-7, -3, -2), 'head': (-8, 5, 3), 'lid_right@': (0, -1.8, 0), 'lid_left@': (0, -1.8, 0), **hair(18, 6)}), (.42, {})])
    # upada na kolana, potem na plecy
    fall = {'root': (88, 0, 0), 'root@': (0, 2.6, 6), 'arm_right': (6, 0, 74), 'arm_left': (30, 0, -48), 'head': (-6, 22, 0), 'leg_right': (4, 0, 10), 'leg_left': (10, 0, -4),
            'lid_right@': (0, -1.8, 0), 'lid_left@': (0, -1.8, 0), 'ribbon_right': (40, 0, 30), 'ribbon_left': (40, 0, -30), 'hair_right_1': (14, 0, 34), 'hair_left_1': (14, 0, -34), 'hair_right_2': (0, 0, 20), 'hair_left_2': (0, 0, -26),
            'hair_right_3': (0, 0, -30), 'hair_left_3': (0, 0, 24)}
    b.poses('death', [(0, {}), (.18, {'body': (14, 10, 0), 'head': (16, -10, 0), 'arm_right': (-10, 0, 40), 'arm_left': (-10, 0, -40), **hair(-20, 10)}),
                      (.5, {'root': (-4, 0, 0), 'body': (-24, 0, 0), 'head': (-20, 0, 6), 'arm_right': (30, 0, 4), 'arm_left': (30, 0, -4), 'leg_right': (-10, 0, 0), 'leg_left': (12, 0, 0), 'lid_right@': (0, -1, 0), 'lid_left@': (0, -1, 0)}),
                      (-1., fall), (1.12, merge(fall, {'root@': (0, 1.2, 0), 'head': (4, 0, 0)})), (1.3, fall)], loop='hold')
    b.ground(b.anims[-1], 'root', only_up=True)
    sit = {'root@': (0, 10.5 - 15 * s, 0), 'leg_right': (84, 0, 2), 'leg_left': (84, 0, -2), 'arm_right': (32, 0, -8), 'arm_left': (32, 0, 8), 'ribbon_right': (60, 0, 10), 'ribbon_left': (60, 0, -10), **hair(34, 26, 10)}
    b.make('sit', 3., tracks(3., sit, sway(3., 1, 2, 2), {'body': wave((1, 0, 1.5), 3), 'head': wave((1.5, 0, 4), 3, 1, .2)}), 'loop')

    lunge(b, 30, 20, extra={'arm_right': (30, 0, 16), 'arm_left': (30, 0, -16), 'ribbon_right': (-14, 0, 6), 'ribbon_left': (-14, 0, -6), **hair(8, 12)})

    # rekwizyty: por i mikrofon w prawej dloni
    grip = b.parts['arm_right']['pivot'] + np.array([-.4, -10.6, -.4]) * s
    g = np.array(grip)
    leek = [box(g + [-.7, -.7, -11], g + [.7, .7, 3], 1, {'*': (0, 0, .25, 1)})]
    for dx, dy, r in ((1.1, .3, (-8, -14, 0)), (-1.1, .3, (-8, 14, 0)), (0, 1.1, (14, 0, 0))):
        c = box(g + [dx - .9, dy - .2, -17], g + [dx + .9, dy + .2, -10.4], 1, {'*': (.25, 0, .5, 1)})
        leek.append(Cube(c.a, c.b, g + [dx, dy, -10.4], rot(r), c.faces))
    for c in leek:  # sciany boczne: barwa zmienia sie wzdluz osi Z
        for n in ('east', 'west', 'up', 'down'):
            t, uv, _ = c.faces[n]
            c.faces[n] = (t, uv, 90 if n == 'west' else 270 if n == 'east' else 0)
    b.prop('leek', 'arm_right', g, leek)
    b.prop('mic', 'arm_right', g, [box(g + [-.55, -.55, -2.6], g + [.55, .55, 2.4], 1, {'*': (.5, 0, .75, .5)}), box(g + [-1, -1, -4.6], g + [1, 1, -2.6], 1, {'*': (.75, 0, 1, .25)})])
    one = (1, 1, 1)

    # taniec: 8 krokow po 0.235 s (okolo 128 uderzen na minute)
    q = .235
    right = {'root@': (.9, 0, 0), 'body': (0, 14, -5), 'head': (0, -8, 9), 'arm_right': (168, 0, 24), 'arm_left': (30, 0, -46), 'leg_right': (0, 0, 0), 'leg_left': (0, 0, -20), **hair(4, 22), 'hair_right_1': (0, 0, -6), 'hair_left_1': (0, 0, -24)}
    left = mirrored(right)
    pump = {'root@': (0, -.5, 0), 'arm_right': (80, 0, -26), 'arm_left': (80, 0, 26), 'head': (-10, 0, 0), 'leg_right': (8, 0, 2), 'leg_left': (-8, 0, -2), **hair(10, 8)}
    jump = {'root@': (0, 3.4, 0), 'arm_right': (150, 0, 34), 'arm_left': (150, 0, -34), 'head': (10, 0, 0), 'leg_right': (-18, 0, 8), 'leg_left': (26, 0, -8), 'ribbon_right': (-30, 0, 16), 'ribbon_left': (-30, 0, -16), **hair(0, 70)}
    b.poses('emote_taniec', [(i * q, p) for i, p in enumerate([right, pump, left, pump, right, merge(left, {'root@': (0, 0, 0)}), pump, jump, right])], loop='loop')
    song = {'arm_right': (128, 0, -34), 'arm_left': (34, 0, -30), 'head': (8, -6, 0), 'mic*': one, 'mic': (-62, 0, 0), **hair(4, 8)}
    b.make('emote_spiew', 3.6, tracks(3.6, song, sway(3.6, 2, 2.5, 4), {
        'body': wave((2, 6, 5), 3.6, 2), 'head': wave((4, -5, 6), 3.6, 2, .08), 'root@': lambda t: np.array([0, .8 * abs(math.sin(2 * math.pi * t / .9)), 0]),
        'arm_left': lambda t: np.array([46 * (1 - math.cos(2 * math.pi * t / 3.6)) / 2 + 20, 0, -40 * (1 - math.cos(2 * math.pi * t / 3.6)) / 2]), 'leg_right': wave((8, 0, 0), 3.6, 2), 'leg_left': wave((-8, 0, 0), 3.6, 2)}), 'loop')
    spin = {'arm_right': (74, 0, -12), 'arm_left': (8, 0, -10), 'leek*': one, 'body': (0, 8, 0), 'head': (0, -10, 0)}
    b.make('emote_por', 1.88, tracks(1.88, spin, sway(1.88, 2, 2, 5), {
        'leek': lambda t: np.array([0, 360 * 4 * t / 1.88, 0]), 'arm_right': wave((6, 0, 5), 1.88, 4), 'head': wave((0, 0, 9), 1.88, 2), 'body': wave((0, 0, -4), 1.88, 2),
        'root@': lambda t: np.array([0, .9 * abs(math.sin(2 * math.pi * t / .94)), 0])}), 'loop')
    hi = {'arm_right': (12, 0, 142), 'arm_left': (-14, 0, -12), 'head': (4, 0, -10), 'body': (0, 0, -3), 'leg_left': (0, 0, -6), **hair(2, 6)}
    b.poses('emote_machanie', [(0, {}), (.25, hi), (2., hi), (2.35, {})], add={'arm_right': lambda t: np.array([0, 0, 24 * math.sin((t - .25) * 13) * (.25 < t < 2.)]), **{k: fade(f, 2.35) for k, f in sway(2.35, 3, 0, 4).items()}})
    heart = {'arm_right': (0, 0, 152), 'arm_left': (0, 0, -152), 'head': (2, 0, 12), 'leg_left': (-34, 0, 0), 'body': (0, 0, 4), 'lid_right@': (0, -1.8, 0), **hair(0, 14)}
    b.poses('emote_serce', [(0, {}), (.3, heart), (1.2, merge(heart, {'head': (0, 0, -22), 'body': (0, 0, -8)})), (2.1, heart), (2.5, {})])
    twirl = {'root': (0, 720, 0), 'root@': (0, .8, 0), 'arm_right': (0, 0, 92), 'arm_left': (0, 0, -92), 'leg_right': (30, 0, 0), 'ribbon_right': (-60, 0, 24), 'ribbon_left': (-60, 0, -24), **hair(0, 125)}
    b.poses('emote_piruet', [(0, {}), (.25, {'root': (0, -30, 0), 'body': (-6, 0, 0), 'arm_right': (40, 0, 60), 'arm_left': (40, 0, 10)}), (1.25, twirl), (1.5, {'root': (0, 720, 0), 'arm_right': (0, 0, 60), 'arm_left': (0, 0, -60), 'body': (-20, 0, 0), 'head': (-10, 0, 0), 'leg_right': (-20, 0, 0), 'leg_left': (10, 0, 0), **hair(-12, 30)}),
                             (2., {'root': (0, 720, 0), 'body': (-20, 0, 0), 'head': (-10, 0, 0), 'arm_right': (0, 0, 50), 'arm_left': (0, 0, -50), 'leg_right': (-20, 0, 0), 'leg_left': (10, 0, 0), **hair(-20)}), (2.4, {'root': (0, 720, 0)})])
    fix = {'arm_right': (128, 0, 30), 'head': (4, 12, 12), 'body': (0, -5, 0), 'hair_right_1': (4, 0, 10), 'hair_right_2': (0, 0, 8)}
    flight(b, {**both('arm', -8, 0, 52), 'leg_right': (-6, 0, 2), 'leg_left': (-30, 0, -2), **both('ribbon', -26, 0, 8), **hair(16, 16)},
           {'arm_right': ((3, 0, 6), .1), 'arm_left': ((3, 0, -6), .1), 'leg_right': ((3, 0, 0), 0.), 'leg_left': ((5, 0, 0), .5), 'ribbon_right': ((10, 0, 5), .2), 'ribbon_left': ((10, 0, -5), .2),
            **{k: ((3 + 2.4 * i, 0, 2 + 2 * i), -.13 * i) for k, m, i in hairs}}, 1.8)
    b.poses('fidget', [(0, {}), (.5, fix), (.9, merge(fix, {'arm_right': (-34, 0, 34), 'hair_right_1': (6, 0, 22), 'hair_right_2': (0, 0, 18), 'hair_right_3': (0, 0, 14)})), (1.3, {'head': (0, -6, -8), 'hair_right_1': (0, 0, -4)}), (2., {'head': (0, 0, 9), 'root@': (0, 0, 0)}), (2.6, {})])
    b.hide_effects()

    for d, m in (('right', 1), ('left', -1)):
        b.grip(d, f'arm_{d}', b.parts[f'arm_{d}']['pivot'] + np.array([-.5 * m, -10, -1]) * s)
        b.wrap(f'arm_{d}', f'arm_{d}', .5, 1, .55)
        b.wrap(f'leg_{d}', f'leg_{d}', .3, 1, .4)
        b.wrap(f'boot_{d}', f'leg_{d}', 0, .42, .75)
    b.plate('helmet', 'head', np.array([-4.9, 31, -4.95]) * s - .45, np.array([4.9, 36.2, 4.5]) * s + .45)
    b.plate('chest', 'body', np.array([-4, 18, -2.4]) * s - .75, np.array([4, 27, 2.4]) * s + .75)
    b.plate('waist', 'body', np.array([-4, 14, -2.2]) * s - .4, np.array([4, 18.2, 2.2]) * s + .4)
    b.extra = {'height': 32.7}
    return b, src.textures


MODELS = {'morghul': morghul, 'runestone': runestone, 'miku': miku, 'yeti': yeti, 'santa': santa, 'redstone_golem': redstone}


def save(mid, b, textures):
    path = os.path.join(OUT, mid)
    os.makedirs(path, exist_ok=True)
    spec = b.spec([t.size for t in textures])
    json.dump(spec, open(path + '/model.json', 'w'), ensure_ascii=False, separators=(',', ':'))
    for i, t in enumerate(textures):
        t.save(f'{path}/tex_{i}.png', optimize=True)
    parts = sum(bool(p['cubes']) for p in spec['parts'])
    print(mid, 'czesci', parts, 'kostki', sum(len(p['cubes']) for p in spec['parts']), 'animacje', len(spec['animations']),
          'klatki', sum(len(k[c]) for a in spec['animations'] for k in a['bones'] for c in ('rotation', 'position', 'scale') if c in k),
          'KB', sum(os.path.getsize(f'{path}/{f}') for f in os.listdir(path)) // 1024)


if __name__ == '__main__':
    for mid in sys.argv[2:] or MODELS:
        save(mid, *MODELS[mid](sys.argv[1]))
