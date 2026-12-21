#!/usr/bin/env python3
"""One-off: upload Christmas World Pack 1.6.0. Tags only Minecraft version + loader
(CurseForge refuses environment tags on modpacks)."""
import json, os, re, sys, glob
sys.path.insert(0, ".github/actions/curseforge-upload")
import upload

PROJECT = "1776840"
token = os.environ["CURSEFORGE_TOKEN"].strip()
versions = upload.request(token, "/game/versions")
types = {t["id"]: t for t in upload.request(token, "/game/version-types")}

def find(name, check):
    for v in versions:
        if v["name"] == name and check(types.get(v["gameVersionTypeID"], {}).get("slug", "")):
            return v["id"]
    upload.fail(f"no game version {name}")

notes = """**New in 1.6.0**

- New: Minecraft 26.4.1 on NeoForge and Forge, and Minecraft 26.4 on Forge
- Back on Minecraft 26.4: Serene Seasons with the midwinter start, JourneyMap, and on Fabric also AppleSkin, AmbientSounds and Towns and Towers
- JEI is back on Fabric 26.4.1, and Serene Seasons joins NeoForge 26.4.1
- NeoForge 26.4 moves to the newest NeoForge 26.4 beta: the MyCelium mods that crashed on newer NeoForge betas are fixed
- All MyCelium mods updated (Mycel 1.9.2, Better Pets 1.7.5, Christmas Presents 1.3.4, Snowman 1.3.4, Dark Mode 1.5.2 and more), plus newer JEI, Jade, Balm, GraveStone, Sophisticated Backpacks, Particular and others
- Newer Forge for 26.1.2, 26.2 and 26.3"""
dry = os.environ.get("DRY_RUN") == "true"
files = sorted(glob.glob("christmas-pack/*.zip"))
if len(files) != 15:
    upload.fail(f"expected 15 zips, found {len(files)}")
for path in files:
    m = re.search(r"-1\.6\.0-([\d.]+)-(Fabric|NeoForge|Forge)\.zip$", path)
    mc, loader = m.group(1), m.group(2)
    meta = {
        "changelog": notes, "changelogType": "markdown",
        "displayName": f"Christmas World Pack 1.6.0 ({loader}, {mc})",
        "gameVersions": [find(mc, lambda s: s.startswith("minecraft-")),
                         find(loader, lambda s: s == "modloader")],
        "releaseType": "release",
    }
    if dry:
        print(path, json.dumps(meta)); continue
    body, ctype = upload.multipart(meta, path)
    body = body.replace(b"Content-Type: application/java-archive", b"Content-Type: application/zip")
    r = upload.request(token, f"/projects/{PROJECT}/upload-file", body, ctype)
    print(f"Uploaded {os.path.basename(path)} as file {r.get('id')}")
