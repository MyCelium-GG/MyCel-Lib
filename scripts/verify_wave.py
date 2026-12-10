#!/usr/bin/env python3
"""Checks a finished release wave from the outside, the way players and modpack makers see it.

  python3 scripts/verify_wave.py --line 26.4 --mycel 1.8.0

For Mycel and every mod in release_wave.json: the GitHub release of the version on main exists
and has jars; CurseForge (through cfwidget, up to an hour behind) lists a file for that version
with the new Minecraft version. Then JitPack's Mycel builds, the wiki's mods.json (the line and
each mod's version) and the home page. Read-only. Exit code 1 when anything is missing.
"""
import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
CONFIG = json.load(open(os.path.join(HERE, "release_wave.json"), encoding="utf-8"))
OWNER, MYCEL_REPO, MODS = CONFIG["owner"], CONFIG["mycel"], CONFIG["mods"]
TOKEN = os.environ.get("GH_TOKEN", "")
UA = "MyCelium-verify-wave/1.0 (+https://wiki.mycelium-gg.org)"


def get(url, github=False):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    if github and TOKEN:
        req.add_header("Authorization", f"Bearer {TOKEN}")
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.status, r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, ""
    except (urllib.error.URLError, TimeoutError) as e:
        return 0, str(e)


def props(repo, ref="main"):
    status, text = get(f"https://raw.githubusercontent.com/{OWNER}/{repo}/{ref}/gradle.properties", True)
    return dict(re.findall(r"^([\w.]+)=(.*)$", text, flags=re.M)) if status == 200 else {}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--line", required=True)
    parser.add_argument("--mycel", required=True)
    args = parser.parse_args()
    problems, rows = [], []

    status, text = get("https://wiki.mycelium-gg.org/mods.json")
    wiki = json.loads(text) if status == 200 else {}
    wiki_versions = {m["id"]: m.get("version") for m in wiki.get("mods", [])}
    cf_ids = {m["id"]: m.get("curseforgeId") or m.get("curseforge_id") for m in wiki.get("mods", [])}
    cf_ids["mycel"] = (wiki.get("mycel") or {}).get("curseforgeId") or 1726210

    targets = [("Mycel", MYCEL_REPO, args.mycel, "mycel")]
    for folder, repo in MODS.items():
        p = props(repo)
        targets.append((folder, repo, p.get("version", "?").strip(), p.get("mod_id", "").strip()))

    for name, repo, version, mod_id in targets:
        status, text = get(f"https://api.github.com/repos/{OWNER}/{repo}/releases/tags/{version}", True)
        jars = [a["name"] for a in json.loads(text).get("assets", []) if a["name"].endswith(".jar")] if status == 200 else []
        gh = f"{len(jars)} jars" if jars else "MISSING"
        if not jars:
            problems.append(f"{name} {version}: no GitHub release with jars")
        cf = "?"
        cf_id = cf_ids.get(mod_id)
        if cf_id:
            status, text = get(f"https://api.cfwidget.com/{cf_id}")
            files = json.loads(text).get("files", []) if status == 200 else []
            ours = [f for f in files if version in f.get("display", "") + f.get("name", "")]
            on_line = [f for f in ours if any(v == args.line or v.startswith(args.line + ".") for v in f.get("versions", []))]
            cf = f"{len(on_line)} for {args.line}" if on_line else ("no file yet (cfwidget lags up to 1 h)" if not ours else f"files but none for {args.line}")
            if not on_line:
                problems.append(f"{name} {version}: CurseForge {cf}")
        wv = wiki_versions.get(mod_id)
        rows.append(f"{name:24} {version:8} GitHub: {gh:9} CurseForge: {cf:38} wiki: {wv or '-'}")
        if mod_id != "mycel" and wv and wv != version:
            problems.append(f"{name}: wiki says {wv}, released {version}")

    lines = wiki.get("minecraft", {}).get("lines", [])
    if args.line not in lines:
        problems.append(f"wiki mods.json has no Minecraft {args.line} (lines: {lines})")
    status, text = get(f"https://raw.githubusercontent.com/{OWNER}/{MYCEL_REPO}/{args.mycel}/gradle.properties", True)
    tags = [args.mycel] + [f"{args.mycel}-{l}" for l in ("26.1", "26.2", args.line)]
    for tag in tags:
        status, text = get(f"https://jitpack.io/api/builds/com.github.{OWNER}/{MYCEL_REPO}/{tag}")
        state = json.loads(text).get("status", "?") if status == 200 else f"HTTP {status}"
        rows.append(f"JitPack {tag:16} {state}")
        if str(state).lower() != "ok":
            problems.append(f"JitPack {tag}: {state}")
    status, text = get("https://mycelium-gg.org/")
    shows = f"Minecraft {args.line}" in text or f"{args.line} (" in text
    rows.append(f"Home page lists {args.line}: {'yes' if shows else 'NO'}")
    if not shows:
        problems.append(f"home page does not list {args.line} yet (it rebuilds every 3 h, or run its deploy)")

    print("\n".join(rows))
    print("\n" + ("All good." if not problems else "Problems:\n- " + "\n- ".join(problems)))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
