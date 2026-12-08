#!/usr/bin/env python3
"""Releases Mycel and every mod for a new Minecraft line, without anyone at the keyboard.

.github/workflows/line-release.yml runs this every 10 minutes while the repository variables
RELEASE_LINE (e.g. 26.4) and RELEASE_MYCEL (e.g. 1.8.0) are set. Each run looks at what GitHub,
JitPack and Mojang say, does the one step that is due, and exits:

  1. wait  until Minecraft <line> is out (Mojang), with a released NeoForm, a Fabric API built
           after the release (or the newest one, 6 hours on) and the version on CurseForge;
  2. prepare  clone Mycel and the mods (their mc-<line> branches) and the wiki, run
           line_release.py --apply, build Mycel on every line and each mod on <line> against it,
           check every mixin against the released game, commit, merge into main. Only when all
           of that worked: push the mods' main, the wiki's mc-<line> branch, Mycel's main, move
           the shared actions' v1 tag and tag Mycel <mycel> (its release workflow starts);
  3. mycel  wait for Mycel's release run, its per-line tags and JitPack's builds of them;
  4. mods   tag every mod with the version prepare gave it (their release workflows start);
  5. finish when every release run has ended: one Discord post for the wave, the wiki merged,
           its versions bumped and deployed, per-mod announcements back on, done.

Anything unexpected halts the wave: a branch wave/<line>-halted is pushed to MyCel-Lib, the run
fails (GitHub emails the failure) and every later run stops at once. Fix the cause, delete the
branch, and the next run picks up where the wave stopped. Done leaves wave/<line>-done.

Rehearsal without GitHub writes (clones the local checkouts, or with --rehearse github the
repos on GitHub as release day will; builds, pushes nothing; line-release.yml run by hand with
"rehearse" ticked does the latter):
  python3 scripts/release_wave.py --line 26.4 --mycel 1.8.0 --rehearse /path/to/MyCelium-GG \\
      --versions minecraft_version=26.4-rc-1,neo_form_version=26.4-rc-1-1,fabric_version=0.169.1+26.4
"""
import argparse
import datetime
import glob
import json
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
CONFIG = json.load(open(os.path.join(HERE, "release_wave.json"), encoding="utf-8"))
OWNER, MYCEL_REPO, MODS = CONFIG["owner"], CONFIG["mycel"], CONFIG["mods"]
WIKI_FOLDER, WIKI_REPO = CONFIG["wiki"]
TOKEN = os.environ.get("GH_TOKEN", "")
UA = "MyCelium-release-wave/1.0 (+https://wiki.mycelium-gg.org)"
BOT = ["-c", "user.name=github-actions[bot]",
       "-c", "user.email=41898282+github-actions[bot]@users.noreply.github.com"]
FABRIC_GRACE_HOURS = 6


class Halt(Exception):
    """Something needs a human: stop the whole wave."""


# ------------------------------------------------------------------ helpers

def log(message):
    print(message.replace(TOKEN, "***") if TOKEN else message, flush=True)


def report(message):
    log(message)
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if path:
        with open(path, "a", encoding="utf-8") as f:
            f.write(message + "\n")


def http(url, data=None, headers=None, method=None, timeout=60):
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("User-Agent", UA)
    for key, value in (headers or {}).items():
        req.add_header(key, value)
    # A network error or a timeout is retried, then answered as status 0 ("no answer") instead of
    # crashing the wave: JitPack, for one, keeps a request open until it times out while it builds.
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=timeout) as response:
                return response.status, response.read().decode("utf-8", "replace"), dict(response.headers)
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode("utf-8", "replace"), dict(e.headers or {})
        except (urllib.error.URLError, TimeoutError, OSError) as e:
            if attempt == 2:
                log(f"No answer from {url.split('?')[0]}: {e}")
                return 0, "", {}
            time.sleep(5)


def api(path, data=None, method=None, token=None):
    headers = {"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28"}
    if token or TOKEN:
        headers["Authorization"] = f"Bearer {token or TOKEN}"
    body = json.dumps(data).encode("utf-8") if data is not None else None
    if body is not None:
        headers["Content-Type"] = "application/json"
    status, text, _ = http("https://api.github.com" + path, body, headers, method)
    return status, (json.loads(text) if text.strip().startswith(("{", "[")) else text)


def run(cmd, cwd=None, check=True, env=None, quiet=False):
    shown = " ".join(c if " " not in c else repr(c) for c in cmd)
    log(f"$ {shown}" + (f"   (in {os.path.basename(cwd)})" if cwd else ""))
    out = subprocess.run(cmd, cwd=cwd, env=env, capture_output=True, text=True)
    if not quiet or out.returncode:
        text = (out.stdout + out.stderr).strip()
        if text:
            log(text[-6000:])
    if check and out.returncode:
        raise Halt(f"`{shown}` failed with exit code {out.returncode}")
    return out


class Wave:
    def __init__(self, args):
        self.line, self.mycel = args.line, args.mycel
        self.rehearse = args.rehearse
        self.versions = args.versions
        self.work = os.path.abspath(args.work)

    # ---- where repos live
    def url(self, repo, folder=None):
        if self.rehearse and self.rehearse != "github":
            return os.path.join(self.rehearse, folder or "MyCelium")
        return f"https://x-access-token:{TOKEN}@github.com/{OWNER}/{repo}.git"

    def remote_refs(self, repo, folder=None):
        out = run(["git", "ls-remote", self.url(repo, folder)], check=False, quiet=True)
        refs = {}
        for row in out.stdout.splitlines():
            sha, _, ref = row.partition("\t")
            refs[ref.removesuffix("^{}")] = sha
        return refs

    def has_tag(self, repo, tag, folder=None):
        return f"refs/tags/{tag}" in self.remote_refs(repo, folder)

    def marker(self, kind):
        return f"wave/{self.line}-{kind}"

    def has_marker(self, kind):
        return f"refs/heads/{self.marker(kind)}" in self.remote_refs(MYCEL_REPO)

    def set_marker(self, kind):
        if self.rehearse:
            log(f"(rehearsal) would push branch {self.marker(kind)}")
            return
        status, main = api(f"/repos/{OWNER}/{MYCEL_REPO}/git/ref/heads/main")
        if status == 200:
            api(f"/repos/{OWNER}/{MYCEL_REPO}/git/refs",
                {"ref": f"refs/heads/{self.marker(kind)}", "sha": main["object"]["sha"]}, "POST")

    # ------------------------------------------------------------------ 1. wait

    def released_minecraft(self):
        status, text, _ = http("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")
        if status != 200:
            return None
        for v in json.loads(text)["versions"]:
            if v["type"] == "release" and (v["id"] == self.line or v["id"].startswith(self.line + ".")):
                return v
        return None

    def ready(self):
        """None when everything the release needs is out, else what is still missing."""
        if self.versions:
            return None
        mc = self.released_minecraft()
        if not mc:
            return f"Minecraft {self.line} is not released yet"
        minecraft = mc["id"]
        released_at = datetime.datetime.fromisoformat(mc["releaseTime"])
        status, text, _ = http("https://maven.neoforged.net/releases/net/neoforged/neoform/maven-metadata.xml")
        if status != 200 or not re.search(rf"<version>{re.escape(minecraft)}-\d+</version>", text):
            return f"no NeoForm for {minecraft} yet"
        status, text, _ = http("https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/maven-metadata.xml")
        builds = re.findall(rf"<version>([^<]+\+{re.escape(self.line)})</version>", text) if status == 200 else []
        if not builds:
            return f"no Fabric API for {self.line} yet"
        newest = builds[-1]
        _, _, headers = http(f"https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/{newest}/"
                             f"fabric-api-{newest}.pom", method="HEAD")
        modified = headers.get("Last-Modified") or headers.get("last-modified")
        built_at = datetime.datetime.strptime(modified, "%a, %d %b %Y %H:%M:%S %Z").replace(
            tzinfo=datetime.timezone.utc) if modified else None
        waited = datetime.datetime.now(datetime.timezone.utc) - released_at
        if (built_at is None or built_at < released_at) and waited < datetime.timedelta(hours=FABRIC_GRACE_HOURS):
            return (f"Fabric API {newest} predates Minecraft {minecraft}; waiting for one built for the "
                    f"release (taking it anyway {FABRIC_GRACE_HOURS} h after the release)")
        problem = self.curseforge_knows(minecraft)
        if problem:
            return problem
        log(f"Ready: Minecraft {minecraft}, Fabric API {newest}")
        return None

    def curseforge_knows(self, minecraft):
        token = os.environ.get("CURSEFORGE_TOKEN")
        if not token:
            raise Halt("CURSEFORGE_TOKEN is not set: cannot tell whether CurseForge knows the new version")
        headers = {"X-Api-Token": token}
        s1, versions, _ = http("https://minecraft.curseforge.com/api/game/versions", headers=headers)
        s2, types, _ = http("https://minecraft.curseforge.com/api/game/version-types", headers=headers)
        if s1 != 200 or s2 != 200:
            return f"CurseForge answered HTTP {s1}/{s2}; trying again next run"
        mc_types = {t["id"] for t in json.loads(types) if t.get("slug", "").startswith("minecraft-")}
        if not any(v["name"] == minecraft and v["gameVersionTypeID"] in mc_types for v in json.loads(versions)):
            return f"CurseForge has no game version {minecraft} yet"
        return None

    def preflight(self):
        """While waiting: can the token push to every repo? Found out now, not on release day."""
        probe = os.path.join(self.work, "preflight")
        shutil.rmtree(probe, ignore_errors=True)
        os.makedirs(probe)
        run(["git", "init", "-q"], cwd=probe)
        run(["git", *BOT, "commit", "-q", "--allow-empty", "-m", "preflight"], cwd=probe)
        denied = []
        for repo in [MYCEL_REPO, WIKI_REPO] + list(MODS.values()):
            out = run(["git", "push", "--dry-run", "-q", self.url(repo), "HEAD:refs/heads/wave-preflight"],
                      cwd=probe, check=False, quiet=True)
            if out.returncode:
                denied.append(repo)
        if denied:
            raise Halt("the token (SYNC_TOKEN) cannot push to: " + ", ".join(denied))
        # Re-running failed release jobs needs actions: write. Enabling an enabled workflow changes
        # nothing and needs the same permission.
        no_rerun = []
        for repo in MODS.values():
            status, answer = api(f"/repos/{OWNER}/{repo}/actions/workflows/release.yml/enable", {}, "PUT")
            if status >= 300:
                message = answer.get("message", "") if isinstance(answer, dict) else str(answer)[:80]
                no_rerun.append(f"{repo} (HTTP {status}: {message})")
        if no_rerun:
            # Which permission GitHub wants, and whether the token can write variables (a token
            # with Actions but not Variables is a different token than the one expected).
            headers = {"Accept": "application/vnd.github+json", "Authorization": f"Bearer {TOKEN}",
                       "Content-Type": "application/json"}
            first = list(MODS.values())[0]
            _, _, h = http(f"https://api.github.com/repos/{OWNER}/{first}/actions/workflows/release.yml/enable",
                           b"{}", headers, "PUT")
            wanted = h.get("X-Accepted-GitHub-Permissions") or h.get("x-accepted-github-permissions")
            var_status, _, _ = http(f"https://api.github.com/repos/{OWNER}/{first}/actions/variables/ANNOUNCE_RELEASES",
                                    json.dumps({"name": "ANNOUNCE_RELEASES", "value": "false"}).encode(), headers, "PATCH")
            report(f"Re-run check on {first}: GitHub wants '{wanted}'; variable update answered HTTP {var_status}")
            report("Warning: SYNC_TOKEN cannot re-run failed release jobs in: " + ", ".join(no_rerun)
                   + " (a failed release there is reported, not retried)")

    # ------------------------------------------------------------------ 2. prepare

    def clone(self, repo, folder, branch):
        target = os.path.join(self.work, folder)
        run(["git", "clone", "-q", "--no-single-branch", "-b", branch, self.url(repo, folder), target])
        return target

    def prepare(self):
        if os.path.isdir(self.work):
            shutil.rmtree(self.work)
        os.makedirs(self.work)
        branch = f"mc-{self.line}"
        mycel = self.clone(MYCEL_REPO, "MyCelium", branch)
        mods = {folder: self.clone(repo, folder, branch) for folder, repo in MODS.items()}
        wiki = self.clone(WIKI_REPO, WIKI_FOLDER, "main")

        # Nothing here may run twice: a second line_release.py would bump every version again.
        for folder, path in [("MyCelium", mycel)] + list(mods.items()):
            subject = run(["git", "log", "-1", "--format=%s"], cwd=path, quiet=True).stdout.strip()
            if subject.startswith(f"Minecraft {self.line} release"):
                raise Halt(f"{folder}: mc-{self.line} already holds a release commit; finish this by hand")

        cmd = [sys.executable, os.path.join(mycel, "scripts", "line_release.py"),
               "--line", self.line, "--mycel", self.mycel, "--apply"]
        if self.versions:
            cmd += ["--versions", self.versions]
        run(cmd, cwd=self.work)
        announcement = os.path.join(self.work, f"announcement-{self.line}.md")

        # Build Mycel on every line, publish the new line locally, build each mod against it.
        lines = sorted(os.path.basename(p)[:-11] for p in glob.glob(os.path.join(mycel, "mc", "*.properties")))
        run(["./gradlew", "build", "--no-daemon", "-q"], cwd=mycel)
        for line in lines:
            run(["./gradlew", "build", "--no-daemon", "-q", f"-Pmc={line}"], cwd=mycel)
        run(["./gradlew", ":universal:publishToMavenLocal", "--no-daemon", "-q", f"-Pmc={self.line}",
             f"-Pversion={self.mycel}-{self.line}"], cwd=mycel)
        init = os.path.join(self.work, "mycel-local.gradle")
        with open(init, "w", encoding="utf-8") as f:
            f.write("allprojects {\n    repositories {\n        mavenLocal {\n"
                    "            content { includeGroup('my.celium.org') }\n        }\n    }\n}\n")
        failed = []
        for folder, path in mods.items():
            build = ["./gradlew", "build", "--no-daemon", "-q", f"-Pmc={self.line}", "--init-script", init,
                     f"-Pmycel_coordinates=my.celium.org:mycel-{self.line}:{self.mycel}-{self.line}",
                     f"-Pmycel_version={self.mycel}"]
            # One retry: a download that timed out must not halt the wave.
            if run(build, cwd=path, check=False).returncode and run(build, cwd=path, check=False).returncode:
                failed.append(folder)
        if failed:
            raise Halt(f"these mods do not build on the released {self.line}: {', '.join(failed)}")

        minecraft = re.search(r"^minecraft_version=(.*)$",
                              open(os.path.join(mycel, "mc", f"{self.line}.properties")).read(), flags=re.M).group(1)
        jars = [j for j in glob.glob(os.path.expanduser(
            f"~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-deobf/{minecraft}/*.jar"))
            if "sources" not in j]
        if not jars:
            raise Halt(f"no Loom jar for Minecraft {minecraft} to check the mixins against")
        run([sys.executable, os.path.join(mycel, "scripts", "check_mixins.py"), "--line", self.line,
             "--jar", jars[0]] + list(mods.values()))

        # Commit everywhere and merge into main; push only once every repo is ready.
        message = f"Minecraft {self.line} release: Mycel {self.mycel}, release versions"
        for path in [mycel] + list(mods.values()):
            run(["git", "add", "-A"], cwd=path)
            run(["git", *BOT, "commit", "-q", "-m", message], cwd=path)
            run(["git", "checkout", "-q", "main"], cwd=path)
            if run(["git", *BOT, "merge", "--no-edit", "-q", branch], cwd=path, check=False).returncode:
                run(["git", "merge", "--abort"], cwd=path, check=False)
                raise Halt(f"{os.path.basename(path)}: mc-{self.line} does not merge into main cleanly")
        run(["git", "checkout", "-q", "-b", branch], cwd=wiki)
        run(["git", "add", "-A"], cwd=wiki)
        run(["git", *BOT, "commit", "-q", "-m", f"Minecraft {self.line} on the wiki"], cwd=wiki)
        if os.path.isfile(announcement):
            log(open(announcement, encoding="utf-8").read())

        if self.rehearse:
            log("(rehearsal) everything built and merged; nothing pushed")
            return
        pushed = []
        try:
            for folder, path in mods.items():
                run(["git", "push", "-q", "--atomic", "origin", "main", branch], cwd=path)
                pushed.append(folder)
            run(["git", "push", "-q", "-f", "origin", branch], cwd=wiki)
            run(["git", "push", "-q", "--atomic", "origin", "main", branch], cwd=mycel)
            run(["git", "tag", "-f", "v1"], cwd=mycel)
            run(["git", "push", "-q", "-f", "origin", "refs/tags/v1"], cwd=mycel)
            run(["git", "tag", self.mycel], cwd=mycel)
            run(["git", "push", "-q", "origin", f"refs/tags/{self.mycel}"], cwd=mycel)
        except Halt as e:
            raise Halt(f"{e}. Pushed before it stopped: {', '.join(pushed) or 'nothing'}")
        report(f"Prepared and pushed: Mycel {self.mycel} tagged, {len(mods)} mods on main.")

    # ------------------------------------------------------------------ 3. Mycel and JitPack

    def release_run(self, repo, tag):
        """The newest release-workflow run for a tag: (status, conclusion, url) or None."""
        status, data = api(f"/repos/{OWNER}/{repo}/actions/runs?event=push&branch={tag}&per_page=20")
        if status != 200:
            return None
        runs = [r for r in data.get("workflow_runs", []) if r.get("path", "").endswith("/release.yml")]
        if not runs:
            return None
        newest = max(runs, key=lambda r: r["created_at"])
        return newest["status"], newest["conclusion"], newest["html_url"], newest["id"], newest.get("run_attempt", 1)

    def retried(self, repo, state):
        """A failed release run gets its failed jobs re-run (up to 10 attempts in all): downloads from
        Mojang time out on release day. Finished jobs (uploads done) are not repeated."""
        _, conclusion, url, run_id, attempt = state
        if conclusion not in ("failure", "timed_out") or attempt >= 10:
            return False
        path = f"/repos/{OWNER}/{repo}/actions/runs/{run_id}/rerun-failed-jobs"
        status, _ = api(path, {}, "POST")
        if status >= 300 and repo == MYCEL_REPO and os.environ.get("ACTIONS_TOKEN"):
            status, _ = api(path, {}, "POST", os.environ["ACTIONS_TOKEN"])
        if status >= 300:
            log(f"Could not re-run {url} (HTTP {status})")
            return False
        report(f"Re-running the failed jobs of {repo}'s release (attempt {attempt + 1}): {url}")
        return True

    def mycel_ready(self):
        state = self.release_run(MYCEL_REPO, self.mycel)
        if state is None:
            return f"Mycel {self.mycel}: release run not started yet"
        status, conclusion, url = state[:3]
        if status != "completed":
            return f"Mycel {self.mycel}: release run {status} ({url})"
        if conclusion != "success" and self.retried(MYCEL_REPO, state):
            return f"Mycel {self.mycel}: release run re-running its failed jobs"
        if conclusion != "success":
            raise Halt(f"Mycel {self.mycel} release run ended {conclusion}: {url}")
        status, listing = api(f"/repos/{OWNER}/{MYCEL_REPO}/contents/mc?ref={self.mycel}")
        if status != 200:
            return f"cannot list Mycel's lines (HTTP {status})"
        tags = [self.mycel] + [f"{self.mycel}-{f['name'][:-11]}" for f in listing if f["name"].endswith(".properties")]
        refs = self.remote_refs(MYCEL_REPO)
        missing = [t for t in tags if f"refs/tags/{t}" not in refs]
        if missing:
            return f"Mycel per-line tags not there yet: {', '.join(missing)}"
        waiting = []
        for tag in tags:
            base = f"https://jitpack.io/com/github/{OWNER}/{MYCEL_REPO}/{tag}"
            _, text, _ = http(f"https://jitpack.io/api/builds/com.github.{OWNER}/{MYCEL_REPO}/{tag}")
            try:
                state = str(json.loads(text).get("status", "")).lower()
            except ValueError:
                state = None
            if state == "ok":
                continue
            if state == "error":
                raise Halt(f"JitPack could not build Mycel {tag}: https://jitpack.io/com/github/{OWNER}/{MYCEL_REPO}/{tag}/build.log")
            http(f"{base}/{MYCEL_REPO}-{tag}.pom", timeout=20)  # asks JitPack to build it
            waiting.append(tag)
        if waiting:
            return f"JitPack still building: {', '.join(waiting)}"
        return None

    # ------------------------------------------------------------------ 4. mods

    def mod_version(self, repo):
        status, text, _ = http(f"https://raw.githubusercontent.com/{OWNER}/{repo}/main/gradle.properties",
                               headers={"Authorization": f"Bearer {TOKEN}"} if TOKEN else None)
        if status != 200:
            raise Halt(f"{repo}: cannot read gradle.properties on main (HTTP {status})")
        props = dict(re.findall(r"^([\w.]+)=(.*)$", text, flags=re.M))
        if not props.get("mycel_coordinates", "").endswith(f":{self.mycel}"):
            raise Halt(f"{repo}: main is not on Mycel {self.mycel}; prepare did not finish here")
        return props["version"].strip(), props.get("mod_id", "").strip()

    def tag_mods(self):
        for folder, repo in MODS.items():
            version, _ = self.mod_version(repo)
            if self.has_tag(repo, version):
                continue
            path = os.path.join(self.work, "tags", repo)
            shutil.rmtree(path, ignore_errors=True)
            run(["git", "clone", "-q", "--depth", "1", "-b", "main", self.url(repo), path])
            run(["git", "tag", version], cwd=path)
            run(["git", "push", "-q", "origin", f"refs/tags/{version}"], cwd=path)
            log(f"Tagged {folder} {version}")
        report(f"Tagged all {len(MODS)} mods.")

    # ------------------------------------------------------------------ 5. finish

    def finish(self):
        names = {}
        status, text, _ = http("https://wiki.mycelium-gg.org/mods.json")
        if status == 200:
            names = {m["id"]: m["name"] for m in json.loads(text).get("mods", [])}
        released, failed, running = [], [], []
        for folder, repo in MODS.items():
            version, mod_id = self.mod_version(repo)
            state = self.release_run(repo, version)
            if state is None or state[0] != "completed":
                running.append(folder)
            elif state[1] != "success" and self.retried(repo, state):
                running.append(folder)
            elif state[1] == "success":
                released.append((names.get(mod_id, folder), version))
            else:
                failed.append(f"{folder} {version} ({state[1]}: {state[2]})")
        if running:
            return f"release runs still going: {', '.join(running)}"

        if released:
            self.announce(sorted(released))
        self.update_wiki()
        for repo in [MYCEL_REPO] + list(MODS.values()):
            api(f"/repos/{OWNER}/{repo}/actions/variables/ANNOUNCE_RELEASES",
                {"name": "ANNOUNCE_RELEASES", "value": "true"}, "PATCH")
        self.set_marker("done")
        api(f"/repos/{OWNER}/{MYCEL_REPO}/actions/workflows/line-release.yml/disable", {}, "PUT")
        report(f"Released {len(released)} of {len(MODS)} mods on Minecraft {self.line}.")
        if failed:
            raise Halt("these releases failed (everything else is out and announced):\n- " + "\n- ".join(failed))
        return None

    def announce(self, released):
        webhook = os.environ.get("DISCORD_WEBHOOK")
        if not webhook:
            report("DISCORD_WEBHOOK is not set: no Discord post.")
            return
        loaders = "Fabric"
        listing = "\n".join(f"- **{name}** {version}" for name, version in released)
        description = (f"Every MyCelium mod below now runs on Minecraft {self.line} ({loaders} today; "
                       f"NeoForge and Forge follow as soon as they support {self.line}). "
                       f"They need Mycel {self.mycel}.\n\n{listing}\n\n"
                       f"[All downloads](https://mycelium-gg.org) · [Docs](https://wiki.mycelium-gg.org)")
        payload = {
            "username": "MyCelium",
            "allowed_mentions": {"parse": []},
            "embeds": [{
                "title": f"Minecraft {self.line} is here, and so are our mods",
                "url": "https://mycelium-gg.org",
                "description": description[:4000],
                "color": 0xFF0000,
                "footer": {"text": f"Minecraft {self.line} · {loaders} · Mycel {self.mycel}"},
            }],
        }
        status, text, _ = http(webhook, json.dumps(payload).encode("utf-8"),
                               {"Content-Type": "application/json"}, "POST")
        if status >= 300:
            raise Halt(f"Discord answered HTTP {status}: {text[:300]}")
        report(f"Posted the combined announcement ({len(released)} mods).")

    def update_wiki(self):
        path = os.path.join(self.work, "wiki")
        shutil.rmtree(path, ignore_errors=True)
        run(["git", "clone", "-q", "--no-single-branch", "-b", "main", self.url(WIKI_REPO), path])
        branch = f"origin/mc-{self.line}"
        if run(["git", "rev-parse", "--verify", "-q", branch], cwd=path, check=False).returncode == 0:
            run(["git", *BOT, "merge", "--no-edit", "-q", branch], cwd=path)
        run([sys.executable, "scripts/bump_versions.py"], cwd=path, check=False)
        run([sys.executable, "scripts/sync_mods.py"], cwd=path)
        run(["git", "add", "-A"], cwd=path)
        if run(["git", "diff", "--cached", "--quiet"], cwd=path, check=False).returncode:
            run(["git", *BOT, "commit", "-q", "-m", f"Minecraft {self.line}: new mod versions"], cwd=path)
        run(["git", "push", "-q", "origin", "main"], cwd=path)
        report("Wiki merged and pushed (its deploy workflow publishes it).")

    # ------------------------------------------------------------------ the step that is due

    def step(self):
        """Does the step that is due: "waiting", "progress", "done" or "halted"."""
        if self.has_marker("done"):
            log(f"The {self.line} wave is done.")
            return "done"
        if self.has_marker("halted"):
            report(f"The {self.line} wave is halted: see the failed run before it. "
                   f"Fix the cause, then delete the branch {self.marker('halted')}.")
            return "halted"
        if not self.has_tag(MYCEL_REPO, self.mycel):
            if not self.preflighted:
                self.preflight()
                self.preflighted = True
                log("Token can push everywhere.")
            waiting = self.ready()
            if waiting:
                log(f"Waiting: {waiting}.")
                return "waiting"
            self.prepare()
            return "progress"
        waiting = self.mycel_ready()
        if waiting:
            log(f"Waiting: {waiting}.")
            return "waiting"
        if not all(self.has_tag(repo, self.mod_version(repo)[0]) for repo in MODS.values()):
            self.tag_mods()
            return "progress"
        waiting = self.finish()
        if waiting:
            log(f"Waiting: {waiting}.")
            return "waiting"
        return "done"


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--line", required=True)
    parser.add_argument("--mycel", required=True)
    parser.add_argument("--work", default=os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "release-wave"))
    parser.add_argument("--rehearse", metavar="DIR", help="clone the checkouts in DIR (or 'github': the "
                        "repos on GitHub), build, push nothing")
    parser.add_argument("--versions", help="with --rehearse: versions for line_release.py --versions")
    parser.add_argument("--stay", type=int, default=0, metavar="MINUTES",
                        help="keep going (a check every 2 minutes) for this long instead of one step; "
                             "GitHub's schedule alone is too unreliable to wait for a release")
    args = parser.parse_args()
    if (not args.rehearse or args.rehearse == "github") and not TOKEN:
        sys.exit("GH_TOKEN is not set")
    wave = Wave(args)
    wave.preflighted = False
    if os.environ.get("PROBE_RERUN"):
        # One-off check by hand: re-run the failed jobs of <repo>/<run id> with this token.
        repo, run_id = os.environ["PROBE_RERUN"].split("/")
        status, answer = api(f"/repos/{OWNER}/{repo}/actions/runs/{run_id}/rerun-failed-jobs", {}, "POST")
        report(f"Re-run of {repo} run {run_id} with SYNC_TOKEN: HTTP {status} {answer if status >= 300 else ''}")
        return 0 if status < 300 else 1
    if args.rehearse:
        try:
            wave.prepare()
            return 0
        except Halt as e:
            report(f"HALTED (rehearsal): {e}")
            return 1
    deadline = time.time() + args.stay * 60
    state = "waiting"
    try:
        while True:
            state = wave.step()
            if state in ("done", "halted") or time.time() >= deadline:
                break
            time.sleep(120 if state == "waiting" else 5)
    except Halt as e:
        report(f"HALTED: {e}")
        wave.set_marker("halted")
        state = "halted"
    out = os.environ.get("GITHUB_OUTPUT")
    if out:
        with open(out, "a", encoding="utf-8") as f:
            f.write(f"chain={'false' if state in ('done', 'halted') else 'true'}\n")
    return 1 if state == "halted" else 0


if __name__ == "__main__":
    sys.exit(main())
