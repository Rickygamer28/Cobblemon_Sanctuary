# The valley's decorations, third pass: the Pokémon Center's tiles, the cushion, the incense burner, Old Amber, the paw-print
# paving, a sculpture of its own for each type's statue, the banners, and the trail marker, redone.
# (Runs decor3.py first, through the import, and writes over what it made for these.)
import json, math, random, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import decor3 as d
from decor3 import (Canvas, tex, rgb, mul, mix, hexc, jit, noise, box, disc, ball, full_uv, fc, T, A, NS, TX,
                    RED, RED_D, RED_L, WHITE, WHITE_D, WHITE_L, INK, INK_L, GOLD, GOLD_D, GOLD_L, WOOD, WOOD_D, WOOD_L,
                    STONE, STONE_D, STONE_L, TYPES, SYM, planks)
random.seed(11)

def model(name, textures, elements, render=None, display=None):
    m = {}
    if render: m['render_type'] = f'minecraft:{render}'
    textures = dict(textures)
    if 'particle' not in textures: textures['particle'] = next(iter(textures.values()))
    m['textures'] = textures
    m['elements'] = elements
    if display: m['display'] = display
    json.dump(m, open(f'{A}/models/block/{name}.json', 'w'), indent=1)

def rotated(els, rot):
    for e in els: e['rotation'] = dict(rot)
    return els

# ================================================================== 1. Pokémon Center tiles
# Glazed red tiles, four to a block, in cream joints; a bevel on each (light top-left, shade bottom-right), a glint.
# Now and then a block has a Poké Ball set in where four tiles meet.
TILE = hexc(0xD8342C); TILE_L = hexc(0xF06A5E); TILE_D = hexc(0xA01F1A); JOINT = hexc(0xEEE6D6); JOINT_D = hexc(0xC9BFAE)
TONE = {(0, 0): 1.0, (1, 0): 0.96, (0, 1): 0.97, (1, 1): 1.02}
def tile_px(x, y):
    tx, ty = x % 8, y % 8
    if tx == 0 and ty == 0: return JOINT_D
    if tx == 0 or ty == 0: return JOINT
    k = TONE[(x // 8, y // 8)]
    base = mix(mix(TILE_L, TILE, 0.55), TILE, min(1, (tx + ty - 2) / 8))
    base = mix(base, TILE_D, max(0, (tx + ty - 9) / 8))
    if tx == 1 or ty == 1: base = mix(base, TILE_L, 0.55)
    if tx == 7 or ty == 7: base = mix(base, TILE_D, 0.6)
    if (tx, ty) in ((2, 2), (3, 2), (2, 3)): base = mix(base, WHITE_L, 0.55)
    return jit(mul(base, k), 2)
tex('poke_tiles', tile_px)
def tile_ball(x, y):
    dx, dy = x - 8, y - 8
    r = math.hypot(dx, dy)
    if r > 5.6: return tile_px(x, y)
    if r > 4.7: return JOINT if r > 5.15 else INK
    if abs(dy) < 0.6: return INK if r > 1.9 else (WHITE_L if r < 1.1 else INK)
    if r < 1.9: return INK if r > 1.1 else WHITE_L
    if dy < 0: return mix(hexc(0xFF8A7E), TILE, min(1, math.hypot(dx + 2, dy + 2) / 4.5))
    return mix(WHITE_L, WHITE_D, min(1, math.hypot(dx - 1, dy - 1) / 5))
tex('poke_tiles_ball', tile_ball)
json.dump({'parent': 'minecraft:block/cube_all', 'textures': {'all': T('poke_tiles_ball')}}, open(f'{A}/models/block/poke_tiles_ball.json', 'w'), indent=1)
json.dump({'variants': {'': [{'model': f'{NS}:block/poke_tiles', 'weight': 7}, {'model': f'{NS}:block/poke_tiles_ball', 'weight': 1}]}},
          open(f'{A}/blockstates/poke_tiles.json', 'w'), indent=1)

# ================================================================== 2. Poké Ball cushion
# A plump round cushion: a soft roll round the edge, a dip in the middle with a tufted button, the ball's pattern over the
# top and down the sides (red at the back, white at the front, the black band across).
tex('m_fabric_red', lambda x, y: jit(mix(hexc(0xEE5048), RED, y / 16) if (x * 3 + y) % 11 else mix(RED, RED_D, 0.25), 2))
tex('m_fabric_white', lambda x, y: jit(mix(WHITE_L, WHITE_D, y / 18) if (x * 3 + y) % 11 else WHITE_D, 2))
def cushion_top(x, y):
    dx, dy = x - 7.5, y - 7.5
    r = math.hypot(dx, dy)
    if abs(dy) < 1.0: return mix(INK_L, INK, 0.5) if r > 2.6 else INK
    if dy < 0: base = mix(hexc(0xFF7A70), RED, min(1, math.hypot(x - 4.5, y - 3) / 6))
    else: base = mix(WHITE_L, WHITE_D, min(1, math.hypot(x - 6, y - 11) / 8))
    # a seam round the dip
    if 3.9 < r < 4.6 and (x + y) % 2 == 0: base = mix(base, INK, 0.35)
    return jit(base, 2)
tex('m_cushion_top', cushion_top)
def split(red_left):
    def f(x, y):
        if abs(x - 7.5) < 1: return INK
        red = (x < 7.5) == red_left
        base = mix(hexc(0xEE5048), RED_D, y / 16) if red else mix(WHITE_L, WHITE_D, y / 16)
        return jit(base, 2)
    return f
tex('m_fabric_split_w', split(True))
tex('m_fabric_split_e', split(False))
tex('m_tuft', lambda x, y: (WHITE_L if math.hypot(x - 7.5, y - 7.5) < 4.5 else WHITE_D) if math.hypot(x - 7.5, y - 7.5) < 6.5 else INK)

def dress_cushion(e):
    """The side faces' fabric by where they are: red towards the back (north), white to the front, split across the band."""
    (x0, y0, z0), (x1, y1, z1) = e['from'], e['to']
    f = e['faces']
    def z_tex(z): return '#red' if z < 7.0 else ('#white' if z > 9.0 else None)
    for k, z in (('north', z0), ('south', z1)):
        if k in f:
            t = z_tex(z)
            f[k]['texture'] = t or ('#red' if k == 'north' else '#white')
    if 'east' in f: f['east']['texture'] = '#red' if z1 <= 7.5 else ('#white' if z0 >= 8.5 else '#split_e')
    if 'west' in f: f['west']['texture'] = '#red' if z1 <= 7.5 else ('#white' if z0 >= 8.5 else '#split_w')
    if 'down' in f: f['down']['texture'] = '#white'
    if 'up' in f: f['up']['texture'] = '#top'
    return e
els = disc(0, 0.7, 6.0, '#white') + disc(0.7, 1.5, 6.8, '#white') + disc(1.5, 3.5, 7.1, '#white') + disc(3.5, 4.2, 6.7, '#white') + disc(4.2, 4.5, 4.4, '#white')
# the roll round the edge (higher than the dip)
R0, R1 = 4.2, 6.3
a = R1 * 0.40
ring = [box([8 - a, 4.2, 8 - R1], [8 + a, 5.3, 8 - R0], '#white'), box([8 - a, 4.2, 8 + R0], [8 + a, 5.3, 8 + R1], '#white'),
        box([8 - R1, 4.2, 8 - a], [8 - R0, 5.3, 8 + a], '#white'), box([8 + R0, 4.2, 8 - a], [8 + R1, 5.3, 8 + a], '#white')]
dd = (R0 + R1) / 2 / math.sqrt(2)
for sx in (-1, 1):
    for sz in (-1, 1):
        cx, cz = 8 + sx * dd, 8 + sz * dd
        ring.append(box([cx - 1.45, 4.2, cz - 1.45], [cx + 1.45, 5.3, cz + 1.45], '#white'))
# a soft round on the roll's top
ring += [box([8 - a * 0.8, 5.3, 8 - R1 + 0.5], [8 + a * 0.8, 5.6, 8 - R0 - 0.2], '#white'), box([8 - a * 0.8, 5.3, 8 + R0 + 0.2], [8 + a * 0.8, 5.6, 8 + R1 - 0.5], '#white'),
         box([8 - R1 + 0.5, 5.3, 8 - a * 0.8], [8 - R0 - 0.2, 5.6, 8 + a * 0.8], '#white'), box([8 + R0 + 0.2, 5.3, 8 - a * 0.8], [8 + R1 - 0.5, 5.6, 8 + a * 0.8], '#white')]
els = [dress_cushion(e) for e in els + ring]
# the tufted button: a black ring, a white button
bt = disc(4.5, 4.8, 1.9, '#ink', '#ink') + disc(4.8, 5.15, 1.25, '#tuft', '#tuft')
for e in bt:
    if e['faces']['up']['texture'] == '#tuft':
        (x0, _, z0), (x1, _, z1) = e['from'], e['to']
        e['faces']['up']['uv'] = [(x0 - 6.75) / 2.5 * 16, (z0 - 6.75) / 2.5 * 16, (x1 - 6.75) / 2.5 * 16, (z1 - 6.75) / 2.5 * 16]
els += bt
model('ball_cushion', {'split_w': T('m_fabric_split_w'), 'split_e': T('m_fabric_split_e'), 'top': T('m_cushion_top'), 'red': T('m_fabric_red'),
                       'white': T('m_fabric_white'), 'tuft': T('m_tuft'), 'ink': T('m_ink'), 'particle': T('m_fabric_red')}, els)

# ================================================================== 3. incense burner
# A polished bronze censer on three curled feet: a gold rim, a chased band round its belly with spots of green patina,
# ring handles, a pierced dome lid with the embers glowing through, and three sticks of incense fanned out of it.
BR = hexc(0xC0843E); BR_L = hexc(0xF0BE72); BR_D = hexc(0x7C4E20); PAT = hexc(0x5FA58C)
def bronze_plain(x, y):
    base = mix(BR_L, BR, min(1, y / 6)) if y < 8 else mix(BR, BR_D, (y - 8) / 8)
    if x in (3, 4) and y < 12: base = mix(base, WHITE_L, 0.25)       # a sheen down it
    return jit(base, 3)
tex('m_bronze4', bronze_plain)
def bronze_band(x, y):
    if y in (1, 14): return GOLD_L if y == 1 else GOLD_D
    if y in (0, 15): return BR_D
    # a chased wave between two lines
    wave = abs(y - (7.5 + 2.4 * math.sin(x / 16 * 2 * math.pi * 2))) < 0.9
    base = mix(BR_L, BR, min(1, (y - 2) / 6)) if y < 9 else mix(BR, BR_D, (y - 9) / 7)
    if wave: base = mix(base, GOLD_L, 0.6)
    if (x * 7 + y * 3) % 17 == 0 and 3 < y < 12: base = mix(base, PAT, 0.75)
    if x in (3, 4): base = mix(base, WHITE_L, 0.2)
    return jit(base, 2)
tex('m_bronze4_band', bronze_band)
tex('m_gold4', lambda x, y: GOLD_L if y <= 3 else (GOLD_D if y >= 12 else jit(GOLD, 4)))
def lid_side(x, y):
    # slots with the glow behind them
    if 5 <= y <= 10 and x % 4 in (1, 2): return mix(hexc(0xFFE08A), hexc(0xFF8A2A), abs(y - 7.5) / 3)
    return bronze_plain(x, y)
tex('m_lid4_side', lid_side)
def lid_top(x, y):
    r = math.hypot(x - 7.5, y - 7.5)
    ang = math.atan2(y - 7.5, x - 7.5)
    if 3.5 < r < 5.5 and int((ang + math.pi) / (math.pi / 4)) % 2 == 0: return mix(hexc(0xFFE08A), hexc(0xFF8A2A), abs(r - 4.5))
    if r < 2.2: return mix(hexc(0x5A4A3C), hexc(0x8C7A68), (x + y) % 3 / 3)        # ash round the sticks
    return mix(BR_L, BR_D, min(1, math.hypot(x - 4, y - 4) / 14))
tex('m_lid4_top', lid_top)
tex('m_incense_stick4', lambda x, y: mix(hexc(0x8A3A2A), hexc(0x5E2418), (x % 2) * 0.5))
tex('m_ember4', lambda x, y: hexc(0xFFF0A0) if math.hypot(x - 7.5, y - 7.5) < 3 else hexc(0xFF7A22))

els = []
# three curled feet
for ang in (90, 210, 330):
    fx, fz = 8 + 4.0 * math.cos(math.radians(ang)), 8 + 4.0 * math.sin(math.radians(ang))
    ox, oz = 8 + 4.9 * math.cos(math.radians(ang)), 8 + 4.9 * math.sin(math.radians(ang))
    els += [box([fx - 0.7, 0.6, fz - 0.7], [fx + 0.7, 2.4, fz + 0.7], '#plain', '#plain', '#plain'),
            box([ox - 0.9, 0, oz - 0.9], [ox + 0.9, 0.7, oz + 0.9], '#gold', '#gold', '#gold')]
# the bowl
els += disc(2.0, 2.8, 3.4, '#plain', '#plain', '#plain') + disc(2.8, 3.8, 4.5, '#plain', '#plain', '#plain') + disc(3.8, 5.6, 5.0, '#band', '#plain', '#plain')
els += disc(5.6, 6.3, 5.4, '#gold', '#gold', '#gold')
# ring handles either side
for sx in (-1, 1):
    x0, x1 = (8 + sx * 5.2, 8 + sx * 6.4) if sx > 0 else (8 - 6.4, 8 - 5.2)
    els += [box([min(x0, x1), 3.6, 7.3], [max(x0, x1), 4.2, 8.7], '#gold'), box([min(x0, x1), 5.4, 7.3], [max(x0, x1), 6.0, 8.7], '#gold')]
    xo = (8 + sx * 6.4 - 0.6) if sx > 0 else (8 - 6.4)
    els.append(box([xo, 3.6, 7.3], [xo + 0.6, 6.0, 8.7], '#gold'))
# the pierced lid
els += disc(6.3, 7.3, 4.5, '#lid', '#lidtop') + disc(7.3, 8.1, 3.3, '#lid', '#lidtop') + disc(8.1, 8.6, 2.1, '#plain', '#lidtop')
for e in els:
    if e['faces'].get('up', {}).get('texture') == '#lidtop':
        (x0, _, z0), (x1, _, z1) = e['from'], e['to']
        e['faces']['up']['uv'] = [(x0 - 3.5) / 9 * 16, (z0 - 3.5) / 9 * 16, (x1 - 3.5) / 9 * 16, (z1 - 3.5) / 9 * 16]
# the sticks: one straight up, one leaning west, one leaning south; their tips glowing
STICKS = [((8.0, 8.0, 7.6), 5.6, None), ((7.4, 8.0, 8.3), 5.0, {'axis': 'z', 'angle': 22.5}), ((8.5, 8.0, 8.6), 4.6, {'axis': 'x', 'angle': 22.5})]
TIPS = []
for (bx, by, bz), L, rot in STICKS:
    parts = [box([bx - 0.25, by, bz - 0.25], [bx + 0.25, by + L, bz + 0.25], '#stick'),
             box([bx - 0.3, by + L, bz - 0.3], [bx + 0.3, by + L + 0.6, bz + 0.3], '#ember', '#ember')]
    parts[1]['shade'] = False
    tip = (bx, by + L + 0.6, bz)
    if rot:
        r = dict(rot); r['origin'] = [bx, by, bz]
        for p in parts: p['rotation'] = r
        a_ = math.radians(rot['angle'])
        if rot['axis'] == 'z': tip = (bx - (L + 0.6) * math.sin(a_), by + (L + 0.6) * math.cos(a_), bz)
        else: tip = (bx, by + (L + 0.6) * math.cos(a_), bz + (L + 0.6) * math.sin(a_))
    TIPS.append(tuple(round(v, 2) for v in tip))
    els += parts
model('incense_burner', {'plain': T('m_bronze4'), 'band': T('m_bronze4_band'), 'gold': T('m_gold4'), 'lid': T('m_lid4_side'), 'lidtop': T('m_lid4_top'),
                         'stick': T('m_incense_stick4'), 'ember': T('m_ember4'), 'particle': T('m_bronze4')}, els)
print('incense tips', TIPS)

# ================================================================== 4. Old Amber
# See-through honey-coloured amber, lighter at its edges with a bubble or two; deep inside, a darker heart with an
# ancient insect caught in it, faintly glowing.
def amber_shell(x, y):
    edge = min(x, y, 15 - x, 15 - y)
    c = mix(hexc(0xFFC24A), hexc(0xE8861A), min(1, math.hypot(x - 5, y - 5) / 12))
    a = 140 + int(12 * math.sin(x * 0.9 + y * 0.4))                     # streaks in it
    if edge == 0: c, a = mix(c, hexc(0xFFDE90), 0.45), 190
    if (x, y) in ((3, 3), (4, 3), (3, 4), (11, 10), (12, 12)): c, a = mix(c, WHITE_L, 0.7), 190        # glints and bubbles
    if (x, y) in ((10, 4), (5, 11)): c, a = mix(c, hexc(0xFFF0C0), 0.5), 170
    return c + (a,)
tex('old_amber_block', amber_shell)
INSECT = ["................", "................", ".......##.......", "......####......", ".##...####...##.", "####..####..####",
          ".####.####.####.", "..############..", "...##########...", "....########....", "...#..####..#...", "..#...####...#..",
          ".#....####....#.", "......####......", ".......##.......", "................"]
def insect(x, y):
    if INSECT[y][x] != '#':
        r = math.hypot(x - 7.5, y - 7.5)
        if r > 7.5: return None
        return mix(hexc(0xC0600A), hexc(0xE89020), r / 7.5) + (int(150 * (1 - r / 7.5) ** 0.7),)
    wing = y in (4, 5, 6, 7) and (x < 6 or x > 9)
    return hexc(0x7A4A1C) + (255,) if wing else hexc(0x3A200C) + (255,)
tex('old_amber_insect', insect)
# the insect, on two planes crossing (set first, so it's seen through the rest)
e1 = box([3.5, 3.5, 8], [12.5, 12.5, 8], '#insect', faces=('north', 'south'))
e2 = box([8, 3.5, 3.5], [8, 12.5, 12.5], '#insect', faces=('east', 'west'))
for e in (e1, e2):
    for k in e['faces']: e['faces'][k]['uv'] = [0, 0, 16, 16]
    e['rotation'] = {'origin': [8, 8, 8], 'axis': 'y', 'angle': 45}
    e['shade'] = False
shell = box([0, 0, 0], [16, 16, 16], '#shell', '#shell', '#shell')
for k in shell['faces']: shell['faces'][k]['cullface'] = k
model('old_amber_block', {'shell': T('old_amber_block'), 'insect': T('old_amber_insect'), 'particle': T('old_amber_block')},
      [e1, e2, shell], render='translucent')

# ================================================================== 5. paw-print paving
# One worn flagstone, a crisp paw print pressed into it: shadowed on the upper-left walls, lit on the lower-right, a pale
# rim where the stone was pushed up round it.
PAW = ["................", "................", ".....##..##.....", "....###..###....", "....###..###....", ".##..#....#..##.",
       ".###........###.", ".###...##...###.", "..#..######..#..", "....########....", "...##########...", "...##########...",
       "...##########...", "....###..###....", "................", "................"]
def paw(x, y): return 0 <= x < 16 and 0 <= y < 16 and PAW[y][x] == '#'
def flag(base, inside, shadow, wall, rim, seed):
    rnd = random.Random(seed)
    def f(x, y):
        if x == 0 or y == 0: return mul(base, 0.6)
        if x == 15 or y == 15: return mul(base, 0.8)
        if x == 1 or y == 1: b = mix(base, WHITE_L, 0.18)
        else: b = base
        if paw(x, y):
            if not paw(x - 1, y) or not paw(x, y - 1): return shadow
            if not paw(x + 1, y) or not paw(x, y + 1): return wall
            return inside
        if paw(x - 1, y) or paw(x, y - 1) or paw(x - 1, y - 1): return rim
        k = rnd.uniform(-7, 7)
        if (x * 5 + y * 11) % 13 == 0: k -= 10
        return (b[0] + k, b[1] + k, b[2] + k)
    return f
tex('paw_paving_top', flag(hexc(0xA3A19C), hexc(0x6C6A66), hexc(0x4C4A47), hexc(0x868480), hexc(0xCAC8C2), 5))
tex('paw_paving_sand_top', flag(hexc(0xDCC896), hexc(0xA8905C), hexc(0x85703F), hexc(0xC2AA74), hexc(0xF4E8C4), 6))

# ================================================================== 6. type statues: a sculpture of its own for each type
def glaze(c, top=None):
    """A glazed stone in a type's colour: lighter up it (the light from above), a fine speckle."""
    hi, lo = mix(c, WHITE_L, 0.45), mul(c, 0.62)
    return lambda x, y: jit(mix(hi, c, y / 7) if y < 7 else mix(c, lo, (y - 7) / 9), 3)
def flat(c): return lambda x, y: jit(c, 3)
SC = {}
for t, h in TYPES.items():
    c = hexc(h)
    tex(f'm_sc_{t}', glaze(c))
    tex(f'm_sc_{t}_top', flat(mix(c, WHITE_L, 0.3)))
    tex(f'm_sc_{t}_l', glaze(mix(c, WHITE_L, 0.4)))
# some of them want colours of their own
tex('m_sc_fire', lambda x, y: jit(mix(hexc(0xFFE27A), hexc(0xFF9A2E), y / 7) if y < 7 else mix(hexc(0xFF9A2E), hexc(0xD2401A), (y - 7) / 9), 3))
tex('m_sc_fire_top', flat(hexc(0xFFD060)))
tex('m_sc_fire_l', lambda x, y: jit(mix(hexc(0xFFF6C0), hexc(0xFFD050), y / 16), 2))
tex('m_sc_leaf', lambda x, y: (jit(hexc(0xC8F090), 2) if x in (7, 8) else (jit(hexc(0x9ADA6A), 2) if (x + y) % 5 == 0 and y > 2 else jit(mix(hexc(0x8CD25C), hexc(0x3E8E30), y / 16), 3))))
def leaf_h(x, y, along_x=True):
    u, v = (x, y) if along_x else (y, x)
    if v in (7, 8): return jit(hexc(0xD4F4A0), 2)
    if (u + abs(v - 7.5) * 1.5) % 4 < 0.9 and 2 < u < 14: return jit(hexc(0xA8E27A), 2)
    return jit(mix(hexc(0x9ADA62), hexc(0x4E9E36), abs(v - 7.5) / 8), 3)
tex('m_sc_leaf', lambda x, y: leaf_h(x, y, True))
tex('m_sc_leaf_z', lambda x, y: leaf_h(x, y, False))
tex('m_sc_leaf_s', lambda x, y: jit(hexc(0x5EA63E), 3))
tex('m_sc_stem', lambda x, y: jit(hexc(0x4E8A30), 3))
tex('m_sc_bolt', lambda x, y: jit(mix(hexc(0xFFF6A8), hexc(0xF4C21E), y / 9) if y < 9 else mix(hexc(0xF4C21E), hexc(0xC88A10), (y - 9) / 7), 3))
tex('m_sc_ice', lambda x, y: mix(WHITE_L, hexc(0x9CDCF0), 0.2) if x in (0, 1) else (mul(hexc(0x7CC8E0), 0.8) if x in (14, 15) else jit(mix(hexc(0xE4F8FF), hexc(0x7CC8E0), y / 16), 2)))
tex('m_sc_ice_tip', flat(hexc(0xF2FCFF)))
tex('m_sc_bone', lambda x, y: jit(mix(hexc(0xFBF3DC), hexc(0xC8B48A), y / 16), 3))
tex('m_sc_orb', lambda x, y: mix(hexc(0xE0D0FF), hexc(0x8A6AF0), min(1, math.hypot(x - 5, y - 5) / 9)))
tex('m_sc_rock', lambda x, y: jit(mix(hexc(0xC8B27A), hexc(0x8A7440), y / 16) if (x * 5 + y * 3) % 7 else hexc(0x7A6638), 5))
tex('m_sc_rock2', lambda x, y: jit(mix(hexc(0xA89A80), hexc(0x6E6452), y / 16) if (x * 3 + y * 5) % 7 else hexc(0x5E5444), 5))
tex('m_sc_ground', lambda x, y: jit(mix(hexc(0xE8C888), hexc(0xB88A48), y / 16), 4))
tex('m_sc_ground_d', lambda x, y: jit(hexc(0x9A6A34), 4))
tex('m_sc_ghost', lambda x, y: jit(mix(hexc(0xB8A8E8), hexc(0x6E5AA0), y / 16), 2))
tex('m_sc_poison', lambda x, y: (jit(hexc(0xE0A8F0), 2) if (x * 7 + y * 5) % 11 == 0 else jit(mix(hexc(0xC07AD8), hexc(0x7A3A92), y / 16), 2)))
tex('m_sc_glass', lambda x, y: jit(mix(hexc(0xE8E0F0), hexc(0xB0A8C0), y / 16), 2))
tex('m_sc_fairy', lambda x, y: WHITE_L if x in (0, 1) or y in (0, 1) else jit(mix(hexc(0xFFD2EA), hexc(0xE078B4), y / 16), 2))
tex('m_sc_fairy_l', lambda x, y: jit(mix(hexc(0xFFF0F8), hexc(0xF4A8D4), y / 16), 2))
tex('m_sc_water', lambda x, y: jit(mix(hexc(0x9CD0FF), hexc(0x2A6CC8), y / 16), 2))
tex('m_sc_water_top', flat(hexc(0xB8E0FF)))
tex('m_sc_ink', lambda x, y: INK)
tex('m_sc_white', lambda x, y: WHITE_L)

def stone_of(y0, y1, r, t, top, cx=8, cz=8):
    """A rounded stone: a narrower layer under and over the middle."""
    k = min(0.45, (y1 - y0) / 4)
    return disc(y0, y0 + k, r * 0.78, t, top, top, cx, cz) + disc(y0 + k, y1 - k, r, t, top, top, cx, cz) + disc(y1 - k, y1, r * 0.78, t, top, top, cx, cz)
def sculpt(t):
    s = []
    if t == 'water':
        # a drop of water, a glint on it
        s += ball(10.2, 3.3, 7.0, 12.4, 0.6, lambda y: ('#sc', '#sct'))
        s += disc(12.4, 13.4, 2.1, '#sc', '#sct', '#sct') + disc(13.4, 14.4, 1.35, '#sc', '#sct', '#sct') + disc(14.4, 15.4, 0.75, '#sc', '#sct', '#sct') + disc(15.4, 15.9, 0.35, '#sc', '#sct', '#sct')
        s += [box([8.4, 10.6, 11.1], [9.6, 12.4, 11.6], '#white'), box([11.1, 10.6, 8.4], [11.6, 12.4, 9.6], '#white')]
    elif t == 'fire':
        # a flame: a great tongue, flickering, two smaller beside it
        for (y0, y1, r, cx) in ((7, 8.4, 3.2, 8), (8.4, 9.8, 2.9, 7.7), (9.8, 11.2, 2.4, 8.3), (11.2, 12.6, 1.8, 7.8), (12.6, 14, 1.2, 8.3), (14, 15.2, 0.7, 7.9), (15.2, 16, 0.35, 8.2)):
            s += disc(y0, y1, r, '#sc', '#sct', '#sct', cx, 8)
        for (y0, y1, r, cx, cz) in ((7, 8.6, 1.5, 4.6, 9.5), (8.6, 10, 1.05, 4.3, 9.6), (10, 11.2, 0.55, 4.5, 9.5), (7, 8.4, 1.3, 11.4, 6.8), (8.4, 9.6, 0.85, 11.6, 6.6), (9.6, 10.6, 0.45, 11.5, 6.8)):
            s += disc(y0, y1, r, '#sc', '#sct', '#sct', cx, cz)
        s += disc(7.2, 9.6, 1.6, '#scl', '#scl', '#scl', 8, 10.5)       # the hot heart showing at the front
    elif t == 'grass':
        # a seedling: a stem, two broad leaves lifted either side of it, a smaller pair across them, a bud at the top
        s += disc(7, 11.6, 0.6, '#stem', '#stem', '#stem')
        def leaf(y, along_x, sign, scale):
            out = []
            segs = ((0.4, 1.4, 1.4), (1.4, 2.6, 2.8), (2.6, 3.9, 3.5), (3.9, 5.0, 3.1), (5.0, 5.8, 2.0), (5.8, 6.4, 0.8))
            for (a0, a1, w) in segs:
                a0, a1, w = a0 * scale, a1 * scale, w * scale
                lo, hi = (8 + a0, 8 + a1) if sign > 0 else (8 - a1, 8 - a0)
                if along_x: out.append(box([lo, y, 8 - w / 2], [hi, y + 0.9, 8 + w / 2], '#leafs', '#leaf', '#leafs'))
                else: out.append(box([8 - w / 2, y, lo], [8 + w / 2, y + 0.9, hi], '#leafs', '#leafz', '#leafs'))
            if along_x: rot = {'origin': [8, y, 8], 'axis': 'z', 'angle': 22.5 * sign}
            else: rot = {'origin': [8, y, 8], 'axis': 'x', 'angle': -22.5 * sign}
            return rotated(out, rot)
        s += leaf(10.6, True, 1, 1.0) + leaf(10.6, True, -1, 1.0) + leaf(11.4, False, 1, 0.62) + leaf(11.4, False, -1, 0.62)
        s += disc(11.6, 12.6, 0.9, '#leafs', '#leafs', '#leafs') + disc(12.6, 13.2, 0.5, '#leafs', '#leafs', '#leafs')
    elif t == 'electric':
        # a lightning bolt: a slanted stroke down to a jog, the jog across, a second stroke from its far end down to the
        # point, which stands in a gold cup
        s += disc(7, 7.6, 1.5, '#gold', '#gold', '#gold')
        s += rotated([box([4.5, 11.4, 7.15], [6.9, 16.0, 8.85], '#bolt', '#bolt', '#bolt')], {'origin': [5.7, 11.4, 8], 'axis': 'z', 'angle': -22.5})
        s.append(box([4.5, 10.2, 7.15], [10.2, 11.9, 8.85], '#bolt', '#bolt', '#bolt'))
        s += rotated([box([7.9, 8.6, 7.15], [10.3, 10.4, 8.85], '#bolt', '#bolt', '#bolt'), box([8.5, 7.3, 7.3], [9.7, 8.6, 8.7], '#bolt', '#bolt', '#bolt')],
                     {'origin': [9.1, 10.4, 8], 'axis': 'z', 'angle': -22.5})
    elif t == 'ice':
        # a cluster of ice crystals
        def shard(f, t_, rot=None):
            e = box(f, t_, '#ice', '#icetip')
            for k in ('north', 'south', 'east', 'west', 'up'): e['faces'][k]['uv'] = [0, 0, 16, 16]
            w = (t_[0] - f[0]) * 0.5
            cx, cz = (f[0] + t_[0]) / 2, (f[2] + t_[2]) / 2
            p = box([cx - w / 2, t_[1], cz - w / 2], [cx + w / 2, t_[1] + w, cz + w / 2], '#icetip', '#icetip')
            out = [e, p]
            if rot:
                for q in out: q['rotation'] = dict(rot)
            return out
        s += disc(7, 7.8, 3.4, '#rock', '#rock', '#rock')
        s += shard([6.6, 7.5, 6.6], [9.4, 14.6, 9.4])
        s += shard([3.8, 7.2, 6.9], [6.0, 12.4, 9.1], {'origin': [4.9, 7.5, 8], 'axis': 'z', 'angle': 22.5})
        s += shard([10.0, 7.2, 6.9], [12.2, 13.0, 9.1], {'origin': [11.1, 7.5, 8], 'axis': 'z', 'angle': -22.5})
        s += shard([7.0, 7.2, 10.2], [9.0, 11.6, 12.2], {'origin': [8, 7.5, 11.2], 'axis': 'x', 'angle': 22.5})
        s += shard([7.1, 7.2, 3.9], [8.9, 11.0, 5.9], {'origin': [8, 7.5, 4.9], 'axis': 'x', 'angle': -22.5})
    elif t == 'rock':
        # a cairn: rough stones balanced one on another
        s += stone_of(7, 9.2, 3.7, '#rock', '#rock', 8, 8) + stone_of(9.2, 11.2, 2.9, '#rock2', '#rock2', 8.5, 7.7)
        s += stone_of(11.2, 13.0, 2.2, '#rock', '#rock', 7.6, 8.3) + stone_of(13.0, 14.4, 1.5, '#rock2', '#rock2', 8.2, 8) + stone_of(14.4, 15.4, 0.9, '#rock', '#rock', 8, 8.1)
    elif t == 'ground':
        # a stepped mound, a dark band round it
        for (y0, y1, r, tx_) in ((7, 8.4, 4.6, '#ground'), (8.4, 9.6, 3.8, '#groundd'), (9.6, 11.0, 3.2, '#ground'), (11.0, 12.4, 2.4, '#ground'), (12.4, 13.6, 1.6, '#ground'), (13.6, 14.6, 0.9, '#ground')):
            s.append(box([8 - r, y0, 8 - r], [8 + r, y1, 8 + r], tx_, '#ground', '#ground'))
    elif t == 'dragon':
        # two great horns curving up round a glowing orb
        s.append(box([4.8, 7, 6.4], [11.2, 8.4, 9.6], '#sc', '#sct'))
        s += ball(10.6, 2.3, 8.3, 12.9, 0.5, lambda y: ('#orb', '#orb'))
        for sx in (-1, 1):
            for (x0, y0, x1, y1) in ((5.0, 8.4, 6.8, 10.4), (4.0, 10.4, 5.8, 12.4), (3.4, 12.4, 5.0, 14.2), (3.7, 14.2, 4.7, 15.8)):
                if sx > 0: x0, x1 = 16 - x1, 16 - x0
                s.append(box([x0, y0, 7.2], [x1, y1, 8.8], '#bone', '#bone', '#bone'))
    elif t == 'ghost':
        # a little ghost, floating: a round head, a wavy hem, eyes front and back
        s += ball(12.0, 3.4, 9.6, 15.4, 0.6, lambda y: ('#ghost', '#ghost'))
        s += disc(8.4, 9.6, 3.35, '#ghost', '#ghost', '#ghost')
        for (cx, cz) in ((5.6, 5.6), (10.4, 5.6), (5.6, 10.4), (10.4, 10.4), (8, 4.8), (8, 11.2), (4.8, 8), (11.2, 8)):
            s.append(box([cx - 0.9, 7.2, cz - 0.9], [cx + 0.9, 8.4, cz + 0.9], '#ghost', '#ghost', '#ghost'))
        for zf, d_ in ((8 - 3.15, -1), (8 + 3.15, 1)):
            for ex in (6.3, 8.9):
                z0, z1 = (zf - 0.35, zf) if d_ < 0 else (zf, zf + 0.35)
                s.append(box([ex, 11.6, z0], [ex + 1.0, 13.4, z1], '#ink', '#ink', '#ink'))
    elif t == 'poison':
        # a round flask of bubbling poison, bubbles rising off it
        s += ball(10.2, 3.3, 7.0, 13.2, 0.6, lambda y: ('#poison', '#poison') if y < 12.2 else ('#glass', '#poison'))
        s += disc(13.2, 14.4, 1.2, '#glass', '#glass', '#glass') + disc(14.4, 15.0, 1.6, '#glass', '#glass', '#glass')
        for (cx, y0, cz, r) in ((9.6, 15.0, 8.6, 0.55), (6.6, 12.8, 10.8, 0.6), (11.4, 11.6, 6.4, 0.5)):
            s.append(box([cx - r, y0, cz - r], [cx + r, min(16, y0 + 2 * r), cz + r], '#scl', '#scl', '#scl'))
    elif t == 'fairy':
        # a great four-pointed star on a slender stem, a smaller one turned through it (eight points), sparkles round
        s += disc(7, 8.4, 0.5, '#gold', '#gold', '#gold')
        CY = 12.1
        def star(R, z0, z1, thin_x=False, tx_='#fairy'):
            out = [(8 - R * 0.36, CY - R * 0.36, 8 + R * 0.36, CY + R * 0.36)]
            for (w, a0, a1) in ((0.56, 0.3, 0.62), (0.36, 0.62, 0.86), (0.16, 0.86, 1.0)):
                out += [(8 - R * w / 2, CY + R * a0, 8 + R * w / 2, CY + R * a1), (8 - R * w / 2, CY - R * a1, 8 + R * w / 2, CY - R * a0),
                        (8 + R * a0, CY - R * w / 2, 8 + R * a1, CY + R * w / 2), (8 - R * a1, CY - R * w / 2, 8 - R * a0, CY + R * w / 2)]
            els_ = []
            for (x0, y0, x1, y1) in out:
                if thin_x: els_.append(box([z0, y0, x0], [z1, y1, x1], tx_, tx_, tx_))
                else: els_.append(box([x0, y0, z0], [x1, y1, z1], tx_, tx_, tx_))
            return els_
        s += star(3.85, 7.35, 8.65)
        s += rotated(star(2.5, 7.55, 8.45, tx_='#fairyl'), {'origin': [8, CY, 8], 'axis': 'z', 'angle': 45})
        s += [box([7.2, CY - 0.8, 6.9], [8.8, CY + 0.8, 9.1], '#white', '#white', '#white')]
        for (x, y, z) in ((3.6, 15.0, 8), (12.4, 8.9, 8.6), (11.8, 15.3, 7.4)):
            s.append(box([x - 0.45, y - 0.45, z - 0.45], [x + 0.45, y + 0.45, z + 0.45], '#white', '#white', '#white'))
    return s

def plaque(z, north):
    # the type's medallion, small, on the column's face
    z0, z1 = (z - 0.35, z) if north else (z, z + 0.35)
    e = box([6.4, 2.7, z0], [9.6, 5.9, z1], '#gold', '#gold', '#gold')
    e['faces']['north' if north else 'south'] = fc('#medal', [0, 0, 16, 16])
    return e
for t in TYPES:
    els = [box([1.5, 0, 1.5], [14.5, 1, 14.5], '#dark'), box([2.5, 1, 2.5], [13.5, 2.2, 13.5], '#stone'),
           box([4, 2.2, 4], [12, 6.2, 12], '#carved', top='#stone'), box([3.2, 6.2, 3.2], [12.8, 7, 12.8], '#stone'),
           plaque(4, True), plaque(12, False)]
    els += sculpt(t)
    tx = {'dark': T('m_stone_dark'), 'stone': T('m_stone'), 'carved': T('m_stone_carved'), 'gold': T('m_gold4'), 'medal': T(f'm_medal_{t}'),
          'sc': T(f'm_sc_{t}'), 'sct': T(f'm_sc_{t}_top'), 'scl': T(f'm_sc_{t}_l'), 'white': T('m_sc_white'), 'ink': T('m_sc_ink'),
          'leaf': T('m_sc_leaf'), 'leafz': T('m_sc_leaf_z'), 'leafs': T('m_sc_leaf_s'), 'stem': T('m_sc_stem'), 'bolt': T('m_sc_bolt'), 'ice': T('m_sc_ice'), 'icetip': T('m_sc_ice_tip'), 'rock': T('m_sc_rock'),
          'rock2': T('m_sc_rock2'), 'ground': T('m_sc_ground'), 'groundd': T('m_sc_ground_d'), 'bone': T('m_sc_bone'), 'orb': T('m_sc_orb'),
          'ghost': T('m_sc_ghost'), 'poison': T('m_sc_poison'), 'glass': T('m_sc_glass'), 'fairy': T('m_sc_fairy'), 'fairyl': T('m_sc_fairy_l'), 'particle': T('m_stone')}
    if t == 'water': tx['sc'] = T('m_sc_water'); tx['sct'] = T('m_sc_water_top')
    if t == 'ice': tx['rock'] = T('m_rock')
    used = set()
    for e in els:
        for f in e['faces'].values(): used.add(f['texture'][1:])
    tx = {k: v for k, v in tx.items() if k in used or k == 'particle'}
    model(f'{t}_type_statue', tx, els)

# ================================================================== 7. type banners
# A clearer symbol (white, outlined in the type's dark colour), a border of the dark colour inside the gold, and a new ghost.
SYM['ghost'] = ["..#####..", ".#######.", "##..#..##", "##..#..##", "#########", "#########", "#########", "##.###.##", "#...#...#"]
def sym(t, x, y, ox, oy):
    i, j = x - ox, y - oy
    return 0 <= j < 9 and 0 <= i < 9 and SYM[t][j][i] == '#'
for t, h in TYPES.items():
    c = hexc(h); dk = mul(c, 0.5); lt = mix(c, WHITE_L, 0.35)
    def medal(x, y, t=t, c=c, dk=dk, lt=lt):
        dd_ = math.hypot(x - 7.5, y - 7.5)
        if dd_ > 7.6: return GOLD_D
        if dd_ > 6.6: return GOLD if y < 8 else GOLD_D
        if sym(t, x, y, 4, 3): return WHITE_L if y < 8 else WHITE
        if any(sym(t, x + a_, y + b_, 4, 3) for a_, b_ in ((1, 0), (-1, 0), (0, 1), (0, -1))): return dk
        return mix(lt, c, min(1, math.hypot(x - 5, y - 4) / 8)) if dd_ < 6 else mul(c, 0.7)
    tex(f'm_medal_{t}', medal)
    def cloth(x, y, t=t, c=c, dk=dk):
        if y >= 12 and abs(x - 7.5) < (y - 11) * 1.4: return None       # the swallowtail
        fold = [1.0, 1.04, 1.08, 1.03, 0.95, 0.9, 0.95, 1.02, 1.06, 1.02, 0.95, 0.9, 0.96, 1.03, 1.06, 1.0][x]
        if x in (0, 15) or y == 0: return mul(dk, 0.85)
        if x in (1, 14) or y == 1: return mul(GOLD if y < 12 else GOLD_D, fold)
        if x in (2, 13) or y == 2: return mul(dk, fold * 1.1)
        # the hem's edge, following the swallowtail
        if y >= 11 and abs(x - 7.5) < (y - 10) * 1.4: return mul(GOLD_D, fold)
        if sym(t, x, y, 3, 3):
            return mul(WHITE_L, min(1.0, fold)) if not sym(t, x, y + 1, 3, 3) or y < 7 else mul(WHITE, min(1.0, fold))
        if any(sym(t, x + a_, y + b_, 3, 3) for a_, b_ in ((1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (-1, -1), (1, -1), (-1, 1))): return mul(dk, fold)
        return mul(c, fold)
    tex(f'm_cloth_{t}', cloth)
    tex(f'{t}_type_banner_item', cloth)
for t in TYPES:
    els = [box([0.8, 14, 14], [15.2, 15, 15], '#rod'), box([0, 13.6, 13.6], [1, 15.4, 15.4], '#gold'), box([15, 13.6, 13.6], [16, 15.4, 15.4], '#gold')]
    for (x0, x1, z) in ((2, 6, 15.05), (6, 10, 14.85), (10, 14, 15.05)):
        e = box([x0, 0.5, z], [x1, 14, z + 0.45], '#cloth')
        e['faces']['north'] = fc('#cloth', [16 - x1, 2, 16 - x0, 15.5])
        e['faces']['south'] = fc('#cloth', [x0, 2, x1, 15.5])
        e['faces']['east'] = fc('#cloth', [x1 - 0.5, 2, x1, 15.5]); e['faces']['west'] = fc('#cloth', [x0, 2, x0 + 0.5, 15.5])
        e['faces']['up'] = fc('#cloth', [x0, 2, x1, 2.5]); e['faces']['down'] = fc('#cloth', [x0, 15, x1, 15.5])
        els.append(e)
    # tassels on cords from the rod's ends
    for x in (0.5, 15.5):
        els += [box([x - 0.2, 10.8, 14.3], [x + 0.2, 13.6, 14.7], '#cord'), box([x - 0.55, 9.6, 13.95], [x + 0.55, 10.8, 15.05], '#gold', '#gold', '#gold'),
                box([x - 0.45, 8.6, 14.05], [x + 0.45, 9.6, 14.95], '#tassel', '#tassel', '#tassel')]
    model(f'{t}_type_banner', {'rod': T('m_post'), 'gold': T('m_gold4'), 'cord': T('m_gold4'), 'tassel': T(f'm_sc_{t}'), 'cloth': T(f'm_cloth_{t}'),
                               'particle': T(f'm_cloth_{t}')}, els, render='cutout')

# ================================================================== 9. trail marker
# Taller: a dressed stone post on a mossy base, a Poké Ball on top, and a framed board with a bold white arrow.
def arrow_board(x, y):
    if y in (0, 15) or x in (0, 15): return WOOD_D
    if y in (1, 14) or x in (1, 14): return mul(WOOD, 0.85)
    shaft = 6 <= y <= 9 and 2 <= x <= 8
    head = 8 <= x <= 13 and abs(y - 7.5) <= (13.5 - x) * 0.95
    if shaft or head: return WHITE_L if y < 8 else WHITE
    near = any(((6 <= y + b_ <= 9 and 2 <= x + a_ <= 8) or (8 <= x + a_ <= 13 and abs(y + b_ - 7.5) <= (13.5 - x - a_) * 0.95)) for a_, b_ in ((1, 0), (-1, 0), (0, 1), (0, -1)))
    if near: return mul(WOOD_D, 0.8)
    return planks(x, y, WOOD_L, 2)
tex('m_arrow_board', arrow_board)
els = [box([4, 0, 4], [12, 1.5, 12], '#mossy', top='#moss'), box([5.2, 1.5, 5.2], [10.8, 2.3, 10.8], '#stone'),
       box([6, 2.3, 6], [10, 11.2, 10], '#carved', top='#stone'), box([5.5, 11.2, 5.5], [10.5, 12.0, 10.5], '#stone')]
def pick(y):
    if y < 13.7: return ('#white', '#white_top')
    if y < 14.3: return ('#ink', '#ink')
    return ('#red', '#red_top')
els += ball(14.0, 2.4, 12.0, 16.0, 0.5, pick) + disc(13.7, 14.3, 2.45, '#ink', '#ink', '#ink')
# its buttons, round the band
for (f, t_) in (([7.3, 13.3, 5.35], [8.7, 14.7, 5.6]), ([7.3, 13.3, 10.4], [8.7, 14.7, 10.65]), ([5.35, 13.3, 7.3], [5.6, 14.7, 8.7]), ([10.4, 13.3, 7.3], [10.65, 14.7, 8.7])):
    els.append(box(f, t_, '#ink', '#ink', '#ink'))
for (f, t_) in (([7.6, 13.6, 5.2], [8.4, 14.4, 5.35]), ([7.6, 13.6, 10.65], [8.4, 14.4, 10.8]), ([5.2, 13.6, 7.6], [5.35, 14.4, 8.4]), ([10.65, 13.6, 7.6], [10.8, 14.4, 8.4])):
    els.append(box(f, t_, '#white_top', '#white_top', '#white_top'))
b = box([10, 6.6, 7.3], [15.4, 10.4, 8.7], '#plank', '#plank', '#plank')
b['faces']['south'] = fc('#board', [0, 0, 16, 16]); b['faces']['north'] = fc('#board', [16, 0, 0, 16])
els += [b, box([15.4, 7.3, 7.3], [16, 9.7, 8.7], '#plank', '#plank', '#plank')]
model('trail_marker', {'mossy': T('m_mossy_stone'), 'moss': T('m_moss'), 'stone': T('m_stone'), 'carved': T('m_stone_carved'), 'board': T('m_arrow_board'),
                       'plank': T('m_plank'), 'white': T('m_white'), 'white_top': T('m_white_top'), 'red': T('m_red'), 'red_top': T('m_red_top'),
                       'ink': T('m_ink'), 'particle': T('m_stone')}, els)

# tidy: textures nothing uses any more
used = set()
for root, _, files in os.walk(f'{A}/models'):
    for fn in files:
        if fn.endswith('.json'):
            s = open(os.path.join(root, fn)).read()
            for part in s.split(f'{NS}:block/')[1:]: used.add(part.split('"')[0])
        if fn.endswith('.json'):
            s = open(os.path.join(root, fn)).read()
            for part in s.split(f'{NS}:item/')[1:]: used.add('item:' + part.split('"')[0])
gone = []
for fn in sorted(os.listdir(TX)):
    n = fn[:-4]
    if fn.endswith('.png') and n not in used and (n.startswith('m_') or n in ('poke_tiles_old',)):
        os.remove(f'{TX}/{fn}'); gone.append(n)
print('removed unused:', gone)
print('done')
