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

def render(ref, size=256, scale=None, yaw=0):
    tex, els = resolve(ref)
    S = scale or size / 30.0
    img = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    ox, oy = size / 2, size * 0.58
    def proj(p):
        x, y, z = p[0] - 8, p[1] - 8, p[2] - 8
        return (ox + (x - z) * S * 0.866, oy + (x + z) * S * 0.5 - y * S)
    polys = []
    L = norm(LIGHT)
    for e in els or []:
        a, b = e['from'], e['to']
        rot = e.get('rotation')
        for fname, fd in e['faces'].items():
            corners, nrm = FACE[fname]
            q = [rot_point(c, rot) for c in corners(a, b)]
            nr = rot_point((nrm[0] + 8, nrm[1] + 8, nrm[2] + 8), dict(rot, origin=[8, 8, 8], rescale=False)) if rot else None
            n = norm((nr[0] - 8, nr[1] - 8, nr[2] - 8)) if nr else nrm
            t = texture(tex, fd['texture'])
            if t is None: continue
            facing = sum(n[i] * VIEW[i] for i in range(3))
            two_sided = abs(a[0] - b[0]) < 0.01 or abs(a[1] - b[1]) < 0.01 or abs(a[2] - b[2]) < 0.01
            if facing <= 0 and not two_sided: continue
            uv = fd.get('uv') or DEFAULT_UV[fname](a, b)
            light = 1.0 if e.get('shade') is False else (0.55 + 0.45 * max(0, sum(abs(n[i]) * (1 if n[i] * L[i] > 0 else 0.35) * abs(L[i]) for i in range(3))))
            light = {'up': 1.0, 'south': 0.86, 'east': 0.72, 'north': 0.8, 'west': 0.8, 'down': 0.5}.get(fname, 0.8) if not rot else light
            if e.get('shade') is False: light = 1.0
            cen = [sum(p[i] for p in q) / 4 for i in range(3)]
            depth = sum((cen[i] - 8) * VIEW[i] for i in range(3))
            polys.append((depth, q, t, uv, light, fd.get('rotation', 0)))
    polys.sort(key=lambda p: p[0])
    for depth, q, t, uv, light, frot in polys:
        pts = [proj(p) for p in q]
        u0, v0, u1, v1 = uv
        tw, th = t.size
        sx, sy = tw / 16.0, th / 16.0
        nu = max(1, int(round(abs(u1 - u0) * sx))); nv = max(1, int(round(abs(v1 - v0) * sy)))
        nu = min(nu, 32); nv = min(nv, 32)
        for i in range(nu):
            for j in range(nv):
                fu, fv = (i + 0.5) / nu, (j + 0.5) / nv
                # face texture rotation
                ru, rv = fu, fv
                for _ in range((frot // 90) % 4): ru, rv = rv, 1 - ru
                tu = u0 + (u1 - u0) * ru; tv = v0 + (v1 - v0) * rv
                c = t.getpixel((min(tw - 1, max(0, int(tu * sx))), min(th - 1, max(0, int(tv * sy)))))
                if c[3] < 100: continue
                def at(uu, vv):
                    top = (pts[0][0] + (pts[1][0] - pts[0][0]) * uu, pts[0][1] + (pts[1][1] - pts[0][1]) * uu)
                    bot = (pts[3][0] + (pts[2][0] - pts[3][0]) * uu, pts[3][1] + (pts[2][1] - pts[3][1]) * uu)
                    return (top[0] + (bot[0] - top[0]) * vv, top[1] + (bot[1] - top[1]) * vv)
                poly = [at(i / nu, j / nv), at((i + 1) / nu, j / nv), at((i + 1) / nu, (j + 1) / nv), at(i / nu, (j + 1) / nv)]
                col = tuple(min(255, int(c[k] * light)) for k in range(3)) + (255,)
                d.polygon(poly, fill=col, outline=col)
    return img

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
