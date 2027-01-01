# The valley's decoration blocks: textures, models, blockstates, item models, loot tables, recipes and names.
# Run from anywhere: python3 tools/decor2.py
import json, random, math, os
from PIL import Image

R = '/home/claude/cobblemon_sanctuary/common/src/main/resources'
A = f'{R}/assets/cobblemon_sanctuary'
D = f'{R}/data/cobblemon_sanctuary'
NS = 'cobblemon_sanctuary'
for p in ['textures/block', 'models/block', 'models/item', 'blockstates']: os.makedirs(f'{A}/{p}', exist_ok=True)
for p in ['loot_table/blocks', 'recipe']: os.makedirs(f'{D}/{p}', exist_ok=True)


def clamp(v): return max(0, min(255, int(round(v))))


def tex(name, fn, seed=1):
    random.seed(hash(name) & 0xffff ^ seed)
    im = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            c = fn(x, y)
            if c is None: im.putpixel((x, y), (0, 0, 0, 0)); continue
            a = c[3] if len(c) > 3 else 255
            im.putpixel((x, y), (clamp(c[0]), clamp(c[1]), clamp(c[2]), clamp(a)))
    im.save(f'{A}/textures/block/{name}.png')


def n(a=6): return random.uniform(-a, a)
def mul(c, f): return [v * f for v in c[:3]]
def mix(a, b, t): return [a[i] * (1 - t) + b[i] * t for i in range(3)]


RED = (214, 52, 48); WHITE = (238, 236, 230); BLACK = (40, 38, 44); GOLD = (232, 190, 70)

# ================================================================== textures
# ---- Poké Ball lamp
tex('poke_lamp_red', lambda x, y: [v + n(4) for v in mul(RED, 1.12 - y / 40)] if not (x in (2, 3) and y in (2, 3)) else (255, 170, 160))
tex('poke_lamp_white', lambda x, y: [v + n(3) for v in mul(WHITE, 1.0 - y / 60)])
tex('poke_lamp_band', lambda x, y: [v + n(3) for v in BLACK])
tex('poke_lamp_button', lambda x, y: (255, 252, 214) if (x - 7.5) ** 2 + (y - 7.5) ** 2 < 30 else (60, 58, 64))
tex('poke_lamp_neck', lambda x, y: [v + n(5) for v in ((70, 72, 80) if x % 4 else (52, 54, 60))])

# ---- crates of berries
def crate_side(x, y):
    frame = x in (0, 15) or y in (0, 15)
    if frame: return [v + n(4) for v in (104, 70, 40)]
    slat = (y - 1) // 5
    if (y - 1) % 5 == 4: return (70, 46, 26)
    base = [(170, 122, 74), (160, 114, 68), (176, 128, 80)][slat % 3]
    if abs(x - y) <= 0 or abs(x - (15 - y)) <= 0: return mul(base, 0.8)
    return [v + n(5) for v in base]
tex('crate_side', crate_side)
tex('crate_bottom', lambda x, y: [v + n(5) for v in ((150, 104, 62) if y % 4 != 3 else (104, 70, 40))])
BERRIES = {'oran': ((62, 112, 214), (120, 170, 250)), 'pecha': ((236, 130, 170), (252, 196, 214)),
           'cheri': ((214, 46, 52), (250, 120, 110)), 'sitrus': ((236, 204, 60), (252, 240, 150))}
for b, (c, hi) in BERRIES.items():
    def top(x, y, c=c, hi=hi):
        if x in (0, 15) or y in (0, 15): return [v + n(4) for v in (104, 70, 40)]
        # round berries heaped in the crate, a highlight on each, dark gaps between
        cx, cy = (x - 1) % 4, (y - 1 + (2 if (x - 1) // 4 % 2 else 0)) % 4
        d = (cx - 1.5) ** 2 + (cy - 1.5) ** 2
        if d > 3.2: return (46, 34, 24)
        if cx == 1 and cy == 1: return hi
        return [v + n(8) for v in mul(c, 1.0 - d / 14)]
    tex(f'crate_{b}_top', top)

# ---- apricorn basket
def wicker(x, y):
    band = (y // 2) % 2
    w = ((x + band * 2) // 2) % 2
    base = (214, 172, 106) if w else (160, 116, 64)
    if y % 2 == 1 and x % 2 == band: base = (120, 84, 44)
    return [v + n(5) for v in base]
tex('basket_wicker', wicker)
APRI = [(214, 52, 48), (236, 204, 60), (62, 112, 214), (80, 170, 80), (236, 140, 180), (240, 240, 232), (60, 56, 60)]
def apricorns(x, y):
    cx, cy = x % 5, (y + (2 if x // 5 % 2 else 0)) % 5
    d = (cx - 2) ** 2 + (cy - 2) ** 2
    if d > 5: return (70, 50, 30)
    c = APRI[(x // 5 * 3 + (y + (2 if x // 5 % 2 else 0)) // 5) % len(APRI)]
    if cx == 1 and cy == 1: return mix(c, (255, 255, 255), 0.5)
    if cy == 0 and cx == 2: return (90, 60, 30)
    return [v + n(6) for v in mul(c, 1.0 - d / 16)]
tex('basket_apricorns', apricorns)

# ---- Poké Ball planter and its flowers
tex('planter_soil', lambda x, y: [v + n(8) for v in (84, 58, 38)] if (x * 7 + y * 3) % 5 else (64, 44, 28))
def flowers(x, y):
    # three stems with blossoms (the rest clear)
    for sx, col in ((3, (240, 90, 120)), (8, (250, 210, 80)), (12, (170, 120, 240))):
        top = 4 + (sx % 3)
        if x == sx and y >= top + 2: return (70, 150, 60)
        if (x - sx) ** 2 + (y - top) ** 2 <= 2.2: return col if (x, y) != (sx, top) else (255, 240, 200)
        if y >= 13 and abs(x - sx) == 1: return (86, 170, 70)
    return None
tex('planter_flowers', flowers)

# ---- paw-print paving
def paw(x, y):
    # a pad and four toes, around (8, 9)
    pad = ((x - 7.5) / 3.2) ** 2 + ((y - 9.5) / 2.4) ** 2 <= 1
    toes = any((x - tx) ** 2 + (y - ty) ** 2 <= 1.3 for tx, ty in ((4.5, 5.5), (7, 4), (9.5, 4), (11.5, 5.8)))
    return pad or toes
def paving(base, dark):
    def f(x, y):
        if x in (0, 15) or y in (0, 15): return mul(base, 0.8)
        if paw(x, y): return [v + n(3) for v in dark]
        return [v + n(6) for v in base]
    return f
tex('paw_paving_top', paving((150, 150, 150), (96, 96, 100)))
tex('paw_paving_side', lambda x, y: mul((140, 140, 142), 0.8) if y in (0, 15) or (y in (7, 8)) or (x == (0 if y < 8 else 8)) else [v + n(6) for v in (140, 140, 142)])
tex('paw_paving_sand_top', paving((226, 208, 160), (176, 150, 100)))
tex('paw_paving_sand_side', lambda x, y: mul((216, 198, 150), 0.82) if y in (0, 15, 5, 10) else [v + n(5) for v in (216, 198, 150)])

# ---- incense burner
BRONZE = (176, 122, 64)
tex('incense_bronze', lambda x, y: [v + n(6) for v in mul(BRONZE, 0.9 + 0.2 * ((x + y) % 4 == 0))])
tex('incense_top', lambda x, y: (60, 40, 30) if (x - 7.5) ** 2 + (y - 7.5) ** 2 < 6 else ([255, 160, 80] if (x - 7.5) ** 2 + (y - 7.5) ** 2 < 2 else [v + n(6) for v in BRONZE]))

# ---- fossils
def stone(x, y, base=(128, 126, 122)): return [v + n(7) for v in base]
def helix(x, y):
    a = math.atan2(y - 7.5, x - 7.5); r = math.hypot(x - 7.5, y - 7.5)
    spiral = abs((r - (a + math.pi) / (2 * math.pi) * 2.2) % 2.2 - 1.1) < 0.5 and r < 7
    return [v + n(4) for v in (196, 178, 140)] if spiral else (stone(x, y) if r >= 6.6 or r < 0.8 else [v + n(4) for v in (110, 96, 76)])
tex('helix_fossil_block', helix)
def dome(x, y):
    r = math.hypot((x - 7.5) / 1.0, (y - 9) / 0.8)
    if r < 6.2 and y <= 12:
        if (x + y) % 3 == 0 and r < 5.6: return (120, 100, 74)
        if y == 12 or r > 5.4: return (100, 82, 60)
        return [v + n(5) for v in (184, 160, 118)]
    return stone(x, y)
tex('dome_fossil_block', dome)
def amber(x, y):
    d = math.hypot(x - 7.5, y - 7.5)
    bug = (abs(x - 7.5) < 1.2 and 4 <= y <= 11) or (y in (6, 9) and 5 <= x <= 10)
    if bug: return (90, 50, 20)
    return [v + n(8) for v in mix((250, 170, 40), (200, 100, 20), d / 11)]
tex('old_amber_block', amber)

# ---- Pokémon Center tiles, the healing counter
def tiles(x, y):
    row = y // 4
    off = 4 if row % 2 else 0
    col = ((x + off) // 8) % 2
    base = RED if (row + col) % 2 == 0 else WHITE
    if y % 4 == 3 or (x + off) % 8 == 7: return mul(base, 0.72)
    return [v + n(4) for v in mul(base, 1.05 - (y % 4) * 0.04)]
tex('poke_tiles', tiles)
def counter_front(x, y):
    if y < 5: return [v + n(3) for v in RED]
    if y == 5: return (170, 30, 30)
    if 7 <= y <= 12 and 3 <= x <= 12: return (210, 230, 240) if not (x in (3, 12) or y in (7, 12)) else (150, 160, 170)
    return [v + n(3) for v in WHITE]
tex('counter_front', counter_front)
tex('counter_side', lambda x, y: [v + n(3) for v in (RED if y < 5 else WHITE)] if y != 5 else (170, 30, 30))
tex('counter_top', lambda x, y: [v + n(3) for v in (226, 228, 232)] if not (x in (0, 15) or y in (0, 15)) else (190, 192, 196))
tex('counter_ball', lambda x, y: [v + n(3) for v in (RED if y < 7 else (WHITE if y > 8 else BLACK))])

# ---- evolution stone crystals (a cluster on a clear background)
STONES = {'fire': ((236, 110, 40), (255, 200, 90)), 'water': ((60, 130, 230), (170, 220, 255)),
          'thunder': ((232, 196, 40), (255, 252, 190)), 'leaf': ((70, 160, 60), (190, 240, 120))}
for s, (c, hi) in STONES.items():
    def cluster(x, y, c=c, hi=hi):
        for cx, w, top in ((8, 2.2, 1), (4, 1.6, 6), (12, 1.6, 5)):
            if y >= top and abs(x - cx) <= w * (y - top + 2) / 10 + 0.6:
                if abs(x - cx) < 0.7: return hi
                return [v + n(8) for v in mul(c, 0.8 + 0.4 * (x < cx))]
        return None
    tex(f'{s}_stone_crystal', cluster)

# ---- type statues and banners: each type's colour and symbol
TYPES = {
    'water': (74, 144, 226), 'grass': (100, 186, 80), 'fire': (238, 110, 50), 'electric': (240, 202, 50),
    'ice': (140, 214, 230), 'rock': (184, 160, 96), 'ground': (214, 170, 96), 'dragon': (110, 80, 220),
    'ghost': (110, 90, 160), 'poison': (170, 90, 190), 'fairy': (236, 150, 200),
}
SYM = {
    'water': ["....#....", "...###...", "..#####..", ".#######.", ".#######.", ".#######.", "..#####..", "...###...", "........."],
    'grass': ["......##.", "....####.", "...#####.", "..######.", "..#####..", ".#.###...", "#...#....", ".........", "........."],
    'fire': ["....#....", "...##....", "...###.#.", "..#####..", ".######.#", ".#######.", ".###.###.", "..#...#..", "........."],
    'electric': [".....##..", "....##...", "...##....", "..######.", "....##...", "...##....", "..##.....", ".##......", "........."],
    'ice': ["....#....", ".#..#..#.", "..#.#.#..", "...###...", "#########", "...###...", "..#.#.#..", ".#..#..#.", "....#...."],
    'rock': ["...###...", "..#####..", ".###.###.", "#####.###", "#########", ".#######.", "..#####..", ".........", "........."],
    'ground': [".........", "....#....", "...###...", "..#####..", ".#######.", "#########", ".........", "#########", "........."],
    'dragon': ["#.......#", "##.....##", ".##...##.", "..#####..", "..##.##..", "..#####..", "...###...", "....#....", "........."],
    'ghost': ["...###...", "..#####..", ".##.#.##.", ".#######.", ".#######.", ".#######.", ".#######.", ".#.#.#.#.", "........."],
    'poison': ["...###...", "..#...#..", "..#.#.#..", "...###...", "....#....", "..#####..", ".#.....#.", ".#.....#.", "..#####.."],
    'fairy': ["....#....", "....#....", "...###...", "#########", ".#######.", "..#####..", "..##.##..", ".##...##.", "#.......#"],
}
def sym_at(t, x, y, ox, oy):
    i, j = x - ox, y - oy
    return 0 <= j < 9 and 0 <= i < 9 and SYM[t][j][i] == '#'
for t, c in TYPES.items():
    dark = mul(c, 0.55)
    def statue_side(x, y, t=t, c=c, dark=dark):
        # polished stone with the type's emblem inlaid: a coloured disc, the symbol in white
        d = math.hypot(x - 7.5, y - 7.5)
        if d <= 7.2:
            if d > 6.3: return dark
            if sym_at(t, x, y, 4, 3): return (250, 250, 246)
            return [v + n(3) for v in c]
        return [v + n(5) for v in (190, 186, 178)]
    tex(f'statue_{t}', statue_side)
    def banner(x, y, t=t, c=c, dark=dark):
        if y >= 14 and x % 3 == 1: return None  # a tasselled hem
        if x in (0, 15): return dark
        if y == 0: return mul(dark, 0.8)
        if y in (1, 13): return GOLD
        if sym_at(t, x, y, 4, 3): return (250, 250, 246)
        return [v + n(4) for v in c]
    tex(f'banner_{t}', banner)
tex('statue_stone', lambda x, y: [v + n(5) for v in ((190, 186, 178) if not (y in (0, 15) or x in (0, 15)) else (160, 156, 148))])
tex('banner_rod', lambda x, y: [v + n(5) for v in ((110, 72, 40) if y % 4 else (80, 52, 28))])

# ---- Poké Ball cushion
def cushion_top(x, y):
    d = math.hypot(x - 7.5, y - 7.5)
    if d < 2.2: return (250, 250, 246) if d < 1.4 else BLACK
    if abs(y - 7.5) < 1.1: return BLACK
    base = RED if y < 7.5 else WHITE
    return [v + n(4) for v in mul(base, 1.08 - d / 40)]
tex('cushion_top', cushion_top)
tex('cushion_side', lambda x, y: [v + n(4) for v in (RED if y < 6 else (BLACK if y < 8 else WHITE))])

# ---- trail marker
tex('marker_stone', lambda x, y: [v + n(7) for v in ((150, 146, 138) if (x + y * 3) % 7 else (128, 124, 118))])
tex('marker_cap', lambda x, y: (250, 250, 246) if (x - 7.5) ** 2 + (y - 7.5) ** 2 < 5 else [v + n(4) for v in (52, 160, 110)])

# ================================================================== models
def el(f, t, faces, rot=None, shade=True):
    e = {'from': f, 'to': t, 'faces': faces}
    if rot: e['rotation'] = rot
    if not shade: e['shade'] = False
    return e
def fc(tex, uv=None, cull=None):
    d = {'texture': tex}
    if uv: d['uv'] = uv
    if cull: d['cullface'] = cull
    return d
def box(f, t, side, top=None, bottom=None, sides=None):
    top = top or side; bottom = bottom or side
    s = sides or {}
    faces = {k: fc(s.get(k, side)) for k in ('north', 'south', 'east', 'west')}
    faces['up'] = fc(top); faces['down'] = fc(bottom)
    return el(f, t, faces)
def model(name, textures, elements=None, parent=None, cutout=False, extra=None):
    m = {}
    if parent: m['parent'] = parent
    if cutout: m['render_type'] = 'minecraft:cutout'
    m['textures'] = textures
    if elements: m['elements'] = elements
    if extra: m.update(extra)
    json.dump(m, open(f'{A}/models/block/{name}.json', 'w'), indent=1)
def T(name): return f'{NS}:block/{name}'
def item_model(name, parent=None):
    json.dump({'parent': parent or f'{NS}:block/{name}'}, open(f'{A}/models/item/{name}.json', 'w'), indent=1)
def item_flat(name, texture):
    json.dump({'parent': 'minecraft:item/generated', 'textures': {'layer0': texture}}, open(f'{A}/models/item/{name}.json', 'w'), indent=1)
def state_single(name, mdl=None):
    json.dump({'variants': {'': {'model': mdl or f'{NS}:block/{name}'}}}, open(f'{A}/blockstates/{name}.json', 'w'), indent=1)
def state_facing(name, mdl=None):
    m = mdl or f'{NS}:block/{name}'
    json.dump({'variants': {f'facing={d}': ({'model': m, 'y': r} if r else {'model': m}) for d, r in
                            (('north', 0), ('east', 90), ('south', 180), ('west', 270))}}, open(f'{A}/blockstates/{name}.json', 'w'), indent=1)
def state_six(name):
    m = f'{NS}:block/{name}'
    v = {'facing=up': {'model': m}, 'facing=down': {'model': m, 'x': 180}, 'facing=north': {'model': m, 'x': 90},
         'facing=south': {'model': m, 'x': 90, 'y': 180}, 'facing=east': {'model': m, 'x': 90, 'y': 90}, 'facing=west': {'model': m, 'x': 90, 'y': 270}}
    v = {k + ',waterlogged=' + w: val for k, val in v.items() for w in ('false', 'true')}
    json.dump({'variants': v}, open(f'{A}/blockstates/{name}.json', 'w'), indent=1)

ALL = []  # (id, English name)

# Poké Ball lamp
model('poke_lamp', {'red': T('poke_lamp_red'), 'white': T('poke_lamp_white'), 'band': T('poke_lamp_band'), 'button': T('poke_lamp_button'),
                    'neck': T('poke_lamp_neck'), 'particle': T('poke_lamp_red')}, [
    box([6, 0, 6], [10, 2, 10], '#neck'),
    box([4, 2, 4], [12, 3, 12], '#white'),
    box([3, 3, 3], [13, 7, 13], '#white'),
    box([2.8, 7, 2.8], [13.2, 8, 13.2], '#band'),
    box([3, 8, 3], [13, 12, 13], '#red'),
    box([4, 12, 4], [12, 13, 12], '#red'),
    box([6.5, 6, 2.3], [9.5, 9, 2.8], '#button'),
    box([6.5, 6, 13.2], [9.5, 9, 13.7], '#button'),
])
state_single('poke_lamp'); item_model('poke_lamp'); ALL.append(('poke_lamp', 'Poké Ball Lamp'))

for b in BERRIES:
    model(f'{b}_berry_crate', {'side': T('crate_side'), 'top': T(f'crate_{b}_top'), 'bottom': T('crate_bottom')}, parent='minecraft:block/cube_bottom_top')
    state_single(f'{b}_berry_crate'); item_model(f'{b}_berry_crate'); ALL.append((f'{b}_berry_crate', f'Crate of {b.capitalize()} Berries'))

model('apricorn_basket', {'w': T('basket_wicker'), 'a': T('basket_apricorns'), 'particle': T('basket_wicker')}, [
    box([2, 0, 2], [14, 7, 14], '#w', top='#a'),
    box([1.5, 6, 1.5], [14.5, 7.5, 14.5], '#w', top='#a'),
    box([7.5, 7.5, 2], [8.5, 13, 3], '#w'), box([7.5, 7.5, 13], [8.5, 13, 14], '#w'), box([7.5, 12, 2], [8.5, 13, 14], '#w'),
])
state_facing('apricorn_basket'); item_model('apricorn_basket'); ALL.append(('apricorn_basket', 'Apricorn Basket'))

model('poke_planter', {'red': T('poke_lamp_red'), 'white': T('poke_lamp_white'), 'band': T('poke_lamp_band'), 'soil': T('planter_soil'),
                       'fl': T('planter_flowers'), 'particle': T('poke_lamp_red')}, [
    box([3, 0, 3], [13, 4, 13], '#white'),
    box([2.8, 4, 2.8], [13.2, 5, 13.2], '#band'),
    box([3, 5, 3], [13, 8, 13], '#red', top='#soil'),
    el([2, 8, 8], [14, 18, 8], {'north': fc('#fl'), 'south': fc('#fl')}, rot={'origin': [8, 8, 8], 'axis': 'y', 'angle': 45, 'rescale': True}, shade=False),
    el([8, 8, 2], [8, 18, 14], {'east': fc('#fl'), 'west': fc('#fl')}, rot={'origin': [8, 8, 8], 'axis': 'y', 'angle': 45, 'rescale': True}, shade=False),
], cutout=True)
state_single('poke_planter'); item_model('poke_planter'); ALL.append(('poke_planter', 'Poké Ball Planter'))

for name, top, side, en in (('paw_paving', 'paw_paving_top', 'paw_paving_side', 'Paw Print Paving'), ('paw_paving_sand', 'paw_paving_sand_top', 'paw_paving_sand_side', 'Sandy Paw Print Paving')):
    model(name, {'side': T(side), 'top': T(top), 'bottom': T(side)}, parent='minecraft:block/cube_bottom_top')
    state_single(name); item_model(name); ALL.append((name, en))

model('incense_burner', {'b': T('incense_bronze'), 't': T('incense_top'), 'particle': T('incense_bronze')}, [
    box([3.5, 0, 3.5], [5, 1, 5], '#b'), box([11, 0, 3.5], [12.5, 1, 5], '#b'), box([3.5, 0, 11], [5, 1, 12.5], '#b'), box([11, 0, 11], [12.5, 1, 12.5], '#b'),
    box([3, 1, 3], [13, 3, 13], '#b'),
    box([4, 3, 4], [12, 7, 12], '#b', top='#t'),
    box([3.5, 6, 3.5], [12.5, 7, 12.5], '#b', top='#t'),
    box([2.5, 3, 7], [3, 6, 9], '#b'), box([13, 3, 7], [13.5, 6, 9], '#b'),
])
state_single('incense_burner'); item_model('incense_burner'); ALL.append(('incense_burner', 'Incense Burner'))

for name, en in (('helix_fossil_block', 'Helix Fossil Stone'), ('dome_fossil_block', 'Dome Fossil Stone'), ('old_amber_block', 'Old Amber')):
    model(name, {'all': T(name)}, parent='minecraft:block/cube_all')
    state_single(name); item_model(name); ALL.append((name, en))

# Pokémon Center tiles: block, slab, stairs
model('poke_tiles', {'all': T('poke_tiles')}, parent='minecraft:block/cube_all')
state_single('poke_tiles'); item_model('poke_tiles'); ALL.append(('poke_tiles', 'Pokémon Center Tiles'))
tx = {'bottom': T('poke_tiles'), 'top': T('poke_tiles'), 'side': T('poke_tiles')}
model('poke_tile_slab', tx, parent='minecraft:block/slab'); model('poke_tile_slab_top', tx, parent='minecraft:block/slab_top')
json.dump({'variants': {'type=bottom': {'model': T('poke_tile_slab')}, 'type=top': {'model': T('poke_tile_slab_top')}, 'type=double': {'model': T('poke_tiles')}}},
          open(f'{A}/blockstates/poke_tile_slab.json', 'w'), indent=1)
item_model('poke_tile_slab'); ALL.append(('poke_tile_slab', 'Pokémon Center Tile Slab'))
model('poke_tile_stairs', tx, parent='minecraft:block/stairs'); model('poke_tile_stairs_inner', tx, parent='minecraft:block/inner_stairs'); model('poke_tile_stairs_outer', tx, parent='minecraft:block/outer_stairs')
def stairs_state(name):
    v = {}
    base_y = {'east': 0, 'south': 90, 'west': 180, 'north': 270}
    for facing in ('east', 'south', 'west', 'north'):
        for half in ('bottom', 'top'):
            for shape in ('straight', 'inner_left', 'inner_right', 'outer_left', 'outer_right'):
                m = T(name) if shape == 'straight' else T(name + ('_inner' if 'inner' in shape else '_outer'))
                y = base_y[facing]
                if shape in ('inner_left', 'outer_left'): y = (y + 270) % 360
                x = 0
                if half == 'top':
                    x = 180
                    if shape in ('inner_left', 'outer_left'): y = (y + 90) % 360
                    elif shape in ('inner_right', 'outer_right'): y = (y + 90) % 360
                d = {'model': m}
                if x: d['x'] = x
                if y: d['y'] = y
                if x or y: d['uvlock'] = True
                for w in ('false', 'true'): v[f'facing={facing},half={half},shape={shape},waterlogged={w}'] = d
    json.dump({'variants': v}, open(f'{A}/blockstates/{name}.json', 'w'), indent=1)
stairs_state('poke_tile_stairs'); item_model('poke_tile_stairs'); ALL.append(('poke_tile_stairs', 'Pokémon Center Tile Stairs'))

balls = [box([x0, 12, z0], [x0 + 2, 14, z0 + 2], '#ball', top='#ball') for x0 in (2.5, 7, 11.5) for z0 in (5, 9)]
model('healing_counter', {'front': T('counter_front'), 'side': T('counter_side'), 'top': T('counter_top'), 'ball': T('counter_ball'), 'particle': T('counter_side')}, [
    box([0, 0, 2], [16, 12, 14], '#side', top='#top', sides={'north': '#front'}),
] + balls)
state_facing('healing_counter'); item_model('healing_counter'); ALL.append(('healing_counter', 'Healing Counter'))

for s in STONES:
    name = f'{s}_stone_crystal'
    model(name, {'cross': T(name), 'particle': T(name)}, parent='minecraft:block/cross', cutout=True)
    state_six(name); item_flat(name, T(name)); ALL.append((name, f'{s.capitalize()} Stone Crystal'))

for t in TYPES:
    model(f'{t}_type_statue', {'s': T('statue_stone'), 'e': T(f'statue_{t}'), 'particle': T('statue_stone')}, [
        box([2, 0, 2], [14, 3, 14], '#s'),
        el([4, 3, 4], [12, 12, 12], {k: fc('#e', [0, 0, 16, 16]) for k in ('north', 'south', 'east', 'west')} | {'up': fc('#s'), 'down': fc('#s')}),
        box([3, 12, 3], [13, 14, 13], '#s'),
        box([5, 14, 5], [11, 15, 11], '#s'),
    ])
    state_facing(f'{t}_type_statue'); item_model(f'{t}_type_statue'); ALL.append((f'{t}_type_statue', f'{t.capitalize()} Type Statue'))
    # a banner hanging on a wall: the cloth against the block behind it (the south side, facing north)
    model(f'{t}_type_banner', {'c': T(f'banner_{t}'), 'r': T('banner_rod'), 'particle': T(f'banner_{t}')}, [
        box([0, 14, 14], [16, 15.5, 15.5], '#r'),
        el([1, 0, 15], [15, 14, 15.6], {'north': fc('#c', [1, 1, 15, 16]), 'south': fc('#c', [1, 1, 15, 16]),
                                        'east': fc('#c', [0, 1, 1, 16]), 'west': fc('#c', [0, 1, 1, 16]), 'up': fc('#c', [1, 1, 15, 2])}),
    ], cutout=True)
    state_facing(f'{t}_type_banner'); item_flat(f'{t}_type_banner', T(f'banner_{t}')); ALL.append((f'{t}_type_banner', f'{t.capitalize()} Type Banner'))

model('ball_cushion', {'top': T('cushion_top'), 'side': T('cushion_side'), 'particle': T('cushion_side')}, [
    box([1, 0, 1], [15, 4, 15], '#side', top='#top', bottom='#side'),
    box([2, 4, 2], [14, 5, 14], '#side', top='#top'),
])
state_facing('ball_cushion'); item_model('ball_cushion'); ALL.append(('ball_cushion', 'Poké Ball Cushion'))

model('trail_marker', {'s': T('marker_stone'), 'c': T('marker_cap'), 'particle': T('marker_stone')}, [
    box([5, 0, 5], [11, 2, 11], '#s'),
    box([6, 2, 6], [10, 11, 10], '#s'),
    box([5.5, 11, 5.5], [10.5, 12.5, 10.5], '#s', top='#c'),
])
state_single('trail_marker'); item_model('trail_marker'); ALL.append(('trail_marker', 'Trail Marker'))

# ================================================================== loot tables
for bid, _ in ALL:
    if bid == 'poke_tile_slab':
        loot = {'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': f'{NS}:{bid}', 'functions': [
            {'function': 'minecraft:set_count', 'count': 2, 'conditions': [{'condition': 'minecraft:block_state_property', 'block': f'{NS}:{bid}', 'properties': {'type': 'double'}}]},
            {'function': 'minecraft:explosion_decay'}]}]}]}
    else:
        loot = {'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': f'{NS}:{bid}'}],
                                                    'conditions': [{'condition': 'minecraft:survives_explosion'}]}]}
    json.dump(loot, open(f'{D}/loot_table/blocks/{bid}.json', 'w'), indent=1)

# ================================================================== recipes (vanilla things and Cobblemon's berries, balls, apricorns and stones)
def shapeless(bid, items, count=1):
    json.dump({'type': 'minecraft:crafting_shapeless', 'category': 'building', 'ingredients': [{'item': i} for i in items],
               'result': {'id': f'{NS}:{bid}', 'count': count}}, open(f'{D}/recipe/{bid}.json', 'w'), indent=1)
def shaped(bid, pattern, key, count=1):
    json.dump({'type': 'minecraft:crafting_shaped', 'category': 'building', 'pattern': pattern, 'key': {k: {'item': v} for k, v in key.items()},
               'result': {'id': f'{NS}:{bid}', 'count': count}}, open(f'{D}/recipe/{bid}.json', 'w'), indent=1)
shaped('poke_lamp', [' B ', ' G ', ' I '], {'B': 'cobblemon:poke_ball', 'G': 'minecraft:glowstone', 'I': 'minecraft:iron_ingot'}, 2)
for b in BERRIES: shapeless(f'{b}_berry_crate', ['minecraft:barrel'] + [f'cobblemon:{b}_berry'] * 4)
shapeless('apricorn_basket', ['cobblemon:red_apricorn', 'cobblemon:yellow_apricorn', 'cobblemon:blue_apricorn', 'minecraft:bamboo', 'minecraft:bamboo'])
shapeless('poke_planter', ['cobblemon:poke_ball', 'minecraft:flower_pot', 'minecraft:dandelion'])
shapeless('paw_paving', ['minecraft:stone_bricks', 'minecraft:bone_meal'])
shapeless('paw_paving_sand', ['minecraft:smooth_sandstone', 'minecraft:bone_meal'])
shapeless('incense_burner', ['minecraft:copper_ingot', 'minecraft:copper_ingot', 'minecraft:campfire'])
shaped('helix_fossil_block', ['SSS', 'SBS', 'SSS'], {'S': 'minecraft:stone', 'B': 'minecraft:nautilus_shell'}, 8)
shaped('dome_fossil_block', ['SSS', 'SBS', 'SSS'], {'S': 'minecraft:stone', 'B': 'minecraft:turtle_scute'}, 8)
shaped('old_amber_block', ['HHH', 'HBH', 'HHH'], {'H': 'minecraft:honeycomb', 'B': 'minecraft:bone'}, 4)
shapeless('poke_tiles', ['minecraft:red_terracotta', 'minecraft:white_terracotta'], 2)
shaped('poke_tile_slab', ['TTT'], {'T': f'{NS}:poke_tiles'}, 6)
shaped('poke_tile_stairs', ['T  ', 'TT ', 'TTT'], {'T': f'{NS}:poke_tiles'}, 4)
shaped('healing_counter', ['BBB', 'QQQ'], {'B': 'cobblemon:poke_ball', 'Q': 'minecraft:quartz_block'})
for s in STONES: shapeless(f'{s}_stone_crystal', [f'cobblemon:{s}_stone', 'minecraft:amethyst_shard'], 2)
DYES = {'water': 'blue', 'grass': 'lime', 'fire': 'orange', 'electric': 'yellow', 'ice': 'light_blue', 'rock': 'brown', 'ground': 'brown',
        'dragon': 'purple', 'ghost': 'gray', 'poison': 'magenta', 'fairy': 'pink'}
for t, dye in DYES.items():
    shaped(f'{t}_type_statue', [' D ', ' S ', 'SSS'], {'D': f'minecraft:{dye}_dye', 'S': 'minecraft:stone_bricks'})
    shaped(f'{t}_type_banner', ['SSS', 'WDW', 'WWW'], {'S': 'minecraft:stick', 'W': 'minecraft:white_wool', 'D': f'minecraft:{dye}_dye'}, 2)
# (rock and ground both brown: ground's has a sand in it)
shaped('ground_type_statue', [' D ', 'ASA', 'SSS'], {'D': 'minecraft:brown_dye', 'S': 'minecraft:stone_bricks', 'A': 'minecraft:sand'})
shaped('ground_type_banner', ['SSS', 'WDW', 'WAW'], {'S': 'minecraft:stick', 'W': 'minecraft:white_wool', 'D': 'minecraft:brown_dye', 'A': 'minecraft:sand'}, 2)
shapeless('ball_cushion', ['minecraft:red_wool', 'minecraft:white_wool', 'minecraft:black_dye'])
shapeless('trail_marker', ['minecraft:cobblestone_wall', 'minecraft:green_dye'], 2)

# ================================================================== names
lang_path = f'{A}/lang/en_us.json'
lang = json.load(open(lang_path, encoding='utf-8'))
for bid, en in ALL: lang[f'block.{NS}.{bid}'] = en
json.dump(lang, open(lang_path, 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
print(len(ALL), 'blocks')
print(' '.join(b for b, _ in ALL))
