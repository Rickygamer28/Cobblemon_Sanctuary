# The valley's decorations, second pass: detailed models built from many shaped parts, and hand-shaded textures.
# (decor2.py writes the blockstates, loot tables, recipes and names; this writes the textures and models over its.)
import json, math, random, os
from PIL import Image

R = '/home/claude/cobblemon_sanctuary/common/src/main/resources'
A = f'{R}/assets/cobblemon_sanctuary'
NS = 'cobblemon_sanctuary'
TX = f'{A}/textures/block'
random.seed(7)

# ================================================================== painting
def clamp(v): return max(0, min(255, int(round(v))))
def rgb(c, a=255): return (clamp(c[0]), clamp(c[1]), clamp(c[2]), a)
def mul(c, f): return (c[0] * f, c[1] * f, c[2] * f)
def mix(a, b, t): return tuple(a[i] + (b[i] - a[i]) * t for i in range(3))
def hexc(h): return ((h >> 16) & 255, (h >> 8) & 255, h & 255)
def noise(a=5): return random.uniform(-a, a)
def jit(c, a=5): k = noise(a); return (c[0] + k, c[1] + k, c[2] + k)

class Canvas:
    def __init__(self, fill=None):
        self.p = [[(0, 0, 0, 0) if fill is None else rgb(fill) for _ in range(16)] for _ in range(16)]
    def set(self, x, y, c, a=255):
        if 0 <= x < 16 and 0 <= y < 16: self.p[y][x] = rgb(c, a)
    def get(self, x, y): return self.p[y][x]
    def fill(self, fn):
        for y in range(16):
            for x in range(16):
                c = fn(x, y)
                if c is None: self.p[y][x] = (0, 0, 0, 0)
                else: self.p[y][x] = rgb(c, c[3] if len(c) > 3 else 255)
        return self
    def save(self, name):
        im = Image.new('RGBA', (16, 16))
        for y in range(16):
            for x in range(16): im.putpixel((x, y), self.p[y][x])
        im.save(f'{TX}/{name}.png')

def tex(name, fn): Canvas().fill(fn).save(name)

# ---- palettes
RED = hexc(0xD9342B); RED_D = hexc(0x9C1E1A); RED_L = hexc(0xF2645A)
WHITE = hexc(0xF1EEE6); WHITE_D = hexc(0xC9C4BA); WHITE_L = hexc(0xFFFFFF)
INK = hexc(0x26242B); INK_L = hexc(0x3E3B45)
IRON = hexc(0x5A5E66); IRON_D = hexc(0x3A3D44); IRON_L = hexc(0x80858E)
BRONZE = hexc(0xB07A3E); BRONZE_D = hexc(0x7A4F24); BRONZE_L = hexc(0xD9A35E)
GOLD = hexc(0xE8BE46); GOLD_D = hexc(0xA97F1E); GOLD_L = hexc(0xFFE28A)
WOOD = hexc(0xA8753F); WOOD_D = hexc(0x6E4923); WOOD_L = hexc(0xC89558)
STONE = hexc(0xB9B4AA); STONE_D = hexc(0x8A857C); STONE_L = hexc(0xD8D4CA)

# ================================================================== materials
# glossy red/white of a Poké Ball: smooth, a sheen along the top edge
tex('m_red', lambda x, y: mix(hexc(0xE8463C), RED, min(1, y / 7)) if y < 8 else mix(RED, RED_D, (y - 8) / 10))
tex('m_red_top', lambda x, y: mix(hexc(0xFF9A90), hexc(0xE8463C), min(1, math.hypot(x - 5.5, y - 5.5) / 3.2)) if math.hypot(x - 5.5, y - 5.5) < 3.2 else hexc(0xE0403A))
tex('m_white', lambda x, y: mix(WHITE_L, WHITE, min(1, y / 8)) if y < 9 else mix(WHITE, WHITE_D, (y - 9) / 8))
tex('m_white_top', lambda x, y: WHITE_L if math.hypot(x - 5.5, y - 5.5) < 3 else WHITE)
tex('m_ink', lambda x, y: INK_L if y == 0 else INK)
def button(x, y):
    d = math.hypot(x - 7.5, y - 7.5)
    if d < 3.2: return mix(WHITE_L, hexc(0xFFF6C8), d / 4)
    if d < 4.6: return INK_L
    if d < 7.2: return WHITE
    return INK
tex('m_button', button)
tex('m_iron', lambda x, y: (IRON_L if y == 0 else IRON_D if y == 15 else jit(IRON, 4)) if not (x % 5 == 2 and y % 5 == 2) else IRON_L)
tex('m_iron_dark', lambda x, y: jit(IRON_D, 3) if y else IRON)

# bronze: a cast look, a band of engraved diamonds
def bronze(x, y):
    if y in (5, 10): return mul(BRONZE_D, 0.8)
    if 6 <= y <= 9:
        k = (x + (y - 6)) % 4
        return GOLD_L if k == 0 else (mul(BRONZE_D, 0.75) if k == 2 else BRONZE)
    return jit(mix(BRONZE_L, BRONZE, y / 15) if y < 5 else mix(BRONZE, BRONZE_D, (y - 10) / 6), 4)
tex('m_bronze', bronze)
tex('m_bronze_plain', lambda x, y: jit(mix(BRONZE_L, BRONZE_D, y / 15), 4))
def lid(x, y):
    d = math.hypot(x - 7.5, y - 7.5)
    holes = [(4, 4), (11, 4), (4, 11), (11, 11), (7.5, 3), (7.5, 12), (3, 7.5), (12, 7.5)]
    for hx, hy in holes:
        if abs(x - hx) <= 0.6 and abs(y - hy) <= 0.6: return hexc(0xFF9A3C)
    if d < 2: return BRONZE_L
    return jit(mix(BRONZE, BRONZE_D, d / 11), 4)
tex('m_bronze_lid', lid)
tex('m_incense_stick', lambda x, y: jit(hexc(0x8A4A2E) if y % 3 else hexc(0x6A3420), 4))
tex('m_ember', lambda x, y: mix(hexc(0xFFE08A), hexc(0xFF6A1A), math.hypot(x - 7.5, y - 7.5) / 9))

# woods
def planks(x, y, base=WOOD, rows=4):
    h = 16 // rows
    r = y // h
    c = [mul(base, 1.0), mul(base, 0.93), mul(base, 1.05), mul(base, 0.97)][r % 4]
    if y % h == h - 1: return mul(base, 0.62)
    if (x + r * 5) % 11 == 0: return mul(c, 0.85)
    if (x * 3 + y * 7 + r) % 17 == 0: return mul(c, 1.1)
    return jit(c, 4)
tex('m_plank', planks)
tex('m_plank_dark', lambda x, y: planks(x, y, WOOD_D, 4))
tex('m_post', lambda x, y: jit(mul(WOOD_D, 0.85 + 0.15 * ((x % 4) in (1, 2))), 3) if x not in (0, 15) else mul(WOOD_D, 0.7))
tex('m_wood_end', lambda x, y: mix(WOOD_L, WOOD_D, (abs(math.hypot(x - 7.5, y - 7.5) % 3 - 1.5)) / 1.5) if math.hypot(x - 7.5, y - 7.5) < 7.5 else WOOD_D)
tex('m_crate_inner', lambda x, y: jit(mul(WOOD_D, 0.55), 3))

# wicker: an over-and-under weave with light and shade
def wicker(x, y):
    row = y // 2
    over = ((x // 2) + row) % 2 == 0
    base = hexc(0xD4A865) if over else hexc(0xA97B3F)
    if y % 2 == (1 if over else 0): base = mul(base, 0.86)
    if x % 2 == 1 and not over: base = mul(base, 0.8)
    return jit(base, 4)
tex('m_wicker', wicker)
tex('m_wicker_rim', lambda x, y: jit(hexc(0xC3924F) if (x + y) % 3 else hexc(0xE0B678), 3))
tex('m_basket_inside', lambda x, y: jit(hexc(0x5E3F1F), 4))

# berries and apricorns: each a round fruit (a 16-pixel face, shaded as a ball), a stalk and leaf on the top
def fruit_side(c, hi, lo):
    def f(x, y):
        d = math.hypot((x - 7.5) / 8, (y - 7.5) / 8)
        sh = mix(hi, c, min(1, math.hypot(x - 5, y - 5) / 6))
        sh = mix(sh, lo, max(0, (x + y - 14) / 16))
        if math.hypot(x - 5, y - 4.5) < 1.6: return mix(WHITE_L, hi, 0.3)
        return sh
    return f
def fruit_top(c, hi, lo, leaf=(88, 162, 60)):
    def f(x, y):
        if 7 <= x <= 8 and 6 <= y <= 9: return (94, 64, 34)
        if (x - 10.5) ** 2 / 6 + (y - 6) ** 2 / 2 < 1: return leaf if y < 6.5 else mul(leaf, 0.8)
        return mix(hi, c, min(1, math.hypot(x - 7.5, y - 7.5) / 7))
    return f
BERRY = {
    'oran': (hexc(0x3E78D8), hexc(0x8EC1FF), hexc(0x214A96)),
    'pecha': (hexc(0xF08CB4), hexc(0xFFD0E2), hexc(0xB85482)),
    'cheri': (hexc(0xD8283A), hexc(0xFF7F86), hexc(0x8C1322)),
    'sitrus': (hexc(0xF0D040), hexc(0xFFF2A0), hexc(0xB08E1C)),
}
for b, (c, hi, lo) in BERRY.items():
    tex(f'fruit_{b}', fruit_side(c, hi, lo))
    tex(f'fruit_{b}_top', fruit_top(c, hi, lo))
    # the pile under the berries in a crate: berries packed close, in shadow between
    def pile(x, y, c=c, hi=hi, lo=lo):
        cx, cy = x % 4, (y + (2 if (x // 4) % 2 else 0)) % 4
        d = math.hypot(cx - 1.5, cy - 1.5)
        if d > 2.0: return mul(lo, 0.55)
        return mix(hi, c, d / 2.0) if (cx, cy) != (1, 1) else WHITE_L
    tex(f'pile_{b}', pile)
    # the crate's painted label: a berry on a pale board
    def label(x, y, c=c, hi=hi, lo=lo):
        if x in (0, 15) or y in (0, 15): return WOOD_D
        d = math.hypot(x - 7.5, y - 8)
        if d < 4.2: return mix(hi, c, d / 4.2) if (x, y) != (6, 6) else WHITE_L
        if 6 <= y <= 3 and x == 8: return (80, 140, 50)
        if abs(x - 9) <= 1 and 2 <= y <= 3: return (90, 160, 60)
        return jit(hexc(0xE8D6AE), 3)
    tex(f'label_{b}', label)
APRICORN = {'red': (hexc(0xD83A30), hexc(0xFF8A7E), hexc(0x8A1C16)), 'yellow': (hexc(0xF2C93A), hexc(0xFFF0A0), hexc(0xA88416)),
            'blue': (hexc(0x3C6ED8), hexc(0x9CC2FF), hexc(0x1E3E8A)), 'green': (hexc(0x4FA83E), hexc(0xA8E68C), hexc(0x2A6420)),
            'pink': (hexc(0xF08CC0), hexc(0xFFD2EA), hexc(0xB0507E)), 'white': (hexc(0xECEAE2), hexc(0xFFFFFF), hexc(0xA8A49A)),
            'black': (hexc(0x3A3840), hexc(0x77737E), hexc(0x1C1B20))}
for a, (c, hi, lo) in APRICORN.items():
    tex(f'apricorn_{a}', fruit_side(c, hi, lo))
    tex(f'apricorn_{a}_top', fruit_top(c, hi, lo, leaf=(70, 130, 50)))

# soil, leaves and flowers for the planter
tex('m_soil', lambda x, y: jit(hexc(0x5B3B22) if (x * 7 + y * 3) % 5 else hexc(0x3E2816), 6))
tex('m_stem', lambda x, y: jit(hexc(0x4E9A3A) if x % 4 else hexc(0x3A7A2A), 4))
def leaves(x, y):
    # two broad leaves (the rest clear)
    for cx, cy, ang in ((5, 11, -0.7), (11, 10, 0.7)):
        dx, dy = x - cx, y - cy
        u = dx * math.cos(ang) - dy * math.sin(ang)
        v = dx * math.sin(ang) + dy * math.cos(ang)
        if (u / 1.8) ** 2 + (v / 4.2) ** 2 <= 1:
            return hexc(0x6FBF4E) if abs(u) > 0.5 else hexc(0x4A8F34)
    if x in (7, 8) and y >= 9: return hexc(0x4E9A3A)
    return None
tex('m_leaves', leaves)
PETAL = {'rose': (hexc(0xE8466A), hexc(0xFF9AB0)), 'sun': (hexc(0xF4C33A), hexc(0xFFE99A)), 'iris': (hexc(0x8A5CE0), hexc(0xC6A8FF))}
for k, (c, hi) in PETAL.items():
    tex(f'petal_{k}', lambda x, y, c=c, hi=hi: (hexc(0xFFF1B0) if abs(x - 7.5) < 2 and abs(y - 7.5) < 2 else (hi if (x + y) % 4 == 0 else (c if math.hypot(x - 7.5, y - 7.5) < 7 else mul(c, 0.8)))))

# stone for statues and markers: dressed stone with a chisel texture
def dressed(x, y, base=STONE):
    if y in (0, 15) or x in (0, 15): return mul(base, 0.82)
    return jit(mul(base, 1.0 + 0.06 * (((x * 5 + y * 3) % 7) == 0) - 0.05 * (((x + y * 7) % 9) == 0)), 4)
tex('m_stone', dressed)
tex('m_stone_dark', lambda x, y: dressed(x, y, STONE_D))
def carved(x, y):
    # a frieze: a running band of carved squares between two fillets
    if y in (3, 12): return STONE_D
    if y in (2, 13): return STONE_L
    if 4 <= y <= 11:
        if (x % 4 in (1, 2)) and (y in (6, 7, 8, 9)): return mul(STONE, 0.78)
        return jit(STONE, 3)
    return dressed(x, y)
tex('m_stone_carved', carved)
tex('m_gold', lambda x, y: GOLD_L if y <= 2 else (GOLD_D if y >= 13 else jit(GOLD, 5)))
tex('m_moss', lambda x, y: jit(hexc(0x5E9C3A) if (x * 3 + y * 5) % 4 else hexc(0x7DBA52), 6))
tex('m_mossy_stone', lambda x, y: (jit(hexc(0x6FA846), 6) if (y < 4 and (x * 7 + y) % 3 != 0) else dressed(x, y, hexc(0x9C978E))))
def sign_arrow(x, y):
    if y in (0, 15): return WOOD_D
    if 5 <= y <= 10 and 2 <= x <= 10: return WHITE if y in (7, 8) or x >= 8 and abs(y - 7.5) <= 10 - x else planks(x, y, WOOD_L)
    if x >= 10 and abs(y - 7.5) <= 14 - x: return WHITE
    return planks(x, y, WOOD_L, 2)
tex('m_sign_arrow', sign_arrow)
tex('m_marker_cap', lambda x, y: (WHITE_L if math.hypot(x - 7.5, y - 7.5) < 2 else jit(hexc(0x35A46E) if math.hypot(x - 7.5, y - 7.5) < 6.5 else hexc(0x237A4E), 4)))

# the cushion: soft fabric with stitching
tex('m_fabric_red', lambda x, y: jit(mix(hexc(0xE8463C), RED, y / 16) if (x + y) % 7 else mix(RED, RED_D, 0.3), 2))
tex('m_fabric_white', lambda x, y: jit(mix(WHITE_L, WHITE_D, y / 20) if (x + y) % 7 else WHITE_D, 2))
def ball_top(x, y):
    d = math.hypot(x - 7.5, y - 7.5)
    if d < 1.6: return WHITE_L
    if d < 2.7: return INK
    if abs(y - 7.5) < 1.0: return INK
    if y < 7.5: return mix(RED_L, RED, min(1, math.hypot(x - 5, y - 3) / 7))
    return mix(WHITE_L, WHITE_D, min(1, math.hypot(x - 8, y - 12) / 10))
tex('m_ball_top', ball_top)
def split(red_left):
    def f(x, y):
        if abs(x - 7.5) < 1: return INK
        red = (x < 7.5) == red_left
        base = (mix(RED_L, RED, y / 8) if y < 8 else mix(RED, RED_D, (y - 8) / 8)) if red else (mix(WHITE_L, WHITE, y / 8) if y < 8 else mix(WHITE, WHITE_D, (y - 8) / 8))
        return jit(base, 2)
    return f
tex('m_fabric_split_w', split(True))
tex('m_fabric_split_e', split(False))

# the healing counter
def counter_body(x, y):
    if y <= 1: return WHITE_L
    if 9 <= y <= 11: return RED if y != 11 else RED_D
    if y == 15: return WHITE_D
    return jit(WHITE, 2)
tex('m_counter_body', counter_body)
tex('m_counter_top', lambda x, y: (hexc(0xB8BEC6) if x in (0, 15) or y in (0, 15) else jit(hexc(0xE3E7EC), 2)))
tex('m_tray', lambda x, y: (hexc(0x2E3340) if (x + y) % 2 else hexc(0x383E4C)) if 0 < x < 15 and 0 < y < 15 else hexc(0x8C939E))
def screen(x, y):
    if x in (0, 15) or y in (0, 15): return hexc(0x4A505C)
    if (abs(x - 7.5) < 1.2 and 3 <= y <= 12) or (abs(y - 7.5) < 1.2 and 3 <= x <= 12): return hexc(0x9CFFC4)
    if y == 12 and x % 2 == 0: return hexc(0x5CE09A)
    return mix(hexc(0x1E5A46), hexc(0x133A2E), y / 15)
tex('m_screen', screen)

# crystals: faceted, lighter up the shard, a glint down one edge, something of the stone's own inside
CRYSTAL = {'fire': (hexc(0xF0702A), hexc(0xFFD070), hexc(0xA83A10)), 'water': (hexc(0x3E8CE8), hexc(0xB8E6FF), hexc(0x1C4FA0)),
           'thunder': (hexc(0xE8CC2E), hexc(0xFFFBC8), hexc(0x9A8412)), 'leaf': (hexc(0x4FB040), hexc(0xC8F49A), hexc(0x24701E))}
INSIDE = {
    'fire': lambda x, y: (abs(x - 7.5) + (y - 9) * 0.55 < 2.2 and 5 <= y <= 13),
    'water': lambda x, y: (abs((x - 7.5) - 2 * math.sin(y / 2.0)) < 0.9 and 3 <= y <= 13),
    'thunder': lambda x, y: ((5 <= y <= 8 and abs(x - (10 - y * 0.6)) < 0.8) or (8 <= y <= 13 and abs(x - (12 - y * 0.6)) < 0.8) or (y == 8 and 5 <= x <= 8)),
    'leaf': lambda x, y: (x == 7 and 3 <= y <= 13) or (abs(x - 7) == abs(y - 6) % 4 + 1 and 4 <= y <= 12 and (y % 3 == 0)),
}
for s, (c, hi, lo) in CRYSTAL.items():
    def shard(x, y, c=c, hi=hi, lo=lo, s=s):
        t = y / 15
        base = mix(hi, c, t * 1.3) if t < 0.6 else mix(c, lo, (t - 0.6) * 2)
        if x in (0, 1): base = mix(base, WHITE_L, 0.55)
        if x in (14, 15): base = mul(base, 0.72)
        if x == 7 or x == 8: base = mix(base, hi, 0.2)
        if INSIDE[s](x, y): base = mix(base, WHITE_L, 0.45)
        return base
    tex(f'm_crystal_{s}', shard)
    tex(f'm_crystal_{s}_tip', lambda x, y, hi=hi, c=c: mix(WHITE_L, hi, math.hypot(x - 7.5, y - 7.5) / 8) if math.hypot(x - 7.5, y - 7.5) < 8 else c)
    # the inventory's picture: a cluster of three shards on a rock
    def icon(x, y, c=c, hi=hi, lo=lo):
        if y >= 13 and 3 <= x <= 12: return jit(STONE_D, 6) if y > 13 else jit(STONE, 6)
        for cx, top, w in ((8, 1, 2.2), (4.5, 6, 1.6), (11.5, 5, 1.6)):
            if top <= y <= 13 and abs(x - cx) <= w * min(1, (y - top + 1) / 3):
                if abs(x - cx) < 0.6: return hi
                return mix(c, lo, (x - cx + w) / (2 * w) * 0.6) if x > cx else mix(hi, c, 0.5)
        return None
    tex(f'{s}_stone_crystal', icon)
tex('m_rock', lambda x, y: jit(hexc(0x7A7670) if (x * 5 + y * 3) % 6 else hexc(0x625F5A), 6))

# types: a colour, a darker one, and a symbol for the medallions and the banners
TYPES = {'water': 0x4A90E2, 'grass': 0x64BA50, 'fire': 0xEE6E32, 'electric': 0xF0CA32, 'ice': 0x8CD6E6, 'rock': 0xB8A060,
         'ground': 0xD6AA60, 'dragon': 0x6E50DC, 'ghost': 0x6E5AA0, 'poison': 0xAA5ABE, 'fairy': 0xEC96C8}
SYM = {
    'water': ["....#....", "...###...", "..#####..", ".###.###.", ".##...##.", ".###.###.", "..#####..", "...###...", "........."],
    'grass': ["......##.", "....####.", "...##.##.", "..##.##..", "..#.##...", ".#.##....", "#..#.....", ".........", "........."],
    'fire': ["....#....", "...##....", "...###.#.", "..#####..", ".###.##.#", ".##...##.", ".###.###.", "..#####..", "........."],
    'electric': [".....###.", "....###..", "...###...", "..######.", "....###..", "...###...", "..##.....", ".##......", "........."],
    'ice': ["....#....", ".#..#..#.", "..#.#.#..", "...###...", "####.####", "...###...", "..#.#.#..", ".#..#..#.", "....#...."],
    'rock': ["...###...", "..#####..", ".###.###.", "####.####", "#########", ".#######.", "..#####..", ".........", "........."],
    'ground': [".........", "....#....", "...###...", "..#####..", ".#######.", "#########", ".........", "#########", "........."],
    'dragon': ["#.......#", "##.....##", ".##...##.", "..#####..", "..#.#.#..", "..#####..", "...###...", "....#....", "........."],
    'ghost': ["...###...", "..#####..", ".##.#.##.", ".#######.", ".#######.", ".#######.", ".#######.", ".#.#.#.#.", "........."],
    'poison': ["...###...", "..##.##..", "..#.#.#..", "...###...", "....#....", "..#####..", ".##...##.", ".#.....#.", "..#####.."],
    'fairy': ["....#....", "....#....", "...###...", "#########", ".#######.", "..#####..", "..##.##..", ".##...##.", "#.......#"],
}
def sym(t, x, y, ox, oy):
    i, j = x - ox, y - oy
    return 0 <= j < 9 and 0 <= i < 9 and SYM[t][j][i] == '#'
for t, h in TYPES.items():
    c = hexc(h); dk = mul(c, 0.55); lt = mix(c, WHITE_L, 0.35)
    # a medallion's face: the symbol in white on the type's colour, a gold ring round it
    def medal(x, y, t=t, c=c, dk=dk, lt=lt):
        d = math.hypot(x - 7.5, y - 7.5)
        if d > 7.6: return GOLD_D
        if d > 6.6: return GOLD if y < 8 else GOLD_D
        if sym(t, x, y, 4, 3): return WHITE_L if y < 8 else WHITE
        return mix(lt, c, min(1, math.hypot(x - 5, y - 4) / 8)) if d < 6 else dk
    tex(f'm_medal_{t}', medal)
    # a banner's cloth: folds shaded down it, a gold border, the symbol, a swallowtail hem
    def cloth(x, y, t=t, c=c, dk=dk, lt=lt):
        if y >= 12:
            # the swallowtail
            if abs(x - 7.5) < (y - 11) * 1.4: return None
        fold = [1.0, 1.05, 1.08, 1.02, 0.94, 0.9, 0.95, 1.02, 1.06, 1.02, 0.95, 0.9, 0.96, 1.03, 1.06, 1.0][x]
        if x in (1, 14) or y == 1: return GOLD if y < 12 else GOLD_D
        if x in (0, 15): return mul(dk, 0.9)
        if y == 0: return mul(dk, 0.8)
        if sym(t, x, y, 3, 2): return mul(WHITE_L, min(1.0, fold))
        return mul(c, fold)
    tex(f'm_cloth_{t}', cloth)
    tex(f'{t}_type_banner_item', cloth)

# ================================================================== full-block textures, redrawn
# fossil stones: a fossil in the rock, raised and shaded
def rock_bg(x, y, base=hexc(0x9E9A92)):
    k = (x * 7 + y * 13) % 11
    c = mul(base, 0.9 if k == 0 else (1.06 if k == 5 else 1.0))
    return jit(c, 5)
def helix(x, y):
    a = math.atan2(y - 8, x - 8); r = math.hypot(x - 8, y - 8)
    t = (a + math.pi) / (2 * math.pi)
    band = (r - t * 2.6) % 2.6
    if r < 6.8 and r > 0.7:
        if band < 1.1: return mix(hexc(0xE2CFA0), hexc(0xB89A62), r / 7)
        if band < 1.6: return hexc(0x6E5A3C)
        return mix(hexc(0xC9B27E), hexc(0x9C8050), r / 7)
    if 6.8 <= r < 7.6: return hexc(0x7A6A52)
    return rock_bg(x, y)
tex('helix_fossil_block', helix)
def dome(x, y):
    dx, dy = x - 7.5, y - 9
    r = math.hypot(dx / 1.05, dy / 0.82)
    if r < 6.6 and y <= 12:
        seg = int((math.atan2(dy, dx) + math.pi) / (math.pi / 5))
        base = [hexc(0xD4B884), hexc(0xC2A26A)][seg % 2]
        if r > 5.8 or y == 12: return hexc(0x6A5436)
        if abs(dy) < 0.6 and abs(dx) < 5: return hexc(0x8A7048)
        return mix(mix(base, WHITE_L, 0.25), base, min(1, math.hypot(x - 5, y - 5) / 6))
    if y == 13 and abs(dx) < 6.5: return hexc(0x5A4A34)
    return rock_bg(x, y)
tex('dome_fossil_block', dome)
def amber(x, y):
    d = math.hypot(x - 7.5, y - 7.5)
    body = abs(x - 7.5) < 1.0 and 4 <= y <= 11
    wings = ((x - 5.2) ** 2 / 4 + (y - 6) ** 2 / 1.5 < 1) or ((x - 9.8) ** 2 / 4 + (y - 6) ** 2 / 1.5 < 1)
    legs = y in (8, 10) and (x in (5, 6) or x in (9, 10))
    if body or legs: return hexc(0x4A2A10)
    if wings: return mix(hexc(0xFFE6A0), hexc(0xE8A030), 0.4)
    base = mix(hexc(0xFFD060), hexc(0xC86A10), min(1, d / 10))
    if (x - 4) ** 2 + (y - 3) ** 2 < 3: base = mix(base, WHITE_L, 0.5)
    if (x * 3 + y * 5) % 13 == 0: base = mix(base, hexc(0xFFF0B0), 0.3)
    return base
tex('old_amber_block', amber)

# Pokémon Center roof tiles: rows of rounded shingles, red and white
def tiles(x, y):
    row = y // 4
    off = 4 if row % 2 else 0
    col = ((x + off) // 8) % 2
    base = RED if (row + col) % 2 == 0 else WHITE
    hi = RED_L if base == RED else WHITE_L
    lo = RED_D if base == RED else WHITE_D
    yy = y % 4; xx = (x + off) % 8
    if yy == 3: return mul(lo, 0.8)
    if xx in (0, 7) and yy >= 1: return lo
    if yy == 0: return hi
    return mix(base, lo, yy / 4)
tex('poke_tiles', tiles)

# paw-print paving: worn flagstones, a paw pressed into the middle one
def paw_in(x, y, cx=8, cy=8):
    pad = ((x - cx + 0.5) / 2.9) ** 2 + ((y - cy - 1.5) / 2.2) ** 2 <= 1
    toes = any((x - (cx + tx)) ** 2 + (y - (cy + ty)) ** 2 <= 1.1 for tx, ty in ((-3.5, -2.5), (-1.2, -4.2), (1.2, -4.2), (3.5, -2.5)))
    return pad or toes
def flag(base, dark, light):
    def f(x, y):
        joints = (y in (0, 15) or x in (0, 15) or (y == 5 and x < 6) or (x == 5 and y < 5) or (y == 11 and x > 9) or (x == 10 and y > 11))
        if joints: return mul(base, 0.62)
        if paw_in(x, y, 8, 8): return dark
        if paw_in(x - 1, y - 1, 8, 8) and not paw_in(x, y, 8, 8): return light
        return jit(base, 6)
    return f
tex('paw_paving_top', flag(hexc(0x9C9A96), hexc(0x5E5C5A), hexc(0xC4C2BE)))
tex('paw_paving_side', lambda x, y: mul(hexc(0x8E8C88), 0.66) if y in (0, 7, 8, 15) or x == (3 if y < 8 else 11) else jit(hexc(0x8E8C88), 5))
tex('paw_paving_sand_top', flag(hexc(0xDCC896), hexc(0xA88E5A), hexc(0xF2E4BC)))
tex('paw_paving_sand_side', lambda x, y: mul(hexc(0xD2BE8C), 0.74) if y in (0, 5, 10, 15) else jit(hexc(0xD2BE8C), 4))

# ================================================================== models
def T(n): return f'{NS}:block/{n}'
def fc(t, uv=None, rot=None):
    d = {'texture': t}
    if uv is not None: d['uv'] = [round(v, 3) for v in uv]
    if rot: d['rotation'] = rot
    return d
def box(f, t, tex, top=None, bottom=None, sides=None, uvs=None, faces=('north', 'south', 'east', 'west', 'up', 'down'), rot=None, shade=True):
    e = {'from': [round(v, 3) for v in f], 'to': [round(v, 3) for v in t], 'faces': {}}
    for k in faces:
        tt = top if k == 'up' and top else (bottom if k == 'down' and bottom else ((sides or {}).get(k, tex)))
        e['faces'][k] = fc(tt, (uvs or {}).get(k))
    if rot: e['rotation'] = rot
    if not shade: e['shade'] = False
    return e
def full_uv(e, keys=('north', 'south', 'east', 'west', 'up', 'down')):
    for k in keys:
        if k in e['faces']: e['faces'][k]['uv'] = [0, 0, 16, 16]
    return e
def octo(y0, y1, r, tex, top=None, bottom=None, cx=8, cz=8, k=0.62):
    # a rounded tier: a square core and two bars, octagonal from above
    a = r * k
    return [
        box([cx - r, y0, cz - a], [cx + r, y1, cz + a], tex, top, bottom),
        box([cx - a, y0, cz - r], [cx + a, y1, cz + r], tex, top, bottom),
        box([cx - (r + a) / 2, y0, cz - (r + a) / 2], [cx + (r + a) / 2, y1, cz + (r + a) / 2], tex, top, bottom),
    ]
def disc(y0, y1, r, tex, top=None, bottom=None, cx=8, cz=8):
    """A round layer of radius [r]: three boxes, a circle from above."""
    if r < 1.3: return [box([cx - r, y0, cz - r], [cx + r, y1, cz + r], tex, top, bottom)]
    a, m = r * 0.56, r * 0.84
    return [box([cx - r, y0, cz - a], [cx + r, y1, cz + a], tex, top, bottom),
            box([cx - a, y0, cz - r], [cx + a, y1, cz + r], tex, top, bottom),
            box([cx - m, y0, cz - m], [cx + m, y1, cz + m], tex, top, bottom)]
def ball(cy, r, y0, y1, step, pick, cx=8, cz=8, ry=None):
    """Layers of a ball (or, with [ry], a squashed one) from y0 to y1; pick(y) gives each layer's (side, top) textures."""
    ry = ry or r
    out = []
    y = y0
    while y < y1 - 1e-6:
        yn = min(y1, y + step)
        mid = (y + yn) / 2
        k = 1 - ((mid - cy) / ry) ** 2
        if k > 0:
            side, top = pick(mid)
            out += disc(y, yn, r * math.sqrt(k), side, top, top, cx, cz)
        y = yn
    return out
def model(name, textures, elements, cutout=False, display=None):
    m = {}
    if cutout: m['render_type'] = 'minecraft:cutout'
    textures = dict(textures)
    if 'particle' not in textures: textures['particle'] = next(iter(textures.values()))
    m['textures'] = textures
    m['elements'] = elements
    if display: m['display'] = display
    json.dump(m, open(f'{A}/models/block/{name}.json', 'w'), indent=1)
def cube(name, textures, parent):
    json.dump({'parent': parent, 'textures': textures}, open(f'{A}/models/block/{name}.json', 'w'), indent=1)

# ---- Poké Ball lamp: a round, glossy ball on an iron stand, a raised button glowing on its front and back
els = disc(0, 0.8, 3.2, '#iron', '#iron') + disc(0.8, 2.2, 1.5, '#iron', '#iron') + disc(2.2, 3, 2.4, '#iron', '#iron')
def lamp_pick(y):
    if y < 7.6: return ('#white', '#white_top')
    if y < 8.4: return ('#ink', '#ink')
    return ('#red', '#red_top')
els += ball(8, 5.2, 2.8, 13.2, 0.6, lamp_pick)
els += disc(7.6, 8.4, 5.35, '#ink', '#ink')
for sign in (-1, 1):
    zf = 8 + sign * 5.15          # the ball's surface there
    zo = zf + sign * 0.5
    z0, z1 = min(zf, zo), max(zf, zo)
    for (x0, x1, y0, y1) in ((5.6, 10.4, 6.6, 9.4), (6.6, 9.4, 5.6, 10.4), (6.1, 9.9, 6.1, 9.9)):
        els.append(box([x0, y0, z0], [x1, y1, z1], '#ink', top='#ink'))
    zi0, zi1 = (z0 - 0.3, z0) if sign < 0 else (z1, z1 + 0.3)
    for (x0, x1, y0, y1) in ((6.5, 9.5, 7.1, 8.9), (7.1, 8.9, 6.5, 9.5)):
        g = box([x0, y0, zi0], [x1, y1, zi1], '#glow')
        for k in g['faces']: g['faces'][k]['uv'] = [5, 5, 11, 11]
        els.append(g)
model('poke_lamp', {'red': T('m_red'), 'red_top': T('m_red_top'), 'white': T('m_white'), 'white_top': T('m_white_top'), 'ink': T('m_ink'),
                    'glow': T('m_button'), 'iron': T('m_iron'), 'particle': T('m_red')}, els)

# ---- Poké Ball planter: a half ball for a pot, soil, three flowers with leaves
els = octo(0, 1.5, 3.3, '#white', '#white_top') + octo(1.5, 3.5, 4.5, '#white', '#white_top') + octo(3.5, 5, 5.1, '#white', '#white_top')
els += octo(5, 6, 5.35, '#ink', '#ink') + octo(6, 7.5, 5.1, '#red', '#soil')
# the rim round the soil
for f, t in (([2.9, 7.5, 2.9], [13.1, 8.3, 4]), ([2.9, 7.5, 12], [13.1, 8.3, 13.1]), ([2.9, 7.5, 4], [4, 8.3, 12]), ([12, 7.5, 4], [13.1, 8.3, 12])):
    els.append(box(f, t, '#red', top='#red_top'))
for (x, z, h, p) in ((6, 6, 13.5, 'rose'), (10, 7.5, 12, 'sun'), (7.5, 10.5, 11, 'iris')):
    els.append(box([x - 0.35, 7.5, z - 0.35], [x + 0.35, h, z + 0.35], '#stem'))
    els.append(full_uv(box([x - 1.6, h, z - 1.6], [x + 1.6, h + 1, z + 1.6], f'#{p}')))
    els.append(full_uv(box([x - 0.7, h + 1, z - 0.7], [x + 0.7, h + 1.5, z + 0.7], f'#{p}')))
els.append(box([2, 7.5, 8], [14, 13.5, 8], '#leaves', faces=('north', 'south'), rot={'origin': [8, 8, 8], 'axis': 'y', 'angle': 45, 'rescale': True}, shade=False))
els.append(box([8, 7.5, 2], [8, 13.5, 14], '#leaves', faces=('east', 'west'), rot={'origin': [8, 8, 8], 'axis': 'y', 'angle': 45, 'rescale': True}, shade=False))
for e in els[-2:]:
    for f in e['faces'].values(): f['uv'] = [0, 4, 16, 16]
model('poke_planter', {'red': T('m_red'), 'red_top': T('m_red_top'), 'white': T('m_white'), 'white_top': T('m_white_top'), 'ink': T('m_ink'),
                       'soil': T('m_soil'), 'stem': T('m_stem'), 'leaves': T('m_leaves'), 'rose': T('petal_rose'), 'sun': T('petal_sun'), 'iris': T('petal_iris'),
                       'particle': T('m_red')}, els, cutout=True)

# ---- apricorn basket: a woven basket heaped with apricorns, a handle arching over
def fruit(x, y, z, s, key):
    return [full_uv(box([x - s / 2, y, z - s / 2], [x + s / 2, y + s, z + s / 2], f'#{key}', top=f'#{key}_top')),
            box([x - 0.25, y + s, z - 0.25], [x + 0.25, y + s + 0.6, z + 0.25], '#stalk')]
els = [box([3, 0, 3], [13, 1, 13], '#wicker', top='#wicker'), box([2.5, 1, 2.5], [13.5, 5.5, 13.5], '#wicker', top='#inside')]
for f, t in (([2, 5.5, 2], [14, 7, 3.2]), ([2, 5.5, 12.8], [14, 7, 14]), ([2, 5.5, 3.2], [3.2, 7, 12.8]), ([12.8, 5.5, 3.2], [14, 7, 12.8])):
    els.append(box(f, t, '#rim'))
for (x, z, key, yy) in ((5.5, 5.5, 'a_red', 5.5), (9.5, 5.2, 'a_yellow', 5.5), (5.2, 9.8, 'a_blue', 5.5), (10, 10, 'a_green', 5.5), (7.6, 7.8, 'a_pink', 7.2)):
    els += fruit(x, yy, z, 3.2 if key != 'a_pink' else 3.4, key)
# the handle: up, over and down, in steps
for f, t in (([2.3, 7, 7.3], [3.3, 10.5, 8.7]), ([12.7, 7, 7.3], [13.7, 10.5, 8.7]), ([3, 10, 7.3], [5, 12, 8.7]), ([11, 10, 7.3], [13, 12, 8.7]), ([5, 11.5, 7.3], [11, 12.8, 8.7])):
    els.append(box(f, t, '#rim'))
tx = {'wicker': T('m_wicker'), 'rim': T('m_wicker_rim'), 'inside': T('m_basket_inside'), 'stalk': T('m_stem'), 'particle': T('m_wicker')}
for a in ('red', 'yellow', 'blue', 'green', 'pink'):
    tx[f'a_{a}'] = T(f'apricorn_{a}'); tx[f'a_{a}_top'] = T(f'apricorn_{a}_top')
model('apricorn_basket', tx, els)

# ---- crates of berries: posts, slats, a rim, a painted label, berries heaped on top
for b in BERRY:
    els = [box([1, 0, 1], [15, 13, 15], '#inner')]
    for (x, z) in ((0, 0), (14, 0), (0, 14), (14, 14)):
        els.append(box([x, 0, z], [x + 2, 16, z + 2], '#post', top='#end'))
    for i, (y0, y1) in enumerate(((1, 5), (5.5, 9.5), (10, 14))):
        els.append(box([2, y0, 0.5], [14, y1, 1.5], '#plank', faces=('north', 'up', 'down')))
        els.append(box([2, y0, 14.5], [14, y1, 15.5], '#plank', faces=('south', 'up', 'down')))
        els.append(box([0.5, y0, 2], [1.5, y1, 14], '#plank', faces=('west', 'up', 'down')))
        els.append(box([14.5, y0, 2], [15.5, y1, 14], '#plank', faces=('east', 'up', 'down')))
    for f, t in (([2, 14, 0], [14, 16, 2]), ([2, 14, 14], [14, 16, 16]), ([0, 14, 2], [2, 16, 14]), ([14, 14, 2], [16, 16, 14])):
        els.append(box(f, t, '#post', top='#plank'))
    # labels on the fronts
    els.append(full_uv(box([5, 6, 0.1], [11, 10, 0.5], '#label', faces=('north',))))
    els.append(full_uv(box([5, 6, 15.5], [11, 10, 15.9], '#label', faces=('south',))))
    els.append(box([2, 13, 2], [14, 14.5, 14], '#pile', top='#pile'))
    for (x, z, yy, s) in ((5, 5, 14.5, 3), (9, 4.5, 14.2, 3), (11.5, 8, 14.4, 3), (6, 9.5, 14.3, 3), (9.5, 11, 14.5, 3), (4.5, 12, 14.2, 2.6), (8, 7.5, 15.6, 3)):
        els += fruit(x, yy, z, s, 'fruit')
    model(f'{b}_berry_crate', {'inner': T('m_crate_inner'), 'post': T('m_post'), 'end': T('m_wood_end'), 'plank': T('m_plank'), 'label': T(f'label_{b}'),
                               'pile': T(f'pile_{b}'), 'fruit': T(f'fruit_{b}'), 'fruit_top': T(f'fruit_{b}_top'), 'stalk': T('m_stem'), 'particle': T('m_plank')}, els)

# ---- healing counter: a white counter with a red band, a tray of six Poké Balls, a little screen
els = [box([0, 0, 2], [16, 1, 14], '#dark'), box([0.5, 1, 2.5], [15.5, 11, 13.5], '#body', top='#top'), box([0, 11, 1.8], [16, 12, 14.2], '#top', top='#top'),
       box([3, 12, 3.5], [13, 12.4, 10], '#tray', top='#tray')]
for x in (4.2, 7.2, 10.2):
    for z in (4.6, 7.2):
        els.append(box([x, 12.4, z], [x + 1.8, 13.2, z + 1.8], '#white', top='#white'))
        els.append(box([x - 0.05, 13.2, z - 0.05], [x + 1.85, 13.5, z + 1.85], '#ink', top='#ink'))
        els.append(box([x, 13.5, z], [x + 1.8, 14.3, z + 1.8], '#red', top='#red_top'))
els += [box([7.3, 12, 11.3], [8.7, 13.2, 12.7], '#dark'), box([4, 13, 11], [12, 17, 12.5], '#dark', sides={'north': '#screen'})]
els[-1]['faces']['north']['uv'] = [0, 0, 16, 16]
model('healing_counter', {'body': T('m_counter_body'), 'top': T('m_counter_top'), 'tray': T('m_tray'), 'dark': T('m_iron_dark'), 'white': T('m_white'),
                          'ink': T('m_ink'), 'red': T('m_red'), 'red_top': T('m_red_top'), 'screen': T('m_screen'), 'particle': T('m_counter_body')}, els)

# ---- Poké Ball cushion: a soft, squashed dome with the ball's pattern over it, a tufted button in the middle
els = []
for e in ball(0, 7.0, 0, 5.2, 0.55, lambda y: ('#split_w', '#top'), ry=5.4) + disc(0, 0.6, 6.6, '#split_w', '#top'):
    e['faces']['north']['texture'] = '#red'; e['faces']['south']['texture'] = '#white'; e['faces']['east']['texture'] = '#split_e'
    e['faces']['down']['texture'] = '#white'
    els.append(e)
for (x0, x1, z0, z1) in ((6.6, 9.4, 7.2, 8.8), (7.2, 8.8, 6.6, 9.4)):
    bt = box([x0, 5.1, z0], [x1, 5.7, z1], '#ink', top='#button')
    bt['faces']['up']['uv'] = [x0 * 16 / 16 - 0, z0, x1, z1]
    bt['faces']['up']['uv'] = [(x0 - 6.6) / 2.8 * 16, (z0 - 6.6) / 2.8 * 16, (x1 - 6.6) / 2.8 * 16, (z1 - 6.6) / 2.8 * 16]
    els.append(bt)
model('ball_cushion', {'split_w': T('m_fabric_split_w'), 'split_e': T('m_fabric_split_e'), 'top': T('m_ball_top'), 'red': T('m_fabric_red'), 'white': T('m_fabric_white'),
                       'button': T('m_button'), 'ink': T('m_ink'), 'particle': T('m_fabric_red')}, els)

# ---- incense burner: a bronze censer on three legs, handles, a pierced lid glowing within
els = [box([4, 0, 4], [5.2, 2, 5.2], '#plain'), box([10.8, 0, 4], [12, 2, 5.2], '#plain'), box([7.4, 0, 10.8], [8.6, 2, 12], '#plain')]
els += octo(1.5, 3, 4.0, '#plain') + octo(3, 5.5, 5.0, '#bronze') + octo(5.5, 6.2, 5.3, '#plain', '#plain')
els += octo(6.2, 7, 4.2, '#plain', '#lid') + octo(7, 8, 2.6, '#plain', '#plain')
els += [box([7.3, 8, 7.3], [8.7, 9.2, 8.7], '#plain'), box([2.2, 3.5, 7.3], [3, 5.5, 8.7], '#plain'), box([13, 3.5, 7.3], [13.8, 5.5, 8.7], '#plain')]
# sticks of incense, their tips glowing
for (x, z, h) in ((5.4, 6.2, 12.5), (10.4, 9.4, 11.5)):
    els.append(box([x - 0.3, 6.5, z - 0.3], [x + 0.3, h, z + 0.3], '#stick'))
    els.append(box([x - 0.35, h, z - 0.35], [x + 0.35, h + 0.6, z + 0.35], '#ember', top='#ember'))
for e in els:
    if e['faces']['up']['texture'] == '#lid': e['faces']['up']['uv'] = [0, 0, 16, 16]
model('incense_burner', {'plain': T('m_bronze_plain'), 'bronze': T('m_bronze'), 'lid': T('m_bronze_lid'), 'stick': T('m_incense_stick'), 'ember': T('m_ember'),
                         'particle': T('m_bronze')}, els)

# ---- trail marker: a dressed stone post on a mossy base, a green cap, a wooden arrow pointing on
els = [box([4, 0, 4], [12, 1.5, 12], '#mossy', top='#moss'), box([5.2, 1.5, 5.2], [10.8, 2.3, 10.8], '#stone'),
       box([6, 2.3, 6], [10, 11, 10], '#carved'), box([5.5, 11, 5.5], [10.5, 12, 10.5], '#stone'), box([6, 12, 6], [10, 12.8, 10], '#cap', top='#cap')]
els[-1]['faces']['up']['uv'] = [0, 0, 16, 16]
els += [box([10, 6.8, 7.4], [14, 9.2, 8.4], '#sign'), box([14, 7.3, 7.4], [15, 8.7, 8.4], '#sign'), box([15, 7.7, 7.4], [15.6, 8.3, 8.4], '#sign')]
for e in els[-3:]:
    e['faces']['north']['uv'] = [0, 4, 16, 12]; e['faces']['south']['uv'] = [0, 4, 16, 12]
model('trail_marker', {'mossy': T('m_mossy_stone'), 'moss': T('m_moss'), 'stone': T('m_stone'), 'carved': T('m_stone_carved'), 'cap': T('m_marker_cap'),
                       'sign': T('m_sign_arrow'), 'particle': T('m_stone')}, els)

# ---- type statues: a stepped plinth, a carved column, a gold-rimmed medallion of the type on top
def medallion(z0, z1, key):
    # a disc 8 across (x 4..12, y 8..16), its face the medallion's picture, its edges gold
    rows = ((8, 9, 6, 10), (9, 10, 5, 11), (10, 14, 4, 12), (14, 15, 5, 11), (15, 16, 6, 10))
    out = []
    for (y0, y1, x0, x1) in rows:
        e = box([x0, y0, z0], [x1, y1, z1], '#gold')
        uv = [(x0 - 4) * 2, (16 - y1) * 2, (x1 - 4) * 2, (16 - y0) * 2]
        e['faces']['north'] = fc(f'#{key}', [16 - uv[2], uv[1], 16 - uv[0], uv[3]])
        e['faces']['south'] = fc(f'#{key}', uv)
        out.append(e)
    return out
for t in TYPES:
    els = [box([1.5, 0, 1.5], [14.5, 1, 14.5], '#dark'), box([2.5, 1, 2.5], [13.5, 2.5, 13.5], '#stone'),
           box([4, 2.5, 4], [12, 6.5, 12], '#carved', top='#stone'), box([3.2, 6.5, 3.2], [12.8, 7.5, 12.8], '#stone'),
           box([5, 7.5, 6], [11, 8, 10], '#gold')]
    els += medallion(7, 9, 'medal')
    model(f'{t}_type_statue', {'dark': T('m_stone_dark'), 'stone': T('m_stone'), 'carved': T('m_stone_carved'), 'gold': T('m_gold'),
                               'medal': T(f'm_medal_{t}'), 'particle': T('m_stone')}, els)

# ---- type banners: a rod with gilded ends, the cloth hanging in three folds, a swallowtail hem
for t in TYPES:
    els = [box([0.8, 14, 14], [15.2, 15, 15], '#rod'), box([0, 13.6, 13.6], [1, 15.4, 15.4], '#gold'), box([15, 13.6, 13.6], [16, 15.4, 15.4], '#gold')]
    for (x0, x1, z) in ((2, 6, 15.05), (6, 10, 14.85), (10, 14, 15.05)):
        e = box([x0, 0.5, z], [x1, 14, z + 0.45], '#cloth')
        e['faces']['north'] = fc('#cloth', [16 - x1, 2, 16 - x0, 15.5])
        e['faces']['south'] = fc('#cloth', [x0, 2, x1, 15.5])
        e['faces']['east'] = fc('#cloth', [x1 - 0.5, 2, x1, 15.5]); e['faces']['west'] = fc('#cloth', [x0, 2, x0 + 0.5, 15.5])
        e['faces']['up'] = fc('#cloth', [x0, 2, x1, 2.5]); e['faces']['down'] = fc('#cloth', [x0, 15, x1, 15.5])
        els.append(e)
    model(f'{t}_type_banner', {'rod': T('m_post'), 'gold': T('m_gold'), 'cloth': T(f'm_cloth_{t}'), 'particle': T(f'm_cloth_{t}')}, els, cutout=True)

# ---- evolution stone crystals: a rock and five faceted shards, the tallest in the middle (pointing up; the block turns it)
for s in CRYSTAL:
    els = [box([4, 0, 4], [12, 1.5, 12], '#rock'), box([5, 1.5, 5], [11, 2.5, 11], '#rock')]
    shards = [([6.5, 1, 6.5], [9.5, 11, 9.5], None),
              ([3.2, 0.5, 6.8], [5.6, 7, 9.2], {'origin': [4.4, 1, 8], 'axis': 'z', 'angle': 22.5}),
              ([10.4, 0.5, 6.8], [12.8, 8, 9.2], {'origin': [11.6, 1, 8], 'axis': 'z', 'angle': -22.5}),
              ([6.9, 0.5, 3.2], [9.1, 6, 5.4], {'origin': [8, 1, 4.3], 'axis': 'x', 'angle': -22.5}),
              ([6.9, 0.5, 10.6], [9.1, 7.5, 12.8], {'origin': [8, 1, 11.7], 'axis': 'x', 'angle': 22.5})]
    for (f, t_, rot) in shards:
        e = box(f, t_, '#shard', top='#tip')
        for k in ('north', 'south', 'east', 'west'): e['faces'][k]['uv'] = [0, 0, 16, 16]
        e['faces']['up']['uv'] = [0, 0, 16, 16]
        if rot: e['rotation'] = rot
        els.append(e)
        # a point on it
        w = (t_[0] - f[0]) * 0.5
        cx, cz = (f[0] + t_[0]) / 2, (f[2] + t_[2]) / 2
        p = box([cx - w / 2, t_[1], cz - w / 2], [cx + w / 2, t_[1] + w, cz + w / 2], '#tip', top='#tip')
        for k in p['faces']: p['faces'][k]['uv'] = [0, 0, 16, 16]
        if rot: p['rotation'] = rot
        els.append(p)
    model(f'{s}_stone_crystal', {'rock': T('m_rock'), 'shard': T(f'm_crystal_{s}'), 'tip': T(f'm_crystal_{s}_tip'), 'particle': T(f'm_crystal_{s}')}, els, cutout=True)

# the banners' pictures in the inventory
for t in TYPES:
    json.dump({'parent': 'minecraft:item/generated', 'textures': {'layer0': T(f'{t}_type_banner_item')}}, open(f'{A}/models/item/{t}_type_banner.json', 'w'), indent=1)
print('done')
