#!/usr/bin/env python3
"""Release-day switch for a new Minecraft line (written for 26.4, Fabric on day one).

Turns the release-candidate setup on the mc-<line> branches into release builds, in Mycel and
every mod next to it (the folders beside MyCel-Lib that have mc/<line>.properties and a git
remote). Nothing is committed, tagged or pushed: review with git diff, build, then release.

  python3 scripts/line_release.py --line 26.4 --mycel 1.8.0           # show what would change
  python3 scripts/line_release.py --line 26.4 --mycel 1.8.0 --apply   # write it

What it does:
  * looks up the released Minecraft version (Mojang), NeoForm and Fabric API for the line;
  * Mycel: mc/<line>.properties on the release versions, version=<mycel>, CHANGELOG
    [Unreleased] becomes [<mycel>] - today, Mycel.VERSION;
  * each mod: the same mc/<line>.properties swap, Mycel <mycel> from JitPack for every line
    (the mavenLocal block in buildSrc goes), next minor version in gradle.properties, the code
    and CHANGELOG (a section saying which loaders the new line has).
Afterwards: build (./gradlew build -Pmc=<line> and the default line), release Mycel and wait for
JitPack's <mycel> and <mycel>-<line> builds, then the mods. See the summary it prints.
"""
import argparse
import datetime
import json
import os
import re
import subprocess
import sys
import urllib.request

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
MYCEL_DIR = os.path.join(ROOT, "MyCelium")
LOADER_NAMES = {"fabric": "Fabric", "forge": "Forge", "neoforge": "NeoForge"}


def fetch(url):
    with urllib.request.urlopen(url, timeout=30) as response:
        return response.read().decode("utf-8")


def maven_versions(metadata_url):
    return re.findall(r"<version>([^<]+)</version>", fetch(metadata_url))


def lookup(line):
    manifest = json.loads(fetch("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))
    released = [v["id"] for v in manifest["versions"]
                if v["type"] == "release" and (v["id"] == line or v["id"].startswith(line + "."))]
    if not released:
        sys.exit(f"Minecraft {line} is not released yet (newest: {manifest['latest']}).")
    minecraft = released[0]
    neoform = [v for v in maven_versions("https://maven.neoforged.net/releases/net/neoforged/neoform/maven-metadata.xml")
               if re.fullmatch(rf"{re.escape(minecraft)}-\d+", v)]
    fabric_api = [v for v in maven_versions("https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/maven-metadata.xml")
                  if v.endswith(f"+{line}")]
    if not neoform:
        sys.exit(f"No NeoForm build for {minecraft} yet.")
    if not fabric_api:
        sys.exit(f"No Fabric API for {line} yet.")
    return {"minecraft_version": minecraft, "neo_form_version": neoform[-1], "fabric_version": fabric_api[-1]}


class Repo:
    def __init__(self, folder, apply):
        self.folder, self.apply, self.changes = folder, apply, []

    def path(self, name):
        return os.path.join(self.folder, name)

    def read(self, name):
        with open(self.path(name), encoding="utf-8") as f:
            return f.read()

    def write(self, name, old, new):
        if old == new:
            return
        self.changes.append(name)
        if self.apply:
            with open(self.path(name), "w", encoding="utf-8") as f:
                f.write(new)


def set_prop(text, key, value):
    if re.search(rf"^{key}=", text, flags=re.M):
        return re.sub(rf"^{key}=.*$", f"{key}={value}", text, flags=re.M)
    return text.rstrip("\n") + f"\n{key}={value}\n"


def drop_prop(text, key):
    return re.sub(rf"^{key}=.*\n?", "", text, flags=re.M)


def line_properties(repo, line, versions, is_mycel):
    name = f"mc/{line}.properties"
    old = repo.read(name)
    text = old
    for key, value in versions.items():
        text = set_prop(text, key, value)
    # "~<line>" (the default) is right once the line is released; the override only let the
    # release candidates in.
    text = drop_prop(text, "fabric_minecraft")
    if not is_mycel:
        # Mycel now comes from JitPack like every other line (gradle.properties + "-<line>").
        text = drop_prop(text, "mycel_version")
        text = drop_prop(text, "mycel_coordinates")
    # The header described the pre-release setup.
    body = [l for l in text.splitlines() if not l.startswith("#")]
    loaders = re.search(r"^loaders=(.*)$", text, flags=re.M)
    header = [f"# Minecraft {line} build: ./gradlew build -Pmc={line}. Overrides gradle.properties."]
    if loaders:
        header.append(f"# Only {loaders.group(1)} for now: when NeoForge/Forge support {line}, add their versions")
        header.append("# (neoforge_version, forge_version) and drop loaders=; CI picks it up from here.")
    text = "\n".join(header + body) + "\n"
    repo.write(name, old, text)
    return loaders.group(1).split(",") if loaders else list(LOADER_NAMES)


def next_minor(version):
    major, minor, _ = (int(p) for p in version.split("."))
    return f"{major}.{minor + 1}.0"


def changelog(repo, version, entry, line, loaders_text):
    old = repo.read("CHANGELOG.md")
    text = old
    today = datetime.date.today().isoformat()
    # The intro names the supported lines.
    text = re.sub(r"(\d+\.\d+), (\d+\.\d+) and (\d+\.\d+)(?=\s*\()",
                  lambda m: f"{line} ({loaders_text} only for now), {m.group(0)}" if line not in m.group(0) else m.group(0),
                  text, count=1)
    first_heading = re.search(r"^## \[([^\]]+)\]", text, flags=re.M)
    if f"## [{version}]" in text:
        pass
    elif first_heading and first_heading.group(1) == "Unreleased":
        # Only an [Unreleased] above every release is unreleased work; it joins this version.
        text = text.replace("## [Unreleased]\n", f"## [{version}] - {today}\n\n{entry}", 1)
    else:
        first = text.index("\n## [") + 1
        text = text[:first] + f"## [{version}] - {today}\n\n{entry}\n" + text[first:]
    repo.write("CHANGELOG.md", old, text)


def mod_code_version(repo, old_version, new_version):
    hits = subprocess.run(["grep", "-rl", "ModMetadata.builder(", repo.path("common/src/main/java")],
                          capture_output=True, text=True).stdout.splitlines()
    if len(hits) != 1:
        return f"ModMetadata.builder( found in {len(hits)} files; set the version by hand"
    name = os.path.relpath(hits[0], repo.folder)
    old = repo.read(name)
    if old.count(f'"{old_version}"') != 1:
        return f'{name} has "{old_version}" {old.count(chr(34) + old_version + chr(34))} times; set it by hand'
    repo.write(name, old, old.replace(f'"{old_version}"', f'"{new_version}"'))
    return None


def drop_maven_local(repo):
    name = "buildSrc/src/main/groovy/modloader-common.gradle"
    old = repo.read(name)
    text = re.sub(r"    // A Mycel build published locally[^\n]*\n    mavenLocal \{\n.*?\n    \}\n", "", old, flags=re.S)
    repo.write(name, old, text)


WIKI_DIR = os.path.join(ROOT, "MyCelium Web")


def wiki(apply, line, loaders, fabric_api, fabric_loader):
    """mods.json "minecraft" gets the line (partial while not on every loader), the getting-started
    table a row; sync_mods.py then rewrites every page. Mod versions follow later through
    bump_versions.py, once each release workflow has finished."""
    changes = []
    path = os.path.join(WIKI_DIR, "public", "mods.json")
    with open(path, encoding="utf-8") as f:
        old = f.read()
    data = json.loads(old)
    mc = data.setdefault("minecraft", {"lines": [], "partial": {}})
    if line not in mc["lines"]:
        mc["lines"].insert(0, line)
    partial = mc.setdefault("partial", {})
    if len(loaders) < 3:
        partial[line] = " and ".join(LOADER_NAMES[l] for l in loaders)
    else:
        partial.pop(line, None)
    new = json.dumps(data, indent=2, ensure_ascii=False) + "\n"
    if new != old:
        changes.append("public/mods.json")
        if apply:
            with open(path, "w", encoding="utf-8") as f:
                f.write(new)

    path = os.path.join(WIKI_DIR, "public", "getting-started.html")
    with open(path, encoding="utf-8") as f:
        old = f.read()
    header = "<tr><th>Minecraft</th><th>Fabric</th><th>Forge</th><th>NeoForge</th></tr>\n"
    if f"<tr><td>{line}</td>" not in old and header in old:
        cells = {"fabric": f"Fabric Loader {fabric_loader}+, Fabric API {fabric_api}+",
                 "forge": "Coming soon", "neoforge": "Coming soon"}
        row = f"    <tr><td>{line}</td><td>{cells['fabric']}</td><td>{cells['forge']}</td><td>{cells['neoforge']}</td></tr>\n"
        changes.append("public/getting-started.html (new row; fill in Forge/NeoForge when they ship)")
        if apply:
            with open(path, "w", encoding="utf-8") as f:
                f.write(old.replace(header, header + row, 1))
    if apply and changes:
        subprocess.run([sys.executable, "scripts/sync_mods.py"], cwd=WIKI_DIR, check=True)
    print(f"\nWiki: {', '.join(changes) or 'nothing to change'}")


def display_name(gradle_properties, folder):
    """The name the wiki uses (mods.json, by mod_id), else mod_name, else the folder."""
    mod_id = re.search(r"^mod_id=(.*)$", gradle_properties, flags=re.M)
    try:
        with open(os.path.join(WIKI_DIR, "public", "mods.json"), encoding="utf-8") as f:
            names = {m["id"]: m["name"] for m in json.load(f)["mods"]}
        if mod_id and mod_id.group(1).strip() in names:
            return names[mod_id.group(1).strip()]
    except (OSError, KeyError, ValueError):
        pass
    mod_name = re.search(r"^mod_name=(.*)$", gradle_properties, flags=re.M)
    return mod_name.group(1).strip() if mod_name else folder


def announcement(line, loaders_text, mycel, released):
    """One Discord post for the whole wave (per-release posts are off: ANNOUNCE_RELEASES=false)."""
    names = "\n".join(f"- {name} {version}" for name, version in released)
    return (f"**Minecraft {line} is here, and so are our mods.**\n\n"
            f"Every MyCelium mod now runs on Minecraft {line} ({loaders_text} today; "
            f"the other loaders follow as soon as they support {line}). Grab Mycel {mycel} with them.\n\n"
            f"{names}\n\nAll downloads: https://mycelium-gg.org\n"
            f"Docs: https://wiki.mycelium-gg.org\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--line", required=True)
    parser.add_argument("--mycel", required=True, help="the Mycel version the mods need, e.g. 1.8.0")
    parser.add_argument("--apply", action="store_true", help="write the changes (default: only show them)")
    parser.add_argument("--versions", help="rehearsal only: skip the lookup, e.g. "
                        "minecraft_version=26.4-rc-1,neo_form_version=26.4-rc-1-1,fabric_version=0.169.1+26.4")
    args = parser.parse_args()

    versions = dict(p.split("=", 1) for p in args.versions.split(",")) if args.versions else lookup(args.line)
    print("Release versions:", ", ".join(f"{k}={v}" for k, v in versions.items()))
    problems = []

    mycel = Repo(MYCEL_DIR, args.apply)
    loaders = line_properties(mycel, args.line, versions, True)
    loaders_text = " and ".join(LOADER_NAMES[l.strip()] for l in loaders)
    gp = mycel.read("gradle.properties")
    mycel.write("gradle.properties", gp, set_prop(gp, "version", args.mycel))
    java = mycel.read("common/src/main/java/my/celium/org/Mycel.java")
    mycel.write("common/src/main/java/my/celium/org/Mycel.java", java,
                re.sub(r'(VERSION = ")[^"]+(")', rf"\g<1>{args.mycel}\2", java))
    cl = mycel.read("CHANGELOG.md")
    if f"## [{args.mycel}]" not in cl:
        mycel.write("CHANGELOG.md", cl, cl.replace("## [Unreleased]", f"## [{args.mycel}] - {datetime.date.today().isoformat()}", 1))
    print(f"\nMyCel-Lib -> {args.mycel}: {', '.join(mycel.changes) or 'nothing to change'}")

    entry = (f"### Added\n- Minecraft {args.line} support on {loaders_text}. "
             + (f"{' and '.join(LOADER_NAMES[l] for l in LOADER_NAMES if l not in loaders)} follow as soon as they support {args.line}.\n"
                if len(loaders) < 3 else "\n")
             + f"\n### Changed\n- Requires Mycel {args.mycel} or newer.\n")
    released = []
    for name in sorted(os.listdir(ROOT)):
        folder = os.path.join(ROOT, name)
        if folder == MYCEL_DIR or not os.path.isfile(os.path.join(folder, "mc", f"{args.line}.properties")):
            continue
        remote = subprocess.run(["git", "-C", folder, "remote"], capture_output=True, text=True).stdout.strip()
        if not remote:
            print(f"\n{name}: skipped (no GitHub repo yet, never released)")
            continue
        repo = Repo(folder, args.apply)
        line_properties(repo, args.line, versions, False)
        gp = repo.read("gradle.properties")
        old_version = re.search(r"^version=(.*)$", gp, flags=re.M).group(1).strip()
        new_version = next_minor(old_version)
        text = set_prop(gp, "version", new_version)
        text = set_prop(text, "mycel_version", args.mycel)
        text = set_prop(text, "mycel_coordinates", f"com.github.MyCelium-GG:MyCel-Lib:{args.mycel}")
        repo.write("gradle.properties", gp, text)
        problem = mod_code_version(repo, old_version, new_version)
        if problem:
            problems.append(f"{name}: {problem}")
        changelog(repo, new_version, entry, args.line, loaders_text)
        drop_maven_local(repo)
        released.append((display_name(text, name), new_version))
        print(f"\n{name} {old_version} -> {new_version}: {', '.join(repo.changes) or 'nothing to change'}")

    line_props = mycel.read(f"mc/{args.line}.properties") if not args.apply else open(
        os.path.join(MYCEL_DIR, "mc", f"{args.line}.properties"), encoding="utf-8").read()
    fabric_loader = re.search(r"^fabric_loader_version=(.*)$", line_props, flags=re.M)
    wiki(args.apply, args.line, loaders, versions["fabric_version"],
         fabric_loader.group(1).strip() if fabric_loader else "0.20.1")

    post = announcement(args.line, loaders_text, args.mycel, released)
    print("\nCombined Discord post:\n" + post)
    if args.apply:
        with open(os.path.join(ROOT, f"announcement-{args.line}.md"), "w", encoding="utf-8") as f:
            f.write(post)

    for problem in problems:
        print("PROBLEM:", problem)
    if not args.apply:
        print("\nNothing written (dry run). Add --apply to write.")
    else:
        print(f"""
Next:
  0. Per-mod Discord posts off for the wave: gh variable set ANNOUNCE_RELEASES --org MyCelium-GG --body false
     (back on afterwards: --body true). The combined post is in announcement-{args.line}.md.
  1. Build: in each repo ./gradlew build -Pmc={args.line} and ./gradlew build (Mycel: all lines).
     Mixins against the released game: python3 MyCelium/scripts/check_mixins.py --line {args.line}
       --jar ~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-deobf/<version>/*.jar <mods>
  2. Merge mc-{args.line} into main in MyCel-Lib, move the shared actions' v1 tag, tag {args.mycel}.
  3. Wait for JitPack: com.github.MyCelium-GG:MyCel-Lib:{args.mycel} and :{args.mycel}-{args.line}.
  4. Mods: review CHANGELOG wording, merge mc-{args.line} into main, tag the new versions.
  5. Wiki (already rewritten here, not deployed): when the releases are done, bump_versions.py,
     sync_mods.py, check getting-started.html's new row, deploy.""")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
