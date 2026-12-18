#!/usr/bin/env python3
"""Lists a Minecraft hotfix (e.g. 26.4.1) on CurseForge for loaders whose jars already run on it.

A hotfix like 26.4.1 needs no new code: the 26.4 jars declare [26.4,26.5) / "~26.4" and load on
it. CurseForge and its app only offer a file for the game versions it is tagged with, so Mycel
and every mod get a patch release whose files for those loaders also list the hotfix.
.github/workflows/patch-release.yml runs this (started by hand with line, minecraft and loaders);
it reuses loader_wave.py's machinery, status file status/patch-<minecraft>.json on wave-status:

  1. wait     until CurseForge knows the game version.
  2. mycel    Mycel's main: minecraft_versions_<loader>=<line> <minecraft> in mc/<line>.properties
              (the shared curseforge-upload action reads it, so the action's v1 tag is moved to
              main first when v1 does not know it yet), next patch version, built on every line,
              pushed, tagged; then its release run, per-line tags and JitPack.
  3. mods     each mod: the same property, the new Mycel, next patch version, built on the line
              and the default line, pushed and tagged. A mod that fails is held back.
  4. finish   release runs watched (failed jobs re-run), one Discord post, wiki versions bumped.

Rehearsal (builds, pushes nothing): --rehearse
"""
import argparse
import datetime
import glob
import json
import os
import re
import sys
import time
import traceback

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from release_wave import BOT, MODS, MYCEL_REPO, OWNER, TOKEN, WIKI_REPO, Halt, api, http, log, report, run  # noqa: E402
from line_release import LOADER_NAMES, set_prop  # noqa: E402
import loader_wave  # noqa: E402
from loader_wave import LoaderWave, next_patch, props  # noqa: E402

MAX_CRASHES = 5
KEY = "hotfix"  # the one entry in the status file's "loaders"


class PatchWave(LoaderWave):
    def __init__(self, args):
        args.rehearse = ""
        super().__init__(args)
        self.minecraft = args.minecraft
        self.loaders = [l.strip() for l in args.loaders.split(",") if l.strip()]
        if not self.loaders or any(l not in LOADER_NAMES for l in self.loaders):
            sys.exit(f"bad --loaders {args.loaders}")
        if not self.minecraft.startswith(self.line + "."):
            sys.exit(f"{self.minecraft} is not a hotfix of {self.line}")
        self.dry = args.dry
        self.status.dry = self.dry
        self.skip_mycel = args.skip_mycel
        suffix = "" if self.loaders == ["fabric"] else "-" + "-".join(self.loaders)
        self.status.path = f"status/patch-{self.minecraft}{suffix}.json"
        self.names = " and ".join(LOADER_NAMES[l] for l in self.loaders)
        self.subject = f"Minecraft {self.minecraft} on {self.names}"

    # ---- 1. CurseForge has to know the version

    def available(self, loader):
        token = os.environ.get("CURSEFORGE_TOKEN")
        if not token:
            raise Halt("CURSEFORGE_TOKEN is not set: cannot tell whether CurseForge knows the version")
        headers = {"X-Api-Token": token}
        s1, versions, _ = http("https://minecraft.curseforge.com/api/game/versions", headers=headers)
        s2, types, _ = http("https://minecraft.curseforge.com/api/game/version-types", headers=headers)
        if s1 != 200 or s2 != 200:
            return None, f"CurseForge answered HTTP {s1}/{s2}"
        mc_types = {t["id"] for t in json.loads(types) if t.get("slug", "").startswith("minecraft-")}
        if not any(v["name"] == self.minecraft and v["gameVersionTypeID"] in mc_types for v in json.loads(versions)):
            return None, f"CurseForge has no game version {self.minecraft} yet"
        return self.minecraft, None

    # ---- editing a checkout

    def list_hotfix(self, path):
        """minecraft_versions_<loader>=<line> <minecraft> in mc/<line>.properties. False: already there."""
        name = os.path.join(path, "mc", f"{self.line}.properties")
        old = open(name, encoding="utf-8").read()
        text = old
        for loader in self.loaders:
            key = f"minecraft_versions_{loader}"
            have = props(text).get(key, "").split() or [self.line]
            if self.minecraft not in have:
                have.append(self.minecraft)
            text = set_prop(text, key, " ".join(have))
        if text == old:
            return False
        if "minecraft_versions_" not in old:
            text = text.rstrip("\n") + "\n"
            text = text.replace(f"\nminecraft_versions_{self.loaders[0]}=",
                                f"\n# CurseForge game versions for these loaders' files (hotfixes they already run on).\n"
                                f"minecraft_versions_{self.loaders[0]}=", 1)
        with open(name, "w", encoding="utf-8") as f:
            f.write(text)
        return True

    def last_subject(self, path):
        return run(["git", "log", "-1", "--format=%s"], cwd=path, quiet=True).stdout.strip()

    def tag_current(self, path, repo):
        current = props(open(os.path.join(path, "gradle.properties"), encoding="utf-8").read())["version"].strip()
        if f"refs/tags/{current}" not in self.refs(repo):
            run(["git", "tag", current], cwd=path)
            run(["git", "push", "-q", "origin", f"refs/tags/{current}"], cwd=path)
        return current

    def move_v1(self, path):
        """The shared curseforge-upload action at v1 must read minecraft_versions_<loader>."""
        run(["git", "fetch", "-q", "origin", "refs/tags/v1:refs/tags/v1"], cwd=path, check=False)
        shown = run(["git", "show", "v1:.github/actions/curseforge-upload/action.yml"], cwd=path, check=False, quiet=True)
        if "minecraft_versions_$loader" in shown.stdout:
            return
        changed = run(["git", "diff", "--name-only", "v1", "HEAD", "--", ".github/actions"], cwd=path, quiet=True).stdout.split()
        if any(not f.startswith(".github/actions/curseforge-upload/") for f in changed):
            raise Halt(f"moving v1 would also change other shared actions: {', '.join(changed)}; check by hand")
        if self.dry:
            log("would move v1 to main")
            return
        run(["git", "tag", "-f", "v1", "HEAD"], cwd=path)
        run(["git", "push", "-q", "-f", "origin", "refs/tags/v1"], cwd=path)
        report("Moved the shared actions' v1 tag to main (curseforge-upload reads minecraft_versions_<loader>).")

    # ---- 2. Mycel

    def prepare_mycel(self, loader, entry):
        path = self.clone(MYCEL_REPO, "MyCelium")
        self.move_v1(path)
        gp = open(os.path.join(path, "gradle.properties"), encoding="utf-8").read()
        current = props(gp)["version"].strip()
        if self.skip_mycel:
            # Mycel's universal jar already lists the hotfix (a file for several loaders gets every
            # version any of them lists): the mods keep the current Mycel.
            entry["mycel"] = current
            entry["phase"] = "mycel-release"
            self.note(entry, f"Mycel {current} already lists {self.minecraft}; no Mycel release")
            return
        if self.last_subject(path).startswith(self.subject) and not self.dry:
            entry["mycel"] = self.tag_current(path, MYCEL_REPO)
            entry["phase"] = "mycel-release"
            self.note(entry, f"Mycel {entry['mycel']} is tagged; its release is running")
            return
        if not self.list_hotfix(path):
            raise Halt(f"Mycel's mc/{self.line}.properties already lists {self.minecraft}, but not from this wave")
        version = next_patch(current)
        with open(os.path.join(path, "gradle.properties"), "w", encoding="utf-8") as f:
            f.write(set_prop(gp, "version", version))
        java = os.path.join(path, "common/src/main/java/my/celium/org/Mycel.java")
        code = open(java, encoding="utf-8").read()
        with open(java, "w", encoding="utf-8") as f:
            f.write(re.sub(r'(VERSION = ")[^"]+(")', rf"\g<1>{version}\2", code))
        self.changelog(path, version, f"### Changed\n- Listed for Minecraft {self.minecraft} on CurseForge: the "
                       f"{self.line} jar runs on it unchanged ({self.names} support {self.minecraft} so far).\n")
        lines = sorted(os.path.basename(p)[:-11] for p in glob.glob(os.path.join(path, "mc", "*.properties")))
        problem = self.build(path) or self.build(path, lines=lines)
        if problem:
            raise Halt(f"Mycel does not build: {problem}")
        entry["mycel"] = version
        if self.dry:
            run(["./gradlew", ":universal:publishToMavenLocal", "--no-daemon", "-q", f"-Pmc={self.line}",
                 f"-Pversion={version}-{self.line}"], cwd=path)
            run(["./gradlew", ":universal:publishToMavenLocal", "--no-daemon", "-q", f"-Pversion={version}"], cwd=path,
                check=False)
            return
        run(["git", "add", "-A"], cwd=path)
        run(["git", *BOT, "commit", "-q", "-m", f"{self.subject}: Mycel {version}"], cwd=path)
        self.set_announce(MYCEL_REPO, False)
        run(["git", "push", "-q", "origin", "main"], cwd=path)
        run(["git", "tag", version], cwd=path)
        run(["git", "push", "-q", "origin", f"refs/tags/{version}"], cwd=path)
        entry["phase"] = "mycel-release"
        self.note(entry, f"Mycel {version} is tagged; its release is running")

    # ---- 3. mods

    def prepare_mod(self, loader, entry, folder, repo):
        path = self.clone(repo, f"mod-{repo}")
        if not os.path.isfile(os.path.join(path, "mc", f"{self.line}.properties")):
            return "skipped", f"no mc/{self.line}.properties"
        if self.last_subject(path).startswith(self.subject) and not self.dry:
            return "tagged", self.tag_current(path, repo)
        if not self.list_hotfix(path):
            return "skipped", f"already lists {self.minecraft}"
        mycel = entry["mycel"]
        gp = open(os.path.join(path, "gradle.properties"), encoding="utf-8").read()
        old_version = props(gp)["version"].strip()
        version = next_patch(old_version)
        text = set_prop(gp, "version", version)
        text = set_prop(text, "mycel_version", mycel)
        text = set_prop(text, "mycel_coordinates", f"com.github.MyCelium-GG:MyCel-Lib:{mycel}")
        with open(os.path.join(path, "gradle.properties"), "w", encoding="utf-8") as f:
            f.write(text)
        hits = [p for p in glob.glob(os.path.join(path, "common/src/main/java/**/*.java"), recursive=True)
                if "ModMetadata.builder(" in open(p, encoding="utf-8").read()]
        if len(hits) == 1:
            code = open(hits[0], encoding="utf-8").read()
            if code.count(f'"{old_version}"') == 1:
                with open(hits[0], "w", encoding="utf-8") as f:
                    f.write(code.replace(f'"{old_version}"', f'"{version}"'))
        entry_text = f"### Changed\n- {self.names}: also for Minecraft {self.minecraft}.\n"
        if props(gp).get("mycel_version", "").strip() != mycel:
            entry_text += f"- Requires Mycel {mycel} or newer.\n"
        self.changelog(path, version, entry_text)
        if self.dry and not self.skip_mycel:
            init = os.path.join(self.work, "mycel-local.gradle")
            with open(init, "w", encoding="utf-8") as f:
                f.write("allprojects { repositories { mavenLocal { content { includeGroup('my.celium.org') } } } }\n")
            extra = ["--init-script", init, f"-Pmycel_coordinates=my.celium.org:mycel-{self.line}:{mycel}-{self.line}"]
            problem = self.build(path, extra, lines=[self.line])
        else:
            problem = self.build(path, lines=[self.line]) or self.build(path)
        if problem:
            return "held", f"does not build: {problem}"
        check = os.path.join(self.work, "MyCelium", ".github", "actions", "release-check", "check.sh")
        if os.path.isfile(check):
            out = run(["bash", check, version], cwd=path, check=False, quiet=True)
            if out.returncode:
                return "held", f"release check failed: {loader_wave.tail(out.stdout + out.stderr, 6)}"
        if self.dry:
            return "tagged", version
        run(["git", "add", "-A"], cwd=path)
        run(["git", *BOT, "commit", "-q", "-m", f"{self.subject}: {version}"], cwd=path)
        self.set_announce(repo, False)
        if run(["git", "push", "-q", "origin", "main"], cwd=path, check=False).returncode:
            return "held", "push to main was rejected (main moved?); retried next run"
        run(["git", "tag", version], cwd=path)
        run(["git", "push", "-q", "origin", f"refs/tags/{version}"], cwd=path)
        return "tagged", version

    # ---- 4. finish

    def announce(self, loader, entry, released):
        webhook = os.environ.get("DISCORD_WEBHOOK")
        if not webhook:
            report("DISCORD_WEBHOOK is not set: no Discord post.")
            return
        names = {}
        status, text, _ = http("https://wiki.mycelium-gg.org/mods.json")
        if status == 200:
            names = {m["source"].rstrip("/").rsplit("/", 1)[-1]: m["name"] for m in json.loads(text).get("mods", [])
                     if m.get("source")}
        folders = {repo: folder for folder, repo in MODS.items()}
        listing = "\n".join(f"- **{names.get(repo, folders.get(repo, repo))}** {version}" for repo, version in released)
        payload = {
            "username": "MyCelium",
            "allowed_mentions": {"parse": []},
            "embeds": [{
                "title": f"Our mods are on Minecraft {self.minecraft} ({self.names})",
                "url": "https://mycelium-gg.org",
                "description": (f"Minecraft {self.minecraft} is out, and our {self.names} files now list it on "
                                f"CurseForge, so the CurseForge app offers them for {self.minecraft}. "
                                f"They need Mycel {entry['mycel']}.\n\n{listing}\n\n"
                                f"[All downloads](https://mycelium-gg.org) · [Docs](https://wiki.mycelium-gg.org)")[:4000],
                "color": 0xFF0000,
                "footer": {"text": f"Minecraft {self.minecraft} · {self.names} · Mycel {entry['mycel']}"},
            }],
        }
        status, text, _ = http(webhook, json.dumps(payload).encode("utf-8"), {"Content-Type": "application/json"}, "POST")
        if status >= 300:
            log(f"Discord answered HTTP {status}: {text[:200]}")
        else:
            report(f"Posted the {self.minecraft} announcement ({len(released)} mods).")

    def update_wiki(self, loader, entry):
        path = self.clone(WIKI_REPO, "wiki")
        run([sys.executable, "scripts/bump_versions.py"], cwd=path, check=False)
        run([sys.executable, "scripts/sync_mods.py"], cwd=path)
        run(["git", "add", "-A"], cwd=path)
        if run(["git", "diff", "--cached", "--quiet"], cwd=path, check=False).returncode:
            run(["git", *BOT, "commit", "-q", "-m", self.subject], cwd=path)
            run(["git", "push", "-q", "origin", "main"], cwd=path)
        report("Wiki versions bumped and pushed (its deploy workflow publishes it).")

    def step(self):
        entry = self.status.loader(KEY)
        if entry.get("halted"):
            self.note(entry, f"halted: {entry['halted']}")
            return "halted"
        if entry["phase"] == "done":
            return "done"
        return self.advance(KEY, entry)


# LoaderWave.advance names the loader in its messages; the hotfix entry is not a loader.
LOADER_NAMES.setdefault(KEY, "the hotfix")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--line", required=True, help="e.g. 26.4")
    parser.add_argument("--minecraft", required=True, help="the hotfix, e.g. 26.4.1")
    parser.add_argument("--loaders", default="fabric", help="comma separated, e.g. fabric")
    parser.add_argument("--work", default=os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "patch-wave"))
    parser.add_argument("--stay", type=int, default=0, metavar="MINUTES")
    parser.add_argument("--skip-mycel", action="store_true", help="no Mycel release (its file already lists the hotfix)")
    parser.add_argument("--rehearse", dest="dry", action="store_true", help="build Mycel and every mod; push nothing")
    args = parser.parse_args()
    if not TOKEN:
        sys.exit("GH_TOKEN is not set")
    os.makedirs(args.work, exist_ok=True)
    wave = PatchWave(args)
    if wave.dry:
        entry = {"phase": "mycel", "loader_version": wave.minecraft}
        try:
            wave.prepare_mycel(KEY, entry)
            entry["phase"] = "mods"
            mods = {}
            for folder, repo in MODS.items():
                try:
                    state, detail = wave.prepare_mod(KEY, entry, folder, repo)
                except Halt as e:
                    state, detail = "held", str(e)
                mods[repo] = (state, detail)
                report(f"{repo}: {state} {detail[:600]}")
        except Halt as e:
            report(f"REHEARSAL HALTED: {e}")
            return 1
        return 1 if any(s == "held" for s, _ in mods.values()) else 0
    state = "waiting"
    try:
        wave.status.load()
    except Exception as e:
        log(f"Status file unreadable this time: {e}")
        state = "error"
    if state != "error":
        wave.token_expiry()
        deadline = time.time() + args.stay * 60
        while True:
            try:
                state = wave.step()
                wave.status.data["crashes"] = 0
            except Halt as e:
                entry = wave.status.loader(KEY)
                entry["halted"] = str(e)[:2000]
                wave.note(entry, f"halted: {e}")
                report(f"HALTED: {e}")
                state = "halted"
            except Exception as e:
                crashes = wave.status.data.get("crashes", 0) + 1
                wave.status.data["crashes"] = crashes
                wave.status.data["last_error"] = f"{type(e).__name__}: {e}"[:500]
                log(traceback.format_exc())
                if crashes >= MAX_CRASHES:
                    wave.status.loader(KEY)["halted"] = f"{crashes} errors in a row, last: {e}"[:2000]
                    state = "halted"
                else:
                    state = "waiting"
            try:
                wave.status.save()
            except Exception as e:
                log(f"Could not save the status: {e}")
            if state in ("done", "halted") or time.time() >= deadline:
                break
            time.sleep(120 if state == "waiting" else 5)
    out = os.environ.get("GITHUB_OUTPUT")
    if out:
        with open(out, "a", encoding="utf-8") as f:
            f.write(f"chain={'false' if state in ('done', 'halted') else 'true'}\n")
    return 1 if state == "halted" else 0


if __name__ == "__main__":
    sys.exit(main())
