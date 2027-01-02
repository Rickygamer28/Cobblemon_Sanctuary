# Fossil stone: one of Minecraft's own rocks with a fossil set into it (an overlay, as the grass block's), one for each of
# Cobblemon's fossils. Writes the overlays, models, blockstates, item models, loot tables, recipes and names.
import json, math, os, random
from PIL import Image

R = '/home/claude/cobblemon_sanctuary/common/src/main/resources'
A = f'{R}/assets/cobblemon_sanctuary'
D = f'{R}/data/cobblemon_sanctuary'
NS = 'cobblemon_sanctuary'

def clamp(v): return max(0, min(255, int(round(v))))
def mix(a, b, t): return tuple(a[i] + (b[i] - a[i]) * t for i in range(3))
def hexc(h): return ((h >> 16) & 255, (h >> 8) & 255, h & 255)

BONE = hexc(0xE6D5AE); BONE_L = hexc(0xFBF1D6); BONE_D = hexc(0xB39A6A); EDGE = hexc(0x5C4A34); DEEP = hexc(0x3E3124)
SHELL = hexc(0xC9A66E); SHELL_L = hexc(0xE8CC94); SHELL_D = hexc(0x8E6C3E)

def draw(mask, name, lit=BONE_L, mid=BONE, dark=BONE_D, inner=None):
    """[mask](x, y) -> True where the fossil is (or a colour); shaded with light from the top left, a dark rim round it."""
    m = [[mask(x, y) for x in range(16)] for y in range(16)]
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    def on(x, y): return 0 <= x < 16 and 0 <= y < 16 and bool(m[y][x])
    for y in range(16):
        for x in range(16):
            v = m[y][x]
            if v:
                if isinstance(v, tuple): c = v
                else:
                    # light on the upper-left edges, shade on the lower-right
                    if not on(x - 1, y) or not on(x, y - 1): c = lit
                    elif not on(x + 1, y) or not on(x, y + 1): c = dark
                    else: c = mid
                im.putpixel((x, y), tuple(clamp(k) for k in c) + (255,))
            elif any(on(x + dx, y + dy) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                # the rock worn away round it, darker
                im.putpixel((x, y), tuple(clamp(k) for k in EDGE) + (200,))
    im.save(f'{A}/textures/block/fossil_{name}.png')

def rows(pattern, colours=None):
    # a picture from text: '#' the fossil, other letters colours of their own
    p = [r.ljust(16, '.') for r in pattern]
    def f(x, y):
        ch = p[y][x] if y < len(p) else '.'
        if ch == '.': return False
        if colours and ch in colours: return colours[ch]
        return True
    return f

FOSSILS = {}

# Helix: a spiral shell
def helix(x, y):
    a = math.atan2(y - 8, x - 8); r = math.hypot(x - 8, y - 8)
    t = (a + math.pi) / (2 * math.pi)
    band = (r - t * 2.5) % 2.5
    if 0.8 < r < 6.6:
        return SHELL_D if band > 1.5 else (True if band < 1.0 else SHELL)
    return False
FOSSILS['helix'] = ('Helix Fossil Stone', helix, (SHELL_L, SHELL, SHELL_D))

# Dome: a domed shell, split into plates
def dome(x, y):
    dx, dy = x - 7.5, y - 9.5
    if dy > 2.5: return False
    if (dx / 6.2) ** 2 + (dy / 5.4) ** 2 > 1: return False
    if abs(dy - 0.5) < 0.5 and abs(dx) < 5.6: return SHELL_D
    seg = int((math.atan2(dy, dx) + math.pi) / (math.pi / 5))
    return True if seg % 2 else SHELL
FOSSILS['dome'] = ('Dome Fossil Stone', dome, (SHELL_L, SHELL, SHELL_D))

# Old Amber: a chunk of amber, an insect caught inside (body, wings, legs)
AM = hexc(0xF0A030); AM_L = hexc(0xFFD57A); AM_D = hexc(0xB86410)
def amber(x, y):
    if (x - 7.5) ** 2 / 34 + (y - 8) ** 2 / 28 > 1: return False
    if abs(x - 7.5) < 0.6 and 5 <= y <= 11: return hexc(0x4A2A0E)
    if ((x - 5.2) ** 2 / 4.5 + (y - 6.5) ** 2 / 1.4 < 1) or ((x - 9.8) ** 2 / 4.5 + (y - 6.5) ** 2 / 1.4 < 1): return hexc(0xFFE9B0)
    if y in (9, 10) and x in (5, 6, 9, 10) and (x + y) % 2 == 0: return hexc(0x5A3410)
    if (x - 4.5) ** 2 + (y - 4) ** 2 < 2: return AM_L
    return True
FOSSILS['amber'] = ('Old Amber Fossil Stone', amber, (AM_L, AM, AM_D))

# Root: a cup-shaped base, tendrils curling up out of it like petals
root = rows([
    "................", "...##......##...", "..#..#....#..#..", "..#..#....#..#..", "...#.#.##.#.#...", "....##.##.##....",
    ".....#.##.#.....", "......####......", ".......##.......", ".......##.......", "......####......", ".....#DDDD#.....",
    "....##DDDD##....", "....########....", ".....######.....", "................"], {'D': hexc(0x9C8258)})
FOSSILS['root'] = ('Root Fossil Stone', root, (BONE_L, BONE, BONE_D))

# Claw: two bold hooked claws, thick at the root, curling to a point
def claw(x, y):
    for (cx, cy, R) in ((5.2, 7.5, 3.6), (11.0, 9.0, 3.2)):
        d = math.hypot(x - cx, y - cy)
        ang = math.degrees(math.atan2(cy - y, x - cx)) % 360   # 0 to the right, 90 up
        # from the root (lower right, -30) over the top to the tip (lower left, 200)
        t = ((ang + 30) % 360) / 230
        if t <= 1:
            w = 1.9 - 1.5 * t
            if abs(d - R) < w: return True if t > 0.15 else BONE_D
    return False
FOSSILS['claw'] = ('Claw Fossil Stone', claw, (BONE_L, BONE, BONE_D))

# Skull: a thick round skull from above, eye holes and a snout
def skull(x, y):
    if (x - 7.5) ** 2 / 36 + (y - 7) ** 2 / 30 > 1 and not (5 <= x <= 10 and 11 <= y <= 14): return False
    if 4 <= x <= 5 and 7 <= y <= 8 or 10 <= x <= 11 and 7 <= y <= 8: return DEEP
    if y == 13 and x in (6, 9): return BONE_D
    return True
FOSSILS['skull'] = ('Skull Fossil Stone', skull, (BONE_L, BONE, BONE_D))

# Armor: a broad armoured face plate, ridged
def armor(x, y):
    if not (2 <= x <= 13 and 3 <= y <= 13): return False
    if y >= 11 and abs(x - 7.5) > (14 - y) * 1.8: return False
    if x in (5, 10) and 4 <= y <= 11: return BONE_D
    if y == 7 and 3 <= x <= 12: return BONE_D
    return True
FOSSILS['armor'] = ('Armor Fossil Stone', armor, (BONE_L, BONE, BONE_D))

# Cover: a piece of shell of six-sided plates
def cover(x, y):
    if (x - 7.5) ** 2 / 40 + (y - 8) ** 2 / 30 > 1: return False
    hx = (x + (y // 3) % 2 * 2) % 4
    if y % 3 == 0 or hx == 0: return SHELL_D
    return True
FOSSILS['cover'] = ('Cover Fossil Stone', cover, (SHELL_L, SHELL, SHELL_D))

# Plume: a feather
def plume(x, y):
    # the shaft runs corner to corner, barbs either side
    u = (x - y) / math.sqrt(2)
    v = (x + y - 15) / math.sqrt(2)
    if abs(u) < 0.6 and -7 < v < 7: return BONE_D
    width = 3.2 * math.sin(max(0, min(math.pi, (v + 6) / 12 * math.pi)))
    if abs(u) < width and -6 < v < 6:
        return True if int(v * 1.5 + (1 if u > 0 else 0)) % 2 else BONE
    return False
FOSSILS['plume'] = ('Plume Fossil Stone', plume, (BONE_L, BONE, BONE_D))

# Jaw: a jawbone with a row of teeth
def jaw(x, y):
    if 9 <= y <= 12 and 2 <= x <= 13 and not (y == 12 and x > 11): return True
    if 5 <= y <= 8 and 2 <= x <= 4: return True
    if y in (7, 8) and 5 <= x <= 13 and (x % 2 == 1): return BONE_L if y == 7 else True
    return False
FOSSILS['jaw'] = ('Jaw Fossil Stone', jaw, (BONE_L, BONE, BONE_D))

# Sail: a fanned sail of spines
def sail(x, y):
    if y >= 13 and 2 <= x <= 13: return True
    for k in range(6):
        ox = 3 + k * 2
        h = 4 + int(6 * math.sin((k + 0.5) / 6 * math.pi))
        if x == ox and 13 - h <= y <= 13: return True
        if 13 - h + 1 <= y <= 12 and ox < x < ox + 2 and y > 13 - h + 1: return SHELL
    return False
FOSSILS['sail'] = ('Sail Fossil Stone', sail, (BONE_L, BONE, BONE_D))

# Fossilized Bird: a bird's skull and beak, a wing bone
FOSSILS['bird'] = ('Fossilized Bird Stone', rows([
    "................", "................", "....####........", "...######.......", "..###DD##.......", "..###DD####.....",
    "..##########....", "...#########....", "....####..####..", ".....##.....###.", ".....##......##.", "....####........",
    "...##..##.......", "................", "................", "................"], {'D': DEEP}), (BONE_L, BONE, BONE_D))

# Fossilized Fish: a spine and ribs, a tail
def fish(x, y):
    if y == 8 and 2 <= x <= 12: return True
    if (x - 3) ** 2 / 4 + (y - 8) ** 2 / 6 < 1: return True
    if x in (5, 7, 9, 11) and 5 <= y <= 11 and abs(y - 8) <= 3 - (x - 5) / 4: return True
    if x >= 12 and abs(y - 8) <= x - 11: return True
    if (x, y) == (3, 7): return DEEP
    return False
FOSSILS['fish'] = ('Fossilized Fish Stone', fish, (BONE_L, BONE, BONE_D))

# Fossilized Drake: a dragon's head bone with a horn
FOSSILS['drake'] = ('Fossilized Drake Stone', rows([
    "................", ".........##.....", "........##......", ".......###......", "...########.....", "..##########....",
    "..###DD######...", "..###DD#######..", "...###########..", "....##.#.#.##...", "....#.#.#.#.....", "................",
    "................", "................", "................", "................"], {'D': DEEP}), (BONE_L, BONE, BONE_D))

# Fossilized Dino: a great leg bone and a rib
FOSSILS['dino'] = ('Fossilized Dino Stone', rows([
    "................", "..##............", ".####...........", ".#####..........", "..#####.........", "....####........",
    ".....####.......", "......####......", ".......####.....", "........#####...", ".........#####..", ".........######.",
    "..........####..", "......##........", ".....###........", "....###........."]), (BONE_L, BONE, BONE_D))

# ================================================================== everything for each
lang_path = f'{A}/lang/en_us.json'
lang = json.load(open(lang_path, encoding='utf-8'))
ITEM = {'helix': 'helix_fossil', 'dome': 'dome_fossil', 'amber': 'old_amber_fossil', 'root': 'root_fossil', 'claw': 'claw_fossil', 'skull': 'skull_fossil',
        'armor': 'armor_fossil', 'cover': 'cover_fossil', 'plume': 'plume_fossil', 'jaw': 'jaw_fossil', 'sail': 'sail_fossil',
        'bird': 'fossilized_bird', 'fish': 'fossilized_fish', 'drake': 'fossilized_drake', 'dino': 'fossilized_dino'}
# the rock each is set in: a different one for fossils that look alike (Root and Claw, Skull and Armor, Cover and Plume),
# and one that shows each fossil's colours off
BASE = {'helix': 'stone', 'dome': 'andesite', 'amber': 'dripstone_block', 'root': 'calcite', 'claw': 'tuff', 'skull': 'deepslate',
        'armor': 'diorite', 'cover': 'sandstone', 'plume': 'granite', 'jaw': 'terracotta', 'sail': 'red_sandstone', 'bird': 'smooth_basalt',
        'fish': 'packed_mud', 'drake': 'deepslate', 'dino': 'calcite'}
for key, (en, mask, (lit, mid, dark)) in FOSSILS.items():
    # (Cobblemon's own picture of the fossil, laid on one of the game's rocks)
    bid = f'{key}_fossil_block'
    rock = BASE[key]
    faces = lambda t: {f: {'texture': t, 'cullface': f} for f in ('down', 'up', 'north', 'south', 'east', 'west')}
    json.dump({'parent': 'minecraft:block/block', 'render_type': 'minecraft:cutout_mipped',
               'textures': {'particle': f'minecraft:block/{rock}', 'stone': f'minecraft:block/{rock}', 'fossil': f'cobblemon:item/fossils/{ITEM[key]}'},
               'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': faces('#stone')},
                            {'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': faces('#fossil')}]},
              open(f'{A}/models/block/{bid}.json', 'w'), indent=1)
    json.dump({'variants': {'': {'model': f'{NS}:block/{bid}'}}}, open(f'{A}/blockstates/{bid}.json', 'w'), indent=1)
    json.dump({'parent': f'{NS}:block/{bid}'}, open(f'{A}/models/item/{bid}.json', 'w'), indent=1)
    json.dump({'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': f'{NS}:{bid}'}],
                                                    'conditions': [{'condition': 'minecraft:survives_explosion'}]}]},
              open(f'{D}/loot_table/blocks/{bid}.json', 'w'), indent=1)
    json.dump({'type': 'minecraft:crafting_shaped', 'category': 'building', 'pattern': ['SSS', 'SFS', 'SSS'],
               'key': {'S': {'item': f'minecraft:{rock}'}, 'F': {'item': f'cobblemon:{ITEM[key]}'}}, 'result': {'id': f'{NS}:{bid}', 'count': 8}},
              open(f'{D}/recipe/{bid}.json', 'w'), indent=1)
    lang[f'block.{NS}.{bid}'] = en
json.dump(lang, open(lang_path, 'w', encoding='utf-8'), indent=2, ensure_ascii=False)
# (the old stand-alone fossil textures, and drawings of our own: Cobblemon's pictures are used now)
for old in ['helix_fossil_block', 'dome_fossil_block'] + [f'fossil_{k}' for k in FOSSILS]:
    f = f'{A}/textures/block/{old}.png'
    if os.path.exists(f): os.remove(f)
# mining with a pickaxe
tag = f'{R}/data/minecraft/tags/block/mineable/pickaxe.json'
t = json.load(open(tag))
for key in FOSSILS:
    v = f'{NS}:{key}_fossil_block'
    if v not in t['values']: t['values'].append(v)
json.dump(t, open(tag, 'w'), indent=1)
print(len(FOSSILS), 'fossils:', ' '.join(f'{k}_fossil_block' for k in FOSSILS))
