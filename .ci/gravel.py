#!/usr/bin/env python3
"""Download the newest Gravelmon (any release channel) for a loader, with everything it requires, into a mods folder.

usage: gravel.py <loader> <mods dir> <report dir> [Modrinth projects, Gravelmon's by default]
Cobblemon, the Kotlin language mod and Fabric API are already there, so they're skipped.
Writes <report dir>/<loader>-versions.txt, and a look inside Gravelmon's and Gravel's Extended Battles' jars.
"""
import json, os, re, sys, urllib.parse, urllib.request, zipfile

loader, mods, out = sys.argv[1], sys.argv[2], sys.argv[3]
os.makedirs(out, exist_ok=True)
API = "https://api.modrinth.com/v2"
SKIP = {"cobblemon", "MdwFAVRL", "kotlin-for-forge", "ordsPcFz", "fabric-language-kotlin", "Ha28R6CL", "fabric-api", "P7dR8mSH"}
done, lines = set(), []


def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "Rickygamer28/Cobblemon_Sanctuary CI"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


def newest(project):
    q = urllib.parse.urlencode({"loaders": f'["{loader}"]', "game_versions": '["1.21.1"]'})
    vs = get(f"{API}/project/{project}/version?{q}")
    return vs[0] if vs else None


def fetch(project, why):
    if project in done or project in SKIP:
        return
    done.add(project)
    v = newest(project)
    if v is None:
        lines.append(f"{project}: NO {loader} 1.21.1 BUILD (needed by {why})")
        return
    slug = get(f"{API}/project/{project}").get("slug", project)
    if slug in SKIP or (slug != project and slug in done):
        return
    done.add(slug)
    f = next((f for f in v["files"] if f.get("primary")), v["files"][0])
    path = os.path.join(mods, f"{slug}.jar")
    urllib.request.urlretrieve(f["url"], path)
    lines.append(f"{slug}: {v['version_number']} ({v['version_type']}, {v['date_published'][:10]}) needed by {why}; deps " +
                 ", ".join(f"{d.get('project_id')}:{d['dependency_type']}" for d in v.get("dependencies", [])))
    for d in v.get("dependencies", []):
        if d["dependency_type"] == "required" and d.get("project_id"):
            fetch(d["project_id"], slug)


for p in (sys.argv[4:] or ["gravelmon", "gravels-extended-battles", "cobblemon-mega-showdown"]):
    try:
        fetch(p, "the test")
    except Exception as e:
        lines.append(f"{p}: FAILED {e}")
open(os.path.join(out, f"{loader}-versions.txt"), "w").write("\n".join(lines) + "\n")

# a look inside: the files, the declared dependencies, and the web addresses and settings the code mentions
for slug in ["gravelmon", "gravels-extended-battles"]:
    jar = os.path.join(mods, f"{slug}.jar")
    if not os.path.exists(jar):
        continue
    with zipfile.ZipFile(jar) as z:
        names = z.namelist()
        rep = [f"{len(names)} files"]
        dirs = {}
        for n in names:
            d = "/".join(n.split("/")[:4])
            dirs[d] = dirs.get(d, 0) + 1
        rep += [f"  {c:6d} {d}" for d, c in sorted(dirs.items(), key=lambda x: -x[1])[:60]]
        for meta in ["META-INF/neoforge.mods.toml", "fabric.mod.json"]:
            if meta in names:
                rep += [f"== {meta}", z.read(meta).decode("utf-8", "replace")]
        found = set()
        for n in names:
            if not n.endswith(".class"):
                continue
            data = z.read(n)
            for m in re.findall(rb"[\x20-\x7e]{6,}", data):
                t = m.decode()
                if re.search(r"https?://|GMS\d|selection|onDemand|ondemand|packDir|pack\b|\.zip|api/", t, re.I) and len(t) < 300:
                    found.add(f"{n.rsplit('/', 1)[-1]}: {t}")
        rep += ["== strings"] + sorted(found)[:600]
    open(os.path.join(out, f"{loader}-{slug}-inside.txt"), "w").write("\n".join(rep) + "\n")
