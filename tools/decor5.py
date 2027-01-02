# The routes' own decorations: a lamp post, a bench, a flower stand and a signpost. Textures, models, blockstates, item
# models, loot tables, recipes, names and mining tags. (Runs decor3.py and decor4.py first, through the import.)
import json, math, random, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import decor4 as d4
from decor3 import (tex, mul, mix, hexc, jit, box, disc, full_uv, fc, T, A, NS, RED, RED_D, RED_L, WHITE, WHITE_D, WHITE_L, INK, INK_L,
                    GOLD, GOLD_D, GOLD_L, WOOD, WOOD_D, WOOD_L, STONE, STONE_D, planks, dressed)
model = d4.model
R = '/home/claude/cobblemon_sanctuary/common/src/main/resources'
D = f'{R}/data/cobblemon_sanctuary'
random.seed(23)

# ================================================================== textures
# painted cast iron, a deep green with flutes down it
IR = hexc(0x2F5242); IR_L = hexc(0x4E7E66); IR_D = hexc(0x1C3328)
def iron(x, y):
    k = x % 4
    base = IR_L if k == 1 else (IR_D if k == 3 else IR)
    return jit(mix(base, mul(base, 0.8), y / 16), 2)
tex('m_lamp_iron', iron)
tex('m_lamp_iron_d', lambda x, y: jit(mix(IR, IR_D, 0.6), 2))
# a bench's slats: warm varnished wood, the grain along them, a darker edge
def slat(x, y):
    g = (math.sin(x * 0.7 + y * 2.1) + 1) * 0.5
    base = mix(hexc(0xC08A4E), hexc(0x9A6534), g * 0.6)
    if y % 4 == 3: base = mul(base, 0.78)
    if y % 4 == 0: base = mix(base, hexc(0xE0B078), 0.35)
    return jit(base, 3)
tex('m_bench_wood', slat)
tex('m_bench_wood_end', lambda x, y: jit(hexc(0x8A5A2E) if (abs(x - 7.5) + abs(y - 7.5)) % 4 < 1 else hexc(0xB07C44), 3))
tex('m_cast_iron', lambda x, y: jit(mix(hexc(0x3A3F44), hexc(0x24282C), y / 16) if (x + y) % 6 else hexc(0x50565C), 2))
# the Poké Ball on a bench's backrest and a stand's front: on a gold-rimmed plate (solid all over)
def ball_plate(x, y):
    if x in (0, 15) or y in (0, 15): return GOLD_D
    if x in (1, 14) or y in (1, 14): return GOLD if y < 8 else GOLD_D
    dx, dy = x - 7.5, y - 7.5
    r = math.hypot(dx, dy)
    if r > 5.8: return mix(hexc(0x3A3F44), hexc(0x2A2E32), y / 16)
    if r > 5.0: return INK
    if abs(dy) < 0.9: return INK if r > 1.9 else WHITE_L
    if r < 1.9: return INK if r > 1.1 else WHITE_L
    if dy < 0: return mix(hexc(0xFF8A7E), RED, min(1, math.hypot(dx + 2, dy + 2) / 4.5))
    return mix(WHITE_L, WHITE_D, min(1, math.hypot(dx - 1, dy - 1) / 5))
tex('m_ball_plate', ball_plate)
# a flower stand: planks painted cream, a red trim, soil with leaves
def stand_plank(x, y):
    if y % 5 == 4: return hexc(0xB8AC96)
    base = mix(hexc(0xF4ECDC), hexc(0xDCD0BA), y % 5 / 5)
    if (x * 7 + y * 3) % 23 == 0: base = mul(base, 0.92)
    return jit(base, 2)
tex('m_stand_plank', stand_plank)
tex('m_stand_trim', lambda x, y: jit(mix(RED_L, RED, y / 8) if y < 8 else mix(RED, RED_D, (y - 8) / 8), 2))
tex('m_stand_leg', lambda x, y: jit(mix(hexc(0x8A6038), hexc(0x5E3E20), y / 16), 3))
tex('m_stand_leaves', lambda x, y: jit(hexc(0x5AA044) if (x * 3 + y * 5) % 4 else hexc(0x78C05A), 6))
def flowers(head, centre, seed):
    rnd = random.Random(seed)
    heads = [(4, 3), (11, 2), (8, 6)]
    def f(x, y):
        for (hx, hy) in heads:
            dd = math.hypot(x - hx, y - hy)
            if dd < 0.8: return centre + (255,)
            if dd < 2.2: return (mix(head, WHITE_L, 0.35) if y < hy else head) + (255,)
        # stems down from each, a leaf or two
        for (hx, hy) in heads:
            if x == hx and y > hy + 1: return mix(hexc(0x5EA63E), hexc(0x3C7A28), y / 16) + (255,)
            if y == hy + 6 and 1 <= abs(x - hx) <= 2 and (x - hx) * (1 if hx < 8 else -1) > 0: return hexc(0x6CB84A) + (255,)
        return None
    return f
tex('m_flowers_red', flowers(hexc(0xE8402E), hexc(0xFFD040), 1))
tex('m_flowers_yellow', flowers(hexc(0xFFD23A), hexc(0xC07A10), 2))
tex('m_flowers_blue', flowers(hexc(0x6A80F0), hexc(0xFFF0A0), 3))
tex('m_flowers_pink', flowers(hexc(0xF28CC8), hexc(0xFFF6D0), 4))
# a signpost: a dark stained post, a Poké Ball band round its top, a little plate with a paw print
def post_wood(x, y):
    g = x % 5
    base = hexc(0x6A4626) if g in (0, 3) else hexc(0x7E5530)
    if (y * 3 + x) % 11 == 0: base = mul(base, 0.85)
    return jit(base, 3)
tex('m_sign_post', post_wood)
tex('m_sign_post_end', lambda x, y: jit(hexc(0x8E6238) if int(math.hypot(x - 7.5, y - 7.5)) % 2 else hexc(0x6E4826), 2))
def band(x, y):
    if y <= 6: return jit(mix(RED_L, RED, y / 6), 2)
    if y <= 8: return INK
    return jit(mix(WHITE_L, WHITE_D, (y - 9) / 7), 2)
tex('m_sign_band', band)
PAWP = ["................", "................", "................", "....##....##....", "....##....##....", ".##..........##.", ".##...####...##.",
        ".....######.....", "....########....", "....########....", ".....##..##.....", "................", "................", "................",
        "................", "................"]
def plate(x, y):
    if x in (0, 15) or y in (0, 15): return WOOD_D
    if x in (1, 14) or y in (1, 14): return mul(hexc(0xE8DCC0), 0.85)
    if PAWP[y][x] == '#': return hexc(0x6A4626)
    return jit(hexc(0xF2E8D0), 2)
tex('m_sign_plate', plate)

# ================================================================== models
# ---- lamp post: a flared foot, a fluted shaft, a gold collar and a cap (the lamp sits on it); and a plain length of post
foot = disc(0, 0.8, 3.5, '#dark', '#dark', '#dark') + disc(0.8, 1.8, 2.7, '#iron', '#dark', '#dark') + disc(1.8, 3.0, 2.0, '#iron', '#dark', '#dark')
def shaft(y0, y1): return disc(y0, y1, 1.55, '#iron', '#dark', '#dark')
top = disc(14.2, 14.9, 1.95, '#gold', '#gold', '#gold') + disc(14.9, 16, 1.75, '#dark', '#dark', '#dark')
tx = {'iron': T('m_lamp_iron'), 'dark': T('m_lamp_iron_d'), 'gold': T('m_gold4'), 'particle': T('m_lamp_iron')}
model('lamp_post_base', tx, foot + shaft(3, 14.2) + disc(4.6, 5.3, 1.9, '#gold', '#gold', '#gold') + top)
model('lamp_post', tx, shaft(0, 14.2) + top)

# ---- route bench, facing north (the back to the south): slats, a backrest with a Poké Ball, cast-iron ends where
# the row ends, a thin leg where it joins the next
def bench(part):
    els = []
    for (z0, z1) in ((2.0, 4.9), (5.3, 8.2), (8.6, 11.3)):
        els.append(box([0, 7, z0], [16, 8.3, z1], '#wood', '#wood', '#wood'))
    for (y0, y1) in ((9.6, 11.4), (12.0, 13.8)):
        els.append(box([0, y0, 11.6], [16, y1, 12.6], '#wood', '#wood', '#wood'))
    e = box([6.3, 10.0, 11.25], [9.7, 13.4, 11.6], '#iron', '#iron', '#iron')
    e['faces']['north'] = fc('#plate', [0, 0, 16, 16])
    els.append(e)
    def end(x0, x1):
        return [box([x0, 0, 2.2], [x1, 7, 3.6], '#iron', '#iron', '#iron'), box([x0, 0, 12.0], [x1, 14.6, 13.4], '#iron', '#iron', '#iron'),
                box([x0, 5.8, 3.6], [x1, 7, 12.0], '#iron', '#iron', '#iron'), box([x0, 7, 2.2], [x1, 10.2, 3.6], '#iron', '#iron', '#iron'),
                box([x0 - 0.2, 10.2, 2.0], [x1 + 0.2, 11.2, 12.2], '#iron', '#iron', '#iron'),
                box([x0 - 0.3, 0, 1.8], [x1 + 0.3, 0.6, 4.0], '#iron', '#iron', '#iron'), box([x0 - 0.3, 0, 11.6], [x1 + 0.3, 0.6, 13.8], '#iron', '#iron', '#iron')]
    if part in ('single', 'left'): els += end(0.6, 2.2)
    if part in ('single', 'right'): els += end(13.8, 15.4)
    if part in ('left', 'middle'):
        els += [box([14.9, 0, 2.4], [16, 7, 3.6], '#iron', '#iron', '#iron'), box([14.9, 0, 12.0], [16, 13.8, 13.2], '#iron', '#iron', '#iron'),
                box([14.9, 5.8, 3.6], [16, 7, 12.0], '#iron', '#iron', '#iron')]
    model(f'route_bench_{part}', {'wood': T('m_bench_wood'), 'iron': T('m_cast_iron'), 'plate': T('m_ball_plate'), 'particle': T('m_bench_wood')}, els)
for part in ('single', 'left', 'middle', 'right'): bench(part)

# ---- flower stand, its front to the north: a cream trough on legs with a red rim, a Poké Ball plate on the front,
# leaves and flowers filling it
els = []
for (x0, x1) in ((1.6, 3.0), (13.0, 14.4)):
    for (z0, z1) in ((3.6, 5.0), (11.0, 12.4)):
        els.append(box([x0, 0, z0], [x1, 3.2, z1], '#leg', '#leg', '#leg'))
els.append(box([1, 3, 3], [15, 8.6, 13], '#plank', '#soil', '#plank'))
for (f, t) in (([0.6, 8.6, 2.6], [15.4, 9.6, 3.6]), ([0.6, 8.6, 12.4], [15.4, 9.6, 13.4]), ([0.6, 8.6, 3.6], [1.6, 9.6, 12.4]), ([14.4, 8.6, 3.6], [15.4, 9.6, 12.4]),
               ([0.6, 2.6, 2.6], [15.4, 3.4, 13.4])):
    els.append(box(f, t, '#trim', '#trim', '#trim'))
e = box([6.0, 4.0, 2.65], [10.0, 8.0, 3.0], '#trim', '#trim', '#trim')
e['faces']['north'] = fc('#plate', [0, 0, 16, 16])
els.append(e)
els.append(box([1.8, 8.6, 3.8], [14.2, 9.7, 12.2], '#leaves', '#leaves', '#leaves'))
for i, (x, z, k) in enumerate(((3.6, 6.4, 'red'), (6.4, 9.4, 'yellow'), (9.4, 6.6, 'blue'), (12.3, 9.2, 'pink'), (8.0, 5.2, 'red'), (4.6, 10.2, 'blue'), (11.6, 5.4, 'yellow'))):
    h = 5.2 if i < 4 else 4.2
    for (axis_x) in (True, False):
        if axis_x: p = box([x - 2.2, 9.2, z], [x + 2.2, 9.2 + h, z], f'#{k}', faces=('north', 'south'))
        else: p = box([x, 9.2, z - 2.2], [x, 9.2 + h, z + 2.2], f'#{k}', faces=('east', 'west'))
        for q in p['faces'].values(): q['uv'] = [0, 0, 16, 16]
        p['rotation'] = {'origin': [x, 9.2, z], 'axis': 'y', 'angle': 45}
        p['shade'] = False
        els.append(p)
model('flower_stand', {'leg': T('m_stand_leg'), 'plank': T('m_stand_plank'), 'soil': T('m_soil'), 'trim': T('m_stand_trim'), 'plate': T('m_ball_plate'),
                       'leaves': T('m_stand_leaves'), 'red': T('m_flowers_red'), 'yellow': T('m_flowers_yellow'), 'blue': T('m_flowers_blue'),
                       'pink': T('m_flowers_pink'), 'particle': T('m_stand_plank')}, els, render='cutout')

# ---- route signpost: a stone footing, a stained post with a Poké Ball band round its top and a paw-print plate; the
# route's sign stands on it
els = [box([3.5, 0, 3.5], [12.5, 2, 12.5], '#stone', '#stone', '#stone'), box([4.5, 2, 4.5], [11.5, 2.8, 11.5], '#stone', '#stone', '#stone'),
       box([5.5, 2.8, 5.5], [10.5, 16, 10.5], '#post', '#end', '#end'), box([5.25, 11.0, 5.25], [10.75, 13.6, 10.75], '#band', '#red', '#red')]
for e in els[-1:]:
    for k in ('north', 'south', 'east', 'west'): e['faces'][k]['uv'] = [0, 3, 16, 13]
for (z0, z1, face) in ((5.2, 5.5, 'north'), (10.5, 10.8, 'south')):
    e = box([6.2, 5.0, z0], [9.8, 8.6, z1], '#post', '#post', '#post')
    e['faces'][face] = fc('#plate', [0, 0, 16, 16])
    els.append(e)
model('route_signpost', {'stone': T('m_stone'), 'post': T('m_sign_post'), 'end': T('m_sign_post_end'), 'band': T('m_sign_band'), 'red': T('m_stand_trim'),
                         'plate': T('m_sign_plate'), 'particle': T('m_sign_post')}, els)

# ================================================================== blockstates, items, loot, recipes, names, tags
def bs(name, variants): json.dump({'variants': variants}, open(f'{A}/blockstates/{name}.json', 'w'), indent=1)
ROT = {'north': 0, 'east': 90, 'south': 180, 'west': 270}
def m(n, y=0):
    v = {'model': f'{NS}:block/{n}'}
    if y: v['y'] = y
    return v
bs('lamp_post', {'base=true': m('lamp_post_base'), 'base=false': m('lamp_post')})
bs('route_bench', {f'facing={f},part={p}': m(f'route_bench_{p}', y) for f, y in ROT.items() for p in ('single', 'left', 'middle', 'right')})
bs('flower_stand', {f'facing={f}': m('flower_stand', y) for f, y in ROT.items()})
bs('route_signpost', {'': m('route_signpost')})
ITEMS = {'lamp_post': 'lamp_post_base', 'route_bench': 'route_bench_single', 'flower_stand': 'flower_stand', 'route_signpost': 'route_signpost'}
for item, mdl in ITEMS.items():
    json.dump({'parent': f'{NS}:block/{mdl}'}, open(f'{A}/models/item/{item}.json', 'w'), indent=1)
    json.dump({'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': f'{NS}:{item}'}],
                                                    'conditions': [{'condition': 'minecraft:survives_explosion'}]}]},
              open(f'{D}/loot_table/blocks/{item}.json', 'w'), indent=1)
def shaped(bid, pattern, key, count):
    json.dump({'type': 'minecraft:crafting_shaped', 'category': 'decorations', 'pattern': pattern, 'key': key, 'result': {'id': f'{NS}:{bid}', 'count': count}},
              open(f'{D}/recipe/{bid}.json', 'w'), indent=1)
shaped('lamp_post', ['N', 'I', 'I'], {'N': {'item': 'minecraft:iron_nugget'}, 'I': {'item': 'minecraft:iron_ingot'}}, 4)
shaped('route_bench', ['SSS', 'I I'], {'S': {'tag': 'minecraft:wooden_slabs'}, 'I': {'item': 'minecraft:iron_nugget'}}, 2)
shaped('flower_stand', ['FFF', 'PPP'], {'F': {'tag': 'minecraft:small_flowers'}, 'P': {'tag': 'minecraft:planks'}}, 1)
shaped('route_signpost', ['R', 'L', 'C'], {'R': {'item': 'minecraft:red_dye'}, 'L': {'tag': 'minecraft:logs'}, 'C': {'item': 'minecraft:cobblestone'}}, 2)
lang_path = f'{A}/lang/en_us.json'
lang = json.load(open(lang_path, encoding='utf-8'))
lang.update({f'block.{NS}.lamp_post': 'Lamp Post', f'block.{NS}.route_bench': 'Route Bench', f'block.{NS}.flower_stand': 'Flower Stand',
             f'block.{NS}.route_signpost': 'Route Signpost'})
json.dump(lang, open(lang_path, 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
for tool, ids in (('pickaxe', ['lamp_post']), ('axe', ['route_bench', 'flower_stand', 'route_signpost'])):
    tag = f'{R}/data/minecraft/tags/block/mineable/{tool}.json'
    t = json.load(open(tag))
    for i in ids:
        if f'{NS}:{i}' not in t['values']: t['values'].append(f'{NS}:{i}')
    json.dump(t, open(tag, 'w'), indent=1)
print('path decorations done')
