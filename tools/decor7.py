# The routes' decorations in each habitat's own look: timber, driftwood, sandstone, ice, basalt, steel, dark wood and
# cherry (the town keeps its own). Textures for each look, the models in each look and the blockstates with their
# "style". (Runs decor3..6 first, through the import.)
import json, math, random, os, sys, copy
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import decor6 as d6
from decor3 import tex, mul, mix, hexc, jit, box, disc, fc, T, A, NS, WHITE, WHITE_L, INK, GOLD, GOLD_D
model = d6.d5.d4.model
random.seed(41)

P = {
    'timber':    dict(wood=0x7A5232, wood_d=0x553720, metal=0x4A4A4E, stone=0x8E9084, accent=0x5FA84A, face=0xD2AC70, post='wood'),
    'driftwood': dict(wood=0xB8AC94, wood_d=0x857A64, metal=0x5E9C8C, stone=0xD6C89A, accent=0x3E82C8, face=0xECE2CA, post='wood'),
    'stone':     dict(wood=0x5A3C22, wood_d=0x3E2816, metal=0x9A6A38, stone=0xC4A878, accent=0xB8683A, face=0xE8D6A8, post='stone'),
    'ice':       dict(wood=0x4E3828, wood_d=0x35261A, metal=0xB0BCC8, stone=0xA8D0EC, accent=0x5CB8F0, face=0xEEF8FC, post='metal'),
    'basalt':    dict(wood=0x3A2C26, wood_d=0x261C18, metal=0x2E2A2E, stone=0x4E4A4C, accent=0xE8742A, face=0xDCC098, post='stone'),
    'iron':      dict(wood=0x4A4440, wood_d=0x2E2A28, metal=0x7A8088, stone=0x8C8C8A, accent=0xF0C828, face=0xDCDEE0, post='metal'),
    'ghost':     dict(wood=0x3A2E2C, wood_d=0x221A18, metal=0x2A2A30, stone=0x4C4C54, accent=0x8A62C8, face=0xBEB6CA, post='wood'),
    'cherry':    dict(wood=0xC8857A, wood_d=0x94564E, metal=0xD8B04A, stone=0xE8E4DC, accent=0xF090C0, face=0xFAEAEA, post='wood'),
}
STYLES = ['town'] + list(P)

# ================================================================== textures for each look
for s, p in P.items():
    wood, wd, metal, stone, acc, face = (hexc(p[k]) for k in ('wood', 'wood_d', 'metal', 'stone', 'accent', 'face'))
    def grain(x, y, wood=wood, wd=wd):
        g = (math.sin(x * 0.7 + y * 2.1) + 1) * 0.5
        c = mix(mix(wood, WHITE_L, 0.12), wood, g)
        if y % 4 == 3: c = mix(c, wd, 0.7)
        return jit(c, 3)
    tex(f'm_{s}_wood', grain)
    tex(f'm_{s}_wood_end', lambda x, y, wood=wood, wd=wd: jit(wd if int(math.hypot(x - 7.5, y - 7.5)) % 3 == 0 else wood, 3))
    def fluted(x, y, metal=metal):
        k = x % 4
        c = mix(metal, WHITE_L, 0.25) if k == 1 else (mul(metal, 0.7) if k == 3 else metal)
        return jit(mix(c, mul(c, 0.82), y / 16), 2)
    tex(f'm_{s}_metal', fluted)
    tex(f'm_{s}_metal_d', lambda x, y, metal=metal: jit(mul(metal, 0.72) if (x + y) % 6 else mul(metal, 0.9), 2))
    def dressed(x, y, stone=stone):
        if x in (0, 15) or y in (0, 15): return mul(stone, 0.82)
        k = (x * 5 + y * 3) % 7
        return jit(mul(stone, 1.06 if k == 0 else (0.94 if (x + y * 7) % 9 == 0 else 1.0)), 4)
    tex(f'm_{s}_stone', dressed)
    def band(x, y, acc=acc, s=s):
        if s == 'iron' and (x + y) % 6 < 3: return hexc(0x2A2A2A)          # hazard stripes
        c = mix(mix(acc, WHITE_L, 0.35), acc, y / 6) if y < 8 else mix(acc, mul(acc, 0.65), (y - 8) / 8)
        return jit(c, 2)
    tex(f'm_{s}_accent', band)
    def board(x, y, face=face, wd=wd):
        if x in (0, 15) or y in (0, 15): return wd
        if x in (1, 14) or y in (1, 14): return mix(wd, face, 0.35)
        return jit(mix(face, mul(face, 0.9), 0.5 if y % 5 == 4 else 0.0), 2)
    tex(f'm_{s}_face', board)
    def arrow(x, y, face=face, wd=wd, acc=acc):
        if y in (0, 15) or x in (0, 15): return wd
        if y in (1, 14) or x in (1, 14): return mix(wd, face, 0.35)
        shaft = 6 <= y <= 9 and 2 <= x <= 8
        head = 8 <= x <= 13 and abs(y - 7.5) <= (13.5 - x) * 0.95
        if shaft or head: return WHITE_L if y < 8 else WHITE
        near = any(((6 <= y + b_ <= 9 and 2 <= x + a_ <= 8) or (8 <= x + a_ <= 13 and abs(y + b_ - 7.5) <= (13.5 - x - a_) * 0.95)) for a_, b_ in ((1, 0), (-1, 0), (0, 1), (0, -1)))
        if near: return mul(wd, 0.8)
        return jit(face, 2)
    tex(f'm_{s}_arrow', arrow)
    def stone_face(x, y, stone=stone, acc=acc):
        if (x in (1, 14) and 1 <= y <= 14) or (y in (1, 14) and 1 <= x <= 14): return mul(stone, 0.72)
        if (x in (2, 15) and 2 <= y <= 15) or (y in (2, 15) and 2 <= x <= 15): return mix(stone, WHITE_L, 0.22)
        if y == 4 and 3 <= x <= 12: return mix(acc, stone, 0.3)
        return dressed(x, min(y, 12))
    tex(f'm_{s}_stone_face', stone_face)

# ================================================================== the models in each look
def load(n): return json.load(open(f'{A}/models/block/{n}.json'))
def save(n, m): json.dump(m, open(f'{A}/models/block/{n}.json', 'w'), indent=1)
def restyle(base, s, swap):
    m = copy.deepcopy(load(base))
    for k, v in swap.items():
        if k in m['textures']: m['textures'][k] = T(v)
    if 'particle' in swap: m['textures']['particle'] = T(swap['particle'])
    save(f'{base}_{s}', m)
for s, p in P.items():
    post = {'wood': f'm_{s}_wood', 'stone': f'm_{s}_stone', 'metal': f'm_{s}_metal'}[p['post']]
    post_d = {'wood': f'm_{s}_wood_end', 'stone': f'm_{s}_stone', 'metal': f'm_{s}_metal_d'}[p['post']]
    for n in ('lamp_post_base', 'lamp_post'):
        restyle(n, s, {'iron': post, 'dark': post_d, 'gold': f'm_{s}_accent', 'particle': post})
    for part in ('single', 'left', 'middle', 'right'):
        restyle(f'route_bench_{part}', s, {'wood': f'm_{s}_wood', 'iron': f'm_{s}_metal_d', 'particle': f'm_{s}_wood'})
    planter = f'm_{s}_stone' if p['post'] == 'stone' else (f'm_{s}_metal' if s == 'iron' else f'm_{s}_face')
    restyle('flower_stand', s, {'leg': f'm_{s}_wood', 'plank': planter, 'trim': f'm_{s}_accent', 'particle': planter})
    restyle('route_signpost', s, {'stone': f'm_{s}_stone', 'post': f'm_{s}_wood', 'end': f'm_{s}_wood_end', 'band': f'm_{s}_accent', 'red': f'm_{s}_accent',
                                  'particle': f'm_{s}_wood'})
    restyle('route_sign', s, {'wood': f'm_{s}_wood', 'face': f'm_{s}_face', 'header': f'm_{s}_accent', 'particle': f'm_{s}_face'})
    restyle('route_stone', s, {'stone': f'm_{s}_stone', 'face': f'm_{s}_stone_face', 'particle': f'm_{s}_stone'})
    restyle('direction_board', s, {'wood': f'm_{s}_wood', 'face': f'm_{s}_face', 'iron': f'm_{s}_metal_d', 'particle': f'm_{s}_face'})
    # a trail marker of the habitat's stone, a small cap of its colour (no Poké Ball out here), a framed arrow board
    els = [box([4, 0, 4], [12, 1.5, 12], '#stone', '#stone', '#stone'), box([5.2, 1.5, 5.2], [10.8, 2.3, 10.8], '#stone', '#stone', '#stone'),
           box([6, 2.3, 6], [10, 11.6, 10], '#stone', '#stone', '#stone'), box([5.5, 11.6, 5.5], [10.5, 12.4, 10.5], '#wood', '#wood', '#wood'),
           box([6.0, 12.4, 6.0], [10.0, 13.4, 10.0], '#accent', '#accent', '#accent'), box([6.8, 13.4, 6.8], [9.2, 14.3, 9.2], '#accent', '#accent', '#accent'),
           box([7.5, 14.3, 7.5], [8.5, 15.0, 8.5], '#accent', '#accent', '#accent')]
    bd = box([10, 6.6, 7.3], [15.4, 10.4, 8.7], '#wood', '#wood', '#wood')
    bd['faces']['south'] = fc('#arrow', [0, 0, 16, 16]); bd['faces']['north'] = fc('#arrow', [16, 0, 0, 16])
    els += [bd, box([15.4, 7.3, 7.3], [16, 9.7, 8.7], '#wood', '#wood', '#wood')]
    model(f'trail_marker_{s}', {'stone': T(f'm_{s}_stone'), 'wood': T(f'm_{s}_wood'), 'accent': T(f'm_{s}_accent'), 'arrow': T(f'm_{s}_arrow'),
                                'particle': T(f'm_{s}_stone')}, els)

# ================================================================== blockstates with the style
ROT = {'north': 0, 'east': 90, 'south': 180, 'west': 270}
def mname(base, s): return f'{NS}:block/{base}' if s == 'town' else f'{NS}:block/{base}_{s}'
def v(base, s, y=0):
    d = {'model': mname(base, s)}
    if y: d['y'] = y
    return d
def bs(name, variants): json.dump({'variants': variants}, open(f'{A}/blockstates/{name}.json', 'w'), indent=1)
bs('lamp_post', {f'base={b},style={s}': v('lamp_post_base' if b == 'true' else 'lamp_post', s) for b in ('true', 'false') for s in STYLES})
bs('route_bench', {f'facing={f},part={pt},style={s}': v(f'route_bench_{pt}', s, y) for f, y in ROT.items() for pt in ('single', 'left', 'middle', 'right') for s in STYLES})
bs('flower_stand', {f'facing={f},style={s}': v('flower_stand', s, y) for f, y in ROT.items() for s in STYLES})
bs('route_signpost', {f'style={s}': v('route_signpost', s) for s in STYLES})
bs('trail_marker', {f'style={s}': v('trail_marker', s) for s in STYLES})
for n in ('route_sign', 'route_stone', 'direction_board'): bs(n, {f'facing={f},style={s}': v(n, s, y) for f, y in ROT.items() for s in STYLES})
print('habitat looks done')
