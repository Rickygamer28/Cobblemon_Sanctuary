# A preview renderer for block models: every face of every element (rotations too), textured, lit and depth-sorted,
# seen from above the south-east corner as in an inventory. For checking the decorations' looks.
import json, os, math, sys
from PIL import Image, ImageDraw, ImageFont

A = '/home/claude/cobblemon_sanctuary/common/src/main/resources/assets/cobblemon_sanctuary'
VAN = {
    'cube_all': {'parent': 'minecraft:block/cube', 'textures': {'particle': '#all', 'down': '#all', 'up': '#all', 'north': '#all', 'south': '#all', 'east': '#all', 'west': '#all'}},
    'cube_bottom_top': {'parent': 'minecraft:block/cube', 'textures': {'down': '#bottom', 'up': '#top', 'north': '#side', 'south': '#side', 'east': '#side', 'west': '#side'}},
    'cube': {'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': {f: {'texture': '#' + f} for f in ('down', 'up', 'north', 'south', 'east', 'west')}}]},
    'slab': {'elements': [{'from': [0, 0, 0], 'to': [16, 8, 16], 'faces': {'down': {'texture': '#bottom'}, 'up': {'texture': '#top'}, **{k: {'texture': '#side'} for k in ('north', 'south', 'east', 'west')}}}]},
    'stairs': {'elements': [{'from': [0, 0, 0], 'to': [16, 8, 16], 'faces': {'down': {'texture': '#bottom'}, 'up': {'texture': '#top'}, **{k: {'texture': '#side'} for k in ('north', 'south', 'east', 'west')}}},
                            {'from': [8, 8, 0], 'to': [16, 16, 16], 'faces': {'up': {'texture': '#top'}, **{k: {'texture': '#side'} for k in ('north', 'south', 'east', 'west')}}}]},
    'cross': {'elements': [{'from': [0.8, 0, 8], 'to': [15.2, 16, 8], 'rotation': {'origin': [8, 8, 8], 'axis': 'y', 'angle': 45, 'rescale': True}, 'shade': False, 'faces': {'north': {'texture': '#cross'}, 'south': {'texture': '#cross'}}},
                           {'from': [8, 0, 0.8], 'to': [8, 16, 15.2], 'rotation': {'origin': [8, 8, 8], 'axis': 'y', 'angle': 45, 'rescale': True}, 'shade': False, 'faces': {'west': {'texture': '#cross'}, 'east': {'texture': '#cross'}}}]},
}

def load(ref):
    ns, p = ref.split(':') if ':' in ref else ('minecraft', ref)
    if ns == 'minecraft': return json.loads(json.dumps(VAN.get(p.split('/')[-1], {})))
    return json.load(open(f'{A}/models/{p}.json'))

def resolve(ref):
    m = load(ref)
    tex = dict(m.get('textures', {}))
    els = m.get('elements')
    if 'parent' in m:
        ptex, pels = resolve(m['parent'])
        ptex.update(tex); tex = ptex
        if els is None: els = pels
    return tex, els

_cache = {}
def texture(tex, key):
    n = 0
    while key.startswith('#') and n < 10: key = tex.get(key[1:], 'missing'); n += 1
    if ':' not in key: return None
    ns, p = key.split(':')
    f = f'{A}/textures/{p}.png' if ns == 'cobblemon_sanctuary' else None
    if not f or not os.path.exists(f): return None
    if f not in _cache: _cache[f] = Image.open(f).convert('RGBA')
    return _cache[f]

def rot_point(p, rot):
    if not rot: return p
    o = rot['origin']; a = math.radians(rot['angle'])
    x, y, z = p[0] - o[0], p[1] - o[1], p[2] - o[2]
    c, s = math.cos(a), math.sin(a)
    ax = rot['axis']
    if ax == 'y': x, z = x * c + z * s, -x * s + z * c
    elif ax == 'x': y, z = y * c - z * s, y * s + z * c
    else: x, y = x * c - y * s, x * s + y * c
    if rot.get('rescale'):
        k = 1 / math.cos(a) if abs(math.cos(a)) > 1e-6 else 1
        if ax == 'y': x, z = x * k, z * k
        elif ax == 'x': y, z = y * k, z * k
        else: x, y = x * k, y * k
    return (x + o[0], y + o[1], z + o[2])

FACE = {  # corners (top-left, top-right, bottom-right, bottom-left as the texture is laid on the face), normal
    'up': (lambda a, b: [(a[0], b[1], a[2]), (b[0], b[1], a[2]), (b[0], b[1], b[2]), (a[0], b[1], b[2])], (0, 1, 0)),
    'down': (lambda a, b: [(a[0], a[1], b[2]), (b[0], a[1], b[2]), (b[0], a[1], a[2]), (a[0], a[1], a[2])], (0, -1, 0)),
    'north': (lambda a, b: [(b[0], b[1], a[2]), (a[0], b[1], a[2]), (a[0], a[1], a[2]), (b[0], a[1], a[2])], (0, 0, -1)),
    'south': (lambda a, b: [(a[0], b[1], b[2]), (b[0], b[1], b[2]), (b[0], a[1], b[2]), (a[0], a[1], b[2])], (0, 0, 1)),
    'west': (lambda a, b: [(a[0], b[1], a[2]), (a[0], b[1], b[2]), (a[0], a[1], b[2]), (a[0], a[1], a[2])], (-1, 0, 0)),
    'east': (lambda a, b: [(b[0], b[1], b[2]), (b[0], b[1], a[2]), (b[0], a[1], a[2]), (b[0], a[1], b[2])], (1, 0, 0)),
}
DEFAULT_UV = {
    'up': lambda a, b: [a[0], a[2], b[0], b[2]], 'down': lambda a, b: [a[0], 16 - b[2], b[0], 16 - a[2]],
    'north': lambda a, b: [16 - b[0], 16 - b[1], 16 - a[0], 16 - a[1]], 'south': lambda a, b: [a[0], 16 - b[1], b[0], 16 - a[1]],
    'west': lambda a, b: [a[2], 16 - b[1], b[2], 16 - a[1]], 'east': lambda a, b: [16 - b[2], 16 - b[1], 16 - a[2], 16 - a[1]],
}
VIEW = (0.62, 0.55, 0.56)  # towards the camera
LIGHT = (0.35, 1.0, 0.6)

def norm(v):
    l = math.sqrt(sum(c * c for c in v)) or 1
    return tuple(c / l for c in v)

import numpy as np

def _stone():
    # (the game's stone isn't ours to copy: a stand-in grey for the preview only)
    import random as _r
    _r.seed(3)
    im = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            k = 125 + _r.randint(-14, 14)
            im.putpixel((x, y), (k, k, k, 255))
    return im

def texture2(tex, key):
    n = 0
    while key.startswith('#') and n < 10: key = tex.get(key[1:], 'missing'); n += 1
    if key == 'minecraft:block/stone':
        if key not in _cache: _cache[key] = _stone()
        return _cache[key]
    return texture(tex, key)

def render(ref, size=256, scale=None, yaw=0):
    tex, els = resolve(ref)
    see = 'translucent' in str(load(ref).get('render_type', ''))   # (else, as the game: see-through bits cut out, the rest solid)
    S = scale or size / 30.0
    ox, oy = size / 2, size * 0.58
    colour = np.zeros((size, size, 4), dtype=np.uint8)
    zbuf = np.full((size, size), -1e9)
    def proj(p):
        x, y, z = p[0] - 8, p[1] - 8, p[2] - 8
        return (ox + (x - z) * S * 0.866, oy + (x + z) * S * 0.5 - y * S, x * VIEW[0] + y * VIEW[1] + z * VIEW[2])
    def tri(a, b, c, col):
        minx = max(0, int(math.floor(min(a[0], b[0], c[0])))); maxx = min(size - 1, int(math.ceil(max(a[0], b[0], c[0]))))
        miny = max(0, int(math.floor(min(a[1], b[1], c[1])))); maxy = min(size - 1, int(math.ceil(max(a[1], b[1], c[1]))))
        if minx > maxx or miny > maxy: return
        den = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
        if abs(den) < 1e-9: return
        xs, ys = np.meshgrid(np.arange(minx, maxx + 1) + 0.5, np.arange(miny, maxy + 1) + 0.5)
        w1 = ((b[1] - c[1]) * (xs - c[0]) + (c[0] - b[0]) * (ys - c[1])) / den
        w2 = ((c[1] - a[1]) * (xs - c[0]) + (a[0] - c[0]) * (ys - c[1])) / den
        w3 = 1 - w1 - w2
        inside = (w1 >= -0.02) & (w2 >= -0.02) & (w3 >= -0.02)
        if not inside.any(): return
        z = w1 * a[2] + w2 * b[2] + w3 * c[2]
        zb = zbuf[miny:maxy + 1, minx:maxx + 1]
        upd = inside & (z >= zb - 1e-6)
        cb = colour[miny:maxy + 1, minx:maxx + 1]
        if col[3] < 250:
            # see-through (amber, glass): blended over what's there, the depth kept
            a = col[3] / 255.0
            cb[upd, :3] = (cb[upd, :3] * (1 - a) + col[:3] * a).astype(np.uint8)
            cb[upd, 3] = np.maximum(cb[upd, 3], col[3])
            return
        zb[upd] = z[upd]
        cb[upd] = col
    L = norm(LIGHT)
    for e in els or []:
        a, b = e['from'], e['to']
        rot = e.get('rotation')
        for fname, fd in e['faces'].items():
            corners, nrm = FACE[fname]
            q = [rot_point(c, rot) for c in corners(a, b)]
            if rot:
                r2 = dict(rot); r2['origin'] = [0, 0, 0]; r2['rescale'] = False
                n = norm(rot_point(nrm, r2))
            else: n = nrm
            t = texture2(tex, fd['texture'])
            if t is None: continue
            facing = sum(n[i] * VIEW[i] for i in range(3))
            flat = abs(a[0] - b[0]) < 0.01 or abs(a[1] - b[1]) < 0.01 or abs(a[2] - b[2]) < 0.01
            if facing <= 0 and not flat: continue
            uv = fd.get('uv') or DEFAULT_UV[fname](a, b)
            if e.get('shade') is False: light = 1.0
            else: light = max(0.45, min(1.0, 0.5 + 0.5 * (n[0] * 0.35 + n[1] * 1.0 + n[2] * 0.6) / 1.2 + 0.18))
            u0, v0, u1, v1 = uv
            tw, th = t.size
            sx, sy = tw / 16.0, th / 16.0
            nu = min(32, max(1, int(round(abs(u1 - u0) * sx)))); nv = min(32, max(1, int(round(abs(v1 - v0) * sy))))
            P = [proj(p) for p in q]
            frot = fd.get('rotation', 0)
            def at(uu, vv):
                top = [P[0][k] + (P[1][k] - P[0][k]) * uu for k in range(3)]
                bot = [P[3][k] + (P[2][k] - P[3][k]) * uu for k in range(3)]
                return [top[k] + (bot[k] - top[k]) * vv for k in range(3)]
            for i in range(nu):
                for j in range(nv):
                    ru, rv = (i + 0.5) / nu, (j + 0.5) / nv
                    for _ in range((frot // 90) % 4): ru, rv = rv, 1 - ru
                    tu = u0 + (u1 - u0) * ru; tv = v0 + (v1 - v0) * rv
                    c = t.getpixel((min(tw - 1, max(0, int(tu * sx))), min(th - 1, max(0, int(tv * sy)))))
                    if c[3] < 24: continue
                    col = np.array([min(255, int(c[k] * light)) for k in range(3)] + [c[3] if see and c[3] < 250 else 255], dtype=np.uint8)
                    p00, p10, p11, p01 = at(i / nu, j / nv), at((i + 1) / nu, j / nv), at((i + 1) / nu, (j + 1) / nv), at(i / nu, (j + 1) / nv)
                    tri(p00, p10, p11, col); tri(p00, p11, p01, col)
    return Image.fromarray(colour, 'RGBA')

def sheet(names, out, tile=220, cols=8, title=None, lang=None):
    rows = (len(names) + cols - 1) // cols
    top = 56 if title else 0
    W, H = cols * tile, rows * (tile + 24) + top
    sh = Image.new('RGBA', (W, H), (36, 40, 48, 255))
    dr = ImageDraw.Draw(sh)
    try:
        font = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf', 13)
        big = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', 24)
    except Exception:
        font = big = ImageFont.load_default()
    if title: dr.text((18, 16), title, font=big, fill=(240, 236, 220))
    for k, nm in enumerate(names):
        im = render(f'cobblemon_sanctuary:block/{nm}', tile)
        x, y = (k % cols) * tile, top + (k // cols) * (tile + 24)
        # a soft floor shadow
        sh.alpha_composite(im, (x, y))
        label = (lang or {}).get(f'block.cobblemon_sanctuary.{nm}', nm)
        w = dr.textlength(label, font=font)
        dr.text((x + (tile - w) / 2, y + tile + 3), label, font=font, fill=(222, 222, 212))
    sh.convert('RGB').save(out)

if __name__ == '__main__':
    names = sys.argv[1].split(',')
    out = sys.argv[2] if len(sys.argv) > 2 else '/tmp/preview.png'
    lang = json.load(open(f'{A}/lang/en_us.json'))
    sheet(names, out, lang=lang, cols=min(8, len(names)))
