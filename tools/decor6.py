# The valley's own signs (a route sign, a signpost's arm, a route stone), gravestones, the stones round a rest spot's
# fire, the park's Poké Ball fountain and each habitat type's path tiles. Textures, models, blockstates, item models,
# loot tables, recipes, names and mining tags. (Runs decor3/4/5 first, through the import.)
import json, math, random, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import decor5 as d5
from decor3 import (Canvas, tex, rgb, mul, mix, hexc, jit, box, disc, ball, full_uv, fc, T, A, NS, TX, RED, RED_D, RED_L, WHITE, WHITE_D, WHITE_L,
                    INK, INK_L, GOLD, GOLD_D, GOLD_L, WOOD, WOOD_D, WOOD_L, STONE, STONE_D, STONE_L, planks, dressed, TYPES)
from PIL import Image
model = d5.d4.model
R = '/home/claude/cobblemon_sanctuary/common/src/main/resources'
D = f'{R}/data/cobblemon_sanctuary'
random.seed(31)

# ================================================================== the route sign
CREAM = hexc(0xF2E6C8); CREAM_D = hexc(0xD8C8A4)
def sign_face(x, y):
    if x in (0, 15) or y in (0, 15): return hexc(0x6A4422)
    if x in (1, 14) or y in (1, 14): return hexc(0x8A5C30)
    g = (math.sin(y * 1.3 + x * 0.15) + 1) / 2
    return jit(mix(CREAM, CREAM_D, g * 0.35), 2)
tex('m_rsign_face', sign_face)
tex('m_rsign_wood', lambda x, y: jit(hexc(0x7A4E28) if (y * 3 + x) % 7 else hexc(0x5E3A1C), 3))
tex('m_rsign_header', lambda x, y: jit(mix(RED_L, RED, y / 8) if y < 8 else mix(RED, RED_D, (y - 8) / 8), 2) if not (y in (0,) ) else mix(RED_L, WHITE_L, 0.4))
els = [box([6.5, 0, 6.5], [9.5, 3.2, 9.5], '#wood', '#wood', '#wood')]
body = box([0.5, 3, 6.6], [15.5, 13.6, 9.4], '#wood', '#wood', '#wood')
body['faces']['north'] = fc('#face', [0, 0, 16, 16]); body['faces']['south'] = fc('#face', [0, 0, 16, 16])
els.append(body)
# the red header, rounded at its ends, with a Poké Ball set in the middle of it
els += [box([1.2, 13.6, 6.9], [14.8, 15.4, 9.1], '#header', '#header', '#header'), box([2.4, 15.4, 7.1], [13.6, 15.9, 8.9], '#header', '#header', '#header')]
for z0, z1, face in ((6.45, 6.9, 'north'), (9.1, 9.55, 'south')):
    e = box([6.6, 13.0, z0], [9.4, 15.8, z1], '#header', '#header', '#header')
    e['faces'][face] = fc('#plate', [0, 0, 16, 16])
    els.append(e)
model('route_sign', {'wood': T('m_rsign_wood'), 'face': T('m_rsign_face'), 'header': T('m_rsign_header'), 'plate': T('m_ball_plate'), 'particle': T('m_rsign_face')}, els)

# ================================================================== a signpost's arm: an arrow board on the side of a post
def board_face(x, y):
    if y in (0, 15): return hexc(0x6A4422)
    if y in (1, 14): return hexc(0x8A5C30)
    return jit(mix(CREAM, CREAM_D, 0.25 if y % 5 == 4 else 0.0), 2)
tex('m_board_face', board_face)
els = [box([3.4, 4.8, 14.6], [16, 11.2, 16], '#wood', '#wood', '#wood')]
els[0]['faces']['north'] = fc('#face', [0, 0, 16, 16])
# the point, to the reader's right (the model's west)
for (x0, x1, y0, y1) in ((2.2, 3.4, 5.6, 10.4), (1.2, 2.2, 6.6, 9.4), (0.6, 1.2, 7.4, 8.6)):
    e = box([x0, y0, 14.6], [x1, y1, 16], '#wood', '#wood', '#wood')
    e['faces']['north'] = fc('#face', [4, 4, 12, 12])
    els.append(e)
# iron brackets holding it to the post
for x in (12.0, 5.2):
    els += [box([x, 4.2, 15.3], [x + 1.2, 11.8, 16], '#iron', '#iron', '#iron')]
model('direction_board', {'wood': T('m_rsign_wood'), 'face': T('m_board_face'), 'iron': T('m_cast_iron'), 'particle': T('m_board_face')}, els)

# ================================================================== a route's number stone
MS = hexc(0xB4B0A6)
def milestone(x, y):
    k = (x * 7 + y * 13) % 17
    c = mul(MS, 0.9 if k == 0 else (1.05 if k == 8 else 1.0))
    if y >= 13 and (x * 3 + y) % 4: c = mix(c, hexc(0x5E8E3A), 0.6)          # moss at its foot
    return jit(c, 4)
tex('m_milestone', milestone)
def milestone_face(x, y):
    if (x in (1, 14) and 1 <= y <= 14) or (y in (1, 14) and 1 <= x <= 14): return mul(MS, 0.72)
    if (x in (2, 15) and 2 <= y <= 15) or (y in (2, 15) and 2 <= x <= 15): return mix(MS, WHITE_L, 0.25)
    if y == 4 and 3 <= x <= 12: return mix(RED, MS, 0.35)                     # a painted red line under "ROUTE"
    return milestone(x, min(y, 12))
tex('m_milestone_face', milestone_face)
els = [box([2, 0, 4], [14, 1.5, 12], '#stone', '#stone', '#stone'), box([3, 1.5, 5], [13, 11, 11], '#stone', '#stone', '#stone')]
els[1]['faces']['north'] = fc('#face', [0, 3, 16, 16])
for (x0, x1, y0, y1) in ((3.6, 12.4, 11, 12.5), (4.6, 11.4, 12.5, 13.5), (6.0, 10.0, 13.5, 14.2)):
    e = box([x0, y0, 5], [x1, y1, 11], '#stone', '#stone', '#stone')
    e['faces']['north'] = fc('#face', [(x0 - 3) * 1.6, 0, (x1 - 3) * 1.6, 3])
    els.append(e)
# a tuft of moss and a pebble at its foot
els += [box([11.5, 1.5, 3.6], [13.6, 2.2, 5], '#moss', '#moss', '#moss'), box([2.4, 1.5, 10.2], [4.2, 2.3, 12.2], '#moss', '#moss', '#moss')]
model('route_stone', {'stone': T('m_milestone'), 'face': T('m_milestone_face'), 'moss': T('m_moss'), 'particle': T('m_milestone')}, els)

# ================================================================== gravestones
GS = hexc(0x8E8C86)
def grave(x, y):
    k = (x * 5 + y * 11) % 13
    c = mul(GS, 0.86 if k == 0 else (1.06 if k == 6 else 1.0))
    if (y > 10 and (x + y * 3) % 3 == 0) or (y < 3 and x < 5 and (x + y) % 2 == 0): c = mix(c, hexc(0x567E3A), 0.55)
    if (x * 11 + y * 7) % 29 == 0: c = mul(c, 0.7)                              # a crack
    return jit(c, 4)
tex('m_grave', grave)
def grave_face(x, y):
    # a small engraved Poké Ball and two lines where a name was
    dx, dy = x - 7.5, y - 5.5
    r = math.hypot(dx, dy)
    if 2.4 < r < 3.3 or (abs(dy) < 0.5 and r < 3.3) or r < 0.9: return mul(GS, 0.62)
    if y in (10, 12) and 4 <= x <= 11: return mul(GS, 0.7)
    return grave(x, y)
tex('m_grave_face', grave_face)
def faced(e, face_uv):
    e['faces']['north'] = fc('#face', face_uv)
    return e
G0 = [box([3, 0, 5.5], [13, 1.2, 10.5], '#stone', '#stone', '#stone'),
      faced(box([4, 1.2, 6.5], [12, 9, 9.5], '#stone', '#stone', '#stone'), [0, 4, 16, 16]),
      faced(box([4.6, 9, 6.5], [11.4, 10.2, 9.5], '#stone', '#stone', '#stone'), [1, 2, 15, 4]), faced(box([5.8, 10.2, 6.5], [10.2, 11, 9.5], '#stone', '#stone', '#stone'), [3, 0, 13, 2])]
G1 = [box([4, 0, 5.5], [12, 1.5, 10.5], '#stone', '#stone', '#stone'), box([5, 1.5, 6.5], [11, 2.5, 9.5], '#stone', '#stone', '#stone'),
      faced(box([6.8, 2.5, 7], [9.2, 13, 9], '#stone', '#stone', '#stone'), [5.5, 2, 10.5, 16]), faced(box([4.2, 8.5, 7], [11.8, 10.5, 9], '#stone', '#stone', '#stone'), [1, 4, 15, 7])]
G2 = [faced(box([3, 0, 6], [13, 6.8, 10], '#stone', '#stone', '#stone'), [0, 3, 16, 16]), faced(box([3.8, 6.8, 6.2], [12.2, 8, 9.8], '#stone', '#stone', '#stone'), [1, 1, 15, 3])]
for i, els in enumerate((G0, G1, G2)):
    model(f'gravestone_{i}', {'stone': T('m_grave'), 'face': T('m_grave_face'), 'particle': T('m_grave')}, els)

# ================================================================== the stones round a fire
def ring_stone(x, y):
    k = (x // 3 + y // 3 * 5) % 4
    c = [hexc(0x8C8A86), hexc(0x7A7874), hexc(0x9C9A94), hexc(0x6E6C68)][k]
    if x % 3 == 0 or y % 3 == 0: c = mul(c, 0.85)
    return jit(c, 5)
tex('m_ring_stone', ring_stone)
tex('m_ring_soot', lambda x, y: jit(mix(hexc(0x4A4844), hexc(0x2A2826), ((x + y) % 5) / 5), 4))
def stone(x0, z0, x1, z1, h):
    # a rounded stone: its top a little in from its sides, sooty on top
    return [box([x0, 0, z0], [x1, h - 0.6, z1], '#stone', '#stone', '#stone'), box([x0 + 0.5, h - 0.6, z0 + 0.5], [x1 - 0.5, h, z1 - 0.5], '#stone', '#soot', '#stone')]
edge = stone(1.4, 2.2, 5.4, 6.2, 3.2) + stone(6.0, 1.2, 10.4, 5.6, 3.8) + stone(11.0, 2.4, 14.8, 6.0, 3.0) + stone(4.2, 5.4, 7.0, 8.0, 2.0)
corner = stone(9.0, 1.2, 13.2, 5.4, 3.4) + stone(11.6, 5.0, 14.9, 8.8, 2.9) + stone(6.2, 0.8, 9.0, 3.6, 2.2)
model('fire_ring_edge', {'stone': T('m_ring_stone'), 'soot': T('m_ring_soot'), 'particle': T('m_ring_stone')}, edge)
model('fire_ring_corner', {'stone': T('m_ring_stone'), 'soot': T('m_ring_soot'), 'particle': T('m_ring_stone')}, corner)

# ================================================================== the Poké Ball fountain
# water streaming down (four frames, moving), light and see-through
frames = 4
im = Image.new('RGBA', (16, 16 * frames))
for f in range(frames):
    for y in range(16):
        for x in range(16):
            yy = (y - f * 4) % 16
            streak = (x * 5 + yy * 2) % 9 < 2
            base = mix(hexc(0x9ED8FF), hexc(0x4A9CE8), yy / 16)
            a = 200
            if streak: base, a = mix(base, WHITE_L, 0.65), 235
            im.putpixel((x, y + 16 * f), rgb(base, a))
im.save(f'{TX}/m_fountain_water.png')
json.dump({'animation': {'frametime': 3}}, open(f'{TX}/m_fountain_water.png.mcmeta', 'w'))
els = disc(0, 1.0, 5.0, '#stone', '#stone', '#stone') + disc(1.0, 1.8, 3.6, '#stone', '#stone', '#stone') + disc(1.8, 4.6, 2.2, '#carved', '#stone', '#stone')
els += disc(4.6, 5.6, 3.4, '#stone', '#stone', '#stone')
def pick(y):
    if y < 9.7: return ('#white', '#white_top')
    if y < 10.5: return ('#ink', '#ink')
    return ('#red', '#red_top')
els += ball(10.1, 4.4, 5.6, 14.5, 0.6, pick) + disc(9.7, 10.5, 4.55, '#ink', '#ink', '#ink')
# the button, front and back, glowing a little
for zf, z0, z1 in ((8 - 4.4, 8 - 4.9, 8 - 4.4), (8 + 4.4, 8 + 4.4, 8 + 4.9)):
    e = box([6.8, 8.9, z0], [9.2, 11.3, z1], '#ink', '#ink', '#ink')
    els.append(e)
    g = box([7.3, 9.4, z0 - 0.15 if z0 < 8 else z1], [8.7, 10.8, z0 if z0 < 8 else z1 + 0.15], '#glow', '#glow', '#glow')
    for k in g['faces']: g['faces'][k]['uv'] = [5, 5, 11, 11]
    g['shade'] = False
    els.append(g)
# four arcs of water from the band out and down into the pool, and a little spout on top
ARC = ((4.2, 5.6, 9.4, 10.8), (5.6, 6.9, 8.4, 10.4), (6.9, 7.9, 6.4, 9.0), (7.9, 8.7, 3.4, 6.6), (8.7, 9.3, -2.0, 3.6))
for (ax, az) in ((1, 0), (-1, 0), (0, 1), (0, -1)):
    for (o0, o1, y0, y1) in ARC:
        if ax:
            x0, x1 = (8 + o0, 8 + o1) if ax > 0 else (8 - o1, 8 - o0)
            e = box([x0, y0, 7.1], [x1, y1, 8.9], '#water', '#water', '#water')
        else:
            z0, z1 = (8 + o0, 8 + o1) if az > 0 else (8 - o1, 8 - o0)
            e = box([7.1, y0, z0], [8.9, y1, z1], '#water', '#water', '#water')
        for k in e['faces']: e['faces'][k]['uv'] = [0, 0, 4, 16]
        e['shade'] = False
        els.append(e)
sp = box([7.5, 14.5, 7.5], [8.5, 16, 8.5], '#water', '#water', '#water')
for k in sp['faces']: sp['faces'][k]['uv'] = [0, 0, 4, 16]
els.append(sp)
model('poke_ball_fountain', {'stone': T('m_stone'), 'carved': T('m_stone_carved'), 'red': T('m_red'), 'red_top': T('m_red_top'), 'white': T('m_white'),
                             'white_top': T('m_white_top'), 'ink': T('m_ink'), 'glow': T('m_button'), 'water': T('m_fountain_water'), 'particle': T('m_red')},
      els, render='translucent')

# ================================================================== each habitat type's path tiles
def grid(x, y, n=8): return x % n == 0 or y % n == 0
def tiles_tex(name, top, side):
    tex(f'{name}_top', top); tex(f'{name}_side', side)
TILE = {}
# water: blue glazed tiles, a white wave on each, sandy joints
def water_top(x, y):
    if grid(x, y): return hexc(0xD8CCA8)
    tx, ty = x % 8, y % 8
    if abs(ty - (4 + 1.4 * math.sin((tx - 1) / 6 * 2 * math.pi))) < 0.7 and 1 <= tx <= 7: return hexc(0xE8F6FF)
    return jit(mix(hexc(0x5AA8E0), hexc(0x2E6EB4), (tx + ty) / 14), 3)
TILE['water'] = (water_top, lambda x, y: hexc(0xD8CCA8) if y in (0, 8) else jit(mix(hexc(0x4A90D0), hexc(0x2A5E9E), (y % 8) / 8), 3))
# grass: mossy flagstones, a green leaf set in the middle
def grass_top(x, y):
    if x == 0 or y == 0 or (y == 8 and x < 9) or (x == 9 and y > 8): return hexc(0x4E7A34)
    dx, dy = x - 11.5, y - 4
    if abs(dx * 0.7 + dy * 0.7) < 0.6 and abs(dx) < 3: return hexc(0xC8F090)
    if (dx * dx) / 9 + (dy * dy) / 4 < 1: return jit(hexc(0x6CBC48), 3)
    if (x * 3 + y * 5) % 7 == 0: return jit(hexc(0x6A9A44), 4)
    return jit(hexc(0x9A9C8A), 5)
TILE['grass'] = (grass_top, lambda x, y: hexc(0x4E7A34) if y == 0 else jit(hexc(0x8A8C7A) if y > 3 else hexc(0x6A9A44), 5))
# fire: dark basalt tiles with glowing cracks between them
def fire_top(x, y):
    if grid(x, y): return mix(hexc(0xFFB040), hexc(0xE0501A), ((x + y) % 4) / 4)
    if (x * 7 + y * 3) % 23 == 0: return hexc(0xC84818)
    return jit(mix(hexc(0x4A4448), hexc(0x2E2A2E), ((x % 8) + (y % 8)) / 14), 3)
TILE['fire'] = (fire_top, lambda x, y: mix(hexc(0xFFB040), hexc(0xE0501A), 0.5) if y in (0, 8) else jit(hexc(0x3A3438), 3))
# electric: slate tiles with a yellow bolt across each
def electric_top(x, y):
    if grid(x, y): return hexc(0x2E3238)
    tx, ty = x % 8, y % 8
    bolt = (ty, tx) in {(1, 4), (1, 5), (2, 3), (2, 4), (3, 2), (3, 3), (3, 4), (3, 5), (4, 3), (4, 4), (5, 2), (5, 3), (6, 1), (6, 2)}
    if bolt: return hexc(0xFFD828)
    return jit(mix(hexc(0x6A7078), hexc(0x4A5058), (tx + ty) / 14), 3)
TILE['electric'] = (electric_top, lambda x, y: hexc(0xFFD828) if y == 1 else (hexc(0x2E3238) if y in (0, 8) else jit(hexc(0x565C64), 3)))
# ice: pale ice bricks, frost at their edges
def ice_top(x, y):
    row = y // 4
    off = 4 if row % 2 else 0
    if y % 4 == 0 or (x + off) % 8 == 0: return hexc(0xF0FAFF)
    return jit(mix(hexc(0xB8E4F6), hexc(0x86C4E4), ((x + off) % 8) / 8), 3)
TILE['ice'] = (ice_top, ice_top)
# rock: rough khaki flagstones, uneven joints
def rock_top(x, y):
    joint = y in (0, 7) and True or x == 0 or (y < 7 and x == 10) or (y > 7 and x == 5) or (y == 12 and x > 5)
    if joint: return hexc(0x6A5A3A)
    return jit(mix(hexc(0xC4AE7A), hexc(0x9A8458), ((x * 3 + y * 5) % 11) / 11), 5)
TILE['rock'] = (rock_top, lambda x, y: hexc(0x6A5A3A) if y in (0, 7) or x in (0, 10) else jit(hexc(0xA8925E), 5))
# ground: sandstone tiles, a sun worked into each
def ground_top(x, y):
    if grid(x, y): return hexc(0xA8844C)
    tx, ty = x % 8 - 4, y % 8 - 4
    r = math.hypot(tx, ty)
    if r < 1.3: return hexc(0xC86A2A)
    if 2.0 < r < 2.8 and (round(math.atan2(ty, tx) / (math.pi / 4)) % 2 == 0): return hexc(0xC86A2A)
    return jit(mix(hexc(0xEED4A0), hexc(0xD6B47A), (x % 8 + y % 8) / 14), 3)
TILE['ground'] = (ground_top, lambda x, y: hexc(0xA8844C) if y in (0, 8) else jit(hexc(0xDCBC84), 3))
# dragon: dark purple stone, gold scales
def dragon_top(x, y):
    # rows of scales, each a U of gold opening up, the rows offset by half a scale
    row = y // 4
    cx = (x + (4 if row % 2 else 0)) % 8
    d = math.hypot((cx - 3.5) / 1.25, (y % 4) + 0.6)
    if 2.55 < d < 3.35: return hexc(0xE8BC4A)
    if d <= 2.55: return jit(mix(hexc(0x7A62B8), hexc(0x4A3880), d / 2.55), 3)
    return jit(hexc(0x3A2C66), 3)
TILE['dragon'] = (dragon_top, lambda x, y: hexc(0xD8A83A) if y in (0, 15) else jit(hexc(0x46367A), 3))
# ghost: cracked dark stone, a faint violet glow in the cracks
def ghost_top(x, y):
    crack = (abs(x - y) == 0 and 2 < x < 11) or (y == 10 and 8 < x < 15) or (x == 4 and 9 < y < 15) or grid(x, y, 16)
    if crack: return mix(hexc(0xB488F0), hexc(0x6A48B0), ((x + y) % 3) / 3)
    return jit(mix(hexc(0x4C4A52), hexc(0x36343C), ((x * 5 + y * 3) % 9) / 9), 4)
TILE['ghost'] = (ghost_top, lambda x, y: jit(hexc(0x3E3C44), 4) if y else hexc(0x8A68C8))
# poison: violet tiles, lime grout
def poison_top(x, y):
    if grid(x, y): return hexc(0x9ADC48)
    tx, ty = x % 8, y % 8
    if (tx, ty) in ((5, 2), (2, 5), (3, 3)): return hexc(0xC89AE0)
    return jit(mix(hexc(0x9A5AB8), hexc(0x6E3A8A), (tx + ty) / 14), 3)
TILE['poison'] = (poison_top, lambda x, y: hexc(0x9ADC48) if y in (0, 8) else jit(hexc(0x7E4698), 3))
# fairy: pink and white marble, a little star where four meet
def fairy_top(x, y):
    dx, dy = min(x % 8, 8 - x % 8), min(y % 8, 8 - y % 8)
    if (dx == 0 and dy <= 1) or (dy == 0 and dx <= 1): return hexc(0xFFE88A)
    if grid(x, y): return hexc(0xF4D0E4)
    pink = ((x // 8) + (y // 8)) % 2 == 0
    base = hexc(0xF4A8CE) if pink else hexc(0xFFF4FA)
    if (x * 3 + y * 7) % 13 == 0: base = mix(base, hexc(0xE080B0), 0.4)
    return jit(base, 2)
TILE['fairy'] = (fairy_top, lambda x, y: hexc(0xF4D0E4) if y in (0, 8) else jit(hexc(0xF0B8D8) if (x // 8) % 2 == 0 else hexc(0xFFF0F6), 2))
for t in TYPES:
    top, side = TILE[t]
    tiles_tex(f'{t}_path_tiles', top, side)
    json.dump({'parent': 'minecraft:block/cube_bottom_top', 'textures': {'top': T(f'{t}_path_tiles_top'), 'side': T(f'{t}_path_tiles_side'), 'bottom': T(f'{t}_path_tiles_side')}},
              open(f'{A}/models/block/{t}_path_tiles.json', 'w'), indent=1)

# ================================================================== blockstates, items, loot, recipes, names, tags
def bs(name, variants): json.dump({'variants': variants}, open(f'{A}/blockstates/{name}.json', 'w'), indent=1)
ROT = {'north': 0, 'east': 90, 'south': 180, 'west': 270}
def m(n, y=0):
    v = {'model': f'{NS}:block/{n}'}
    if y: v['y'] = y
    return v
for n in ('route_sign', 'direction_board', 'route_stone'): bs(n, {f'facing={f}': m(n, y) for f, y in ROT.items()})
bs('gravestone', {f'facing={f},style={i}': m(f'gravestone_{i}', y) for f, y in ROT.items() for i in range(3)})
bs('fire_ring', {f'corner={c},facing={f}': m('fire_ring_corner' if c == 'true' else 'fire_ring_edge', y) for f, y in ROT.items() for c in ('false', 'true')})
bs('poke_ball_fountain', {'': m('poke_ball_fountain')})
for t in TYPES: bs(f'{t}_path_tiles', {'': m(f'{t}_path_tiles')})
ITEMS = {'route_sign': 'route_sign', 'direction_board': 'direction_board', 'route_stone': 'route_stone', 'gravestone': 'gravestone_0',
         'fire_ring': 'fire_ring_edge', 'poke_ball_fountain': 'poke_ball_fountain', **{f'{t}_path_tiles': f'{t}_path_tiles' for t in TYPES}}
for item, mdl in ITEMS.items():
    json.dump({'parent': f'{NS}:block/{mdl}'}, open(f'{A}/models/item/{item}.json', 'w'), indent=1)
    json.dump({'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': f'{NS}:{item}'}],
                                                    'conditions': [{'condition': 'minecraft:survives_explosion'}]}]},
              open(f'{D}/loot_table/blocks/{item}.json', 'w'), indent=1)
def recipe(bid, r): json.dump(r, open(f'{D}/recipe/{bid}.json', 'w'), indent=1)
def shapeless(bid, items, count):
    recipe(bid, {'type': 'minecraft:crafting_shapeless', 'category': 'decorations', 'ingredients': [{'item': i} if ':' in i and not i.startswith('#') else {'tag': i[1:]} for i in items],
                 'result': {'id': f'{NS}:{bid}', 'count': count}})
def shaped(bid, pattern, key, count):
    recipe(bid, {'type': 'minecraft:crafting_shaped', 'category': 'decorations', 'pattern': pattern, 'key': key, 'result': {'id': f'{NS}:{bid}', 'count': count}})
shapeless('route_sign', ['minecraft:oak_sign', 'minecraft:red_dye', 'minecraft:white_dye'], 1)
shapeless('direction_board', ['minecraft:oak_sign', 'minecraft:stick'], 1)
shaped('route_stone', ['C', 'S'], {'C': {'item': 'minecraft:chiseled_stone_bricks'}, 'S': {'item': 'minecraft:stone_bricks'}}, 1)
shapeless('gravestone', ['minecraft:mossy_cobblestone', 'minecraft:stone_button'], 1)
shapeless('fire_ring', ['minecraft:cobblestone', 'minecraft:cobblestone', 'minecraft:charcoal'], 4)
shaped('poke_ball_fountain', [' B ', 'SWS', 'SSS'], {'B': {'item': 'cobblemon:poke_ball'}, 'W': {'item': 'minecraft:water_bucket'}, 'S': {'item': 'minecraft:stone_bricks'}}, 1)
DYE = {'water': 'minecraft:blue_dye', 'grass': 'minecraft:lime_dye', 'fire': 'minecraft:orange_dye', 'electric': 'minecraft:yellow_dye', 'ice': 'minecraft:light_blue_dye',
       'rock': 'minecraft:brown_dye', 'ground': 'minecraft:sand', 'dragon': 'minecraft:purple_dye', 'ghost': 'minecraft:black_dye', 'poison': 'minecraft:magenta_dye',
       'fairy': 'minecraft:pink_dye'}
for t in TYPES: shapeless(f'{t}_path_tiles', ['minecraft:stone_bricks'] * 4 + [DYE[t]], 4)
lang_path = f'{A}/lang/en_us.json'
lang = json.load(open(lang_path, encoding='utf-8'))
lang.update({f'block.{NS}.route_sign': 'Route Sign', f'block.{NS}.direction_board': 'Signpost Arm', f'block.{NS}.route_stone': 'Route Stone',
             f'block.{NS}.gravestone': 'Gravestone', f'block.{NS}.fire_ring': 'Fire Ring Stones', f'block.{NS}.poke_ball_fountain': 'Poké Ball Fountain'})
for t in TYPES: lang[f'block.{NS}.{t}_path_tiles'] = f'{t.capitalize()} Path Tiles'
json.dump(lang, open(lang_path, 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
for tool, ids in (('pickaxe', ['route_stone', 'gravestone', 'fire_ring', 'poke_ball_fountain'] + [f'{t}_path_tiles' for t in TYPES]), ('axe', ['route_sign', 'direction_board'])):
    tag = f'{R}/data/minecraft/tags/block/mineable/{tool}.json'
    tg = json.load(open(tag))
    for i in ids:
        if f'{NS}:{i}' not in tg['values']: tg['values'].append(f'{NS}:{i}')
    json.dump(tg, open(tag, 'w'), indent=1)
print('signs, stones, fountain and tiles done')
