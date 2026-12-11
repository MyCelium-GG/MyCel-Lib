#!/usr/bin/env python3
"""Adds NeoForge and Forge to a Minecraft line that shipped Fabric-only, without anyone at the keyboard.

.github/workflows/loader-release.yml runs this while the repository variable LOADER_LINE (e.g.
26.4) is set. Each run reads its state from status/loaders-<line>.json on the branch wave-status,
does what is due, writes the state back and starts the next run. One loader at a time, NeoForge
first; per loader:

  1. wait     NeoForge: the first build for the line that is not a beta (or the newest beta while
              the repository variable LOADER_ACCEPT_BETA is true).
              Forge: the newest build, once the first one for the line is a day old.
  2. mycel    Mycel's main gets the loader on the line, the next patch version (1.8.0 -> 1.8.1),
              is built on every line, pushed and tagged; then its release run, the per-line tags
              and JitPack.
  3. mods     each mod on its own: the loader on the line, the new Mycel, its next patch
              version; built on the line and the default line against Mycel from JitPack, then
              pushed and tagged. A mod that does not build is held back, the others go on.
  4. finish   when every release run has ended (failed ones re-run, 10 attempts): one Discord
              post, the wiki updated, per-mod announcements back on. Then the next loader.

What is different from release_wave.py, after release day: nothing crashes the wave (an
unexpected error is retried by the next run; 5 in a row halt it), one mod cannot stop the
others, Mycel is out before any mod changes, and every state change lands in the status file,
which the Discord bot posts. The status file also carries a heartbeat (every 30 minutes) and
the expiry date of SYNC_TOKEN, so the bot can say when runs stop or the token runs out.

Halted: status "halted" with the reason. Fix it, then delete the "halted" key of that loader in
the status file (or the whole loader entry to start the loader over) and run the workflow.

Rehearsal (builds, pushes nothing, writes no status): --rehearse neoforge=26.4.0.0-beta
"""
import argparse
import datetime
import glob
import json
import os
import re
import shutil
import sys
import time
import traceback

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from release_wave import (BOT, MODS, MYCEL_REPO, OWNER, TOKEN, WIKI_REPO, Halt, api, http, log,  # noqa: E402
                          report, run)
from line_release import LOADER_NAMES, set_prop  # noqa: E402

STATUS_BRANCH = "wave-status"
ORDER = ["neoforge", "forge"]
FORGE_SETTLE_HOURS = 24
MAX_CRASHES = 5
HEARTBEAT_MINUTES = 30
ACTIONS_TOKEN = os.environ.get("ACTIONS_TOKEN", "")


def now():
    return datetime.datetime.now(datetime.timezone.utc)


def stamp():
    return now().strftime("%Y-%m-%dT%H:%M:%SZ")


def next_patch(version):
    major, minor, patch = (int(p) for p in version.split("."))
    return f"{major}.{minor}.{patch + 1}"


def props(text):
    return dict(re.findall(r"^([\w.]+)=(.*)$", text, flags=re.M))


def tail(text, lines=12):
    return "\n".join(text.strip().splitlines()[-lines:])[-1500:]


# ------------------------------------------------------------------ status file

class Status:
    """status/loaders-<line>.json on the branch wave-status of MyCel-Lib. Written with the run's
    own token: those pushes start no workflow (Mycel's build runs on pushes to any branch)."""

    def __init__(self, line, dry):
        self.line, self.dry = line, dry
        self.path = f"status/loaders-{line}.json"
        self.sha = None
        self.data = {}
        self.saved = ""

    def load(self):
        if self.dry:
            self.data = {"line": self.line, "loaders": {}}
            return
        status, answer = api(f"/repos/{OWNER}/{MYCEL_REPO}/contents/{self.path}?ref={STATUS_BRANCH}")
        if status == 200:
            import base64
            self.sha = answer["sha"]
            self.data = json.loads(base64.b64decode(answer["content"]).decode("utf-8"))
        elif status == 404:
            self.data = {"line": self.line, "loaders": {}}
        else:
            raise RuntimeError(f"cannot read the status file (HTTP {status})")
        self.saved = json.dumps(self.data, sort_keys=True)

    def loader(self, name):
        return self.data.setdefault("loaders", {}).setdefault(name, {"phase": "waiting"})

    def save(self, force=False):
        if self.dry:
            return
        self.data["line"] = self.line
        beat = self.data.get("heartbeat")
        stale = not beat or now() - datetime.datetime.fromisoformat(beat.replace("Z", "+00:00")) \
            > datetime.timedelta(minutes=HEARTBEAT_MINUTES)
        body = {k: v for k, v in self.data.items() if k != "heartbeat"}
        unchanged = json.dumps(body, sort_keys=True) == json.dumps(
            {k: v for k, v in json.loads(self.saved or "{}").items() if k != "heartbeat"}, sort_keys=True)
        if unchanged and not stale and not force:
            return
        self.data["heartbeat"] = stamp()
        import base64
        text = json.dumps(self.data, indent=2, sort_keys=True) + "\n"
        self.ensure_branch()
        payload = {"message": f"wave status: {self.summary()}", "branch": STATUS_BRANCH,
                   "content": base64.b64encode(text.encode("utf-8")).decode("ascii")}
        if self.sha:
            payload["sha"] = self.sha
        status, answer = api(f"/repos/{OWNER}/{MYCEL_REPO}/contents/{self.path}", payload, "PUT",
                             token=ACTIONS_TOKEN or None)
        if status in (409, 422) or status >= 500 or status == 0:
            # GitHub sometimes answers 500 yet stores the file; the old sha then fails every later
            # write with 409. Read the current sha and write once more.
            got, current = api(f"/repos/{OWNER}/{MYCEL_REPO}/contents/{self.path}?ref={STATUS_BRANCH}")
            if got == 200:
                payload["sha"] = current["sha"]
                status, answer = api(f"/repos/{OWNER}/{MYCEL_REPO}/contents/{self.path}", payload, "PUT",
                                     token=ACTIONS_TOKEN or None)
        if status in (200, 201):
            self.sha = answer["content"]["sha"]
            self.saved = json.dumps(self.data, sort_keys=True)
        else:
            log(f"Could not write the status file (HTTP {status}): {str(answer)[:200]}")

    def ensure_branch(self):
        status, _ = api(f"/repos/{OWNER}/{MYCEL_REPO}/git/ref/heads/{STATUS_BRANCH}")
        if status == 200:
            return
        _, main = api(f"/repos/{OWNER}/{MYCEL_REPO}/git/ref/heads/main")
        api(f"/repos/{OWNER}/{MYCEL_REPO}/git/refs",
            {"ref": f"refs/heads/{STATUS_BRANCH}", "sha": main["object"]["sha"]}, "POST", token=ACTIONS_TOKEN or None)

    def summary(self):
        parts = [f"{name} {entry.get('phase')}" for name, entry in self.data.get("loaders", {}).items()]
        return ", ".join(parts) or "started"


# ------------------------------------------------------------------ the wave

class LoaderWave:
    def __init__(self, args):
        self.line = args.line
        self.work = os.path.abspath(args.work)
        self.rehearse = dict(p.split("=", 1) for p in args.rehearse.split(",")) if args.rehearse else {}
        self.status = Status(self.line, bool(self.rehearse))

    def url(self, repo):
        return f"https://x-access-token:{TOKEN}@github.com/{OWNER}/{repo}.git"

    def refs(self, repo):
        out = run(["git", "ls-remote", self.url(repo)], check=False, quiet=True)
        return {row.partition("\t")[2].removesuffix("^{}") for row in out.stdout.splitlines()}

    def note(self, entry, message):
        """The one-line state the bot shows; logged too."""
        if entry.get("message") != message:
            log(message)
        entry["message"] = message

    # ---- token: how long it still lives

    def token_expiry(self):
        status, _, headers = http("https://api.github.com/user", headers={"Authorization": f"Bearer {TOKEN}"})
        expires = headers.get("GitHub-Authentication-Token-Expiration") or headers.get(
            "github-authentication-token-expiration")
        if expires:
            self.status.data["token_expires"] = expires
        elif status == 401:
            self.status.data["token_expires"] = "expired or revoked"

    # ---- 1. which loader version, if any

    def available(self, loader):
        """(version, None) when the loader can be released on the line, else (None, why not)."""
        if loader in self.rehearse:
            return self.rehearse[loader], None
        line = re.escape(self.line)
        if loader == "neoforge":
            status, text, _ = http("https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml")
            if status != 200:
                return None, f"NeoForge's maven answered HTTP {status}"
            versions = re.findall(r"<version>([^<]+)</version>", text)
            stable = [v for v in versions if re.fullmatch(rf"{line}\.\d+\.\d+", v)]
            if stable:
                return stable[-1], None
            betas = [v for v in versions if v.startswith(self.line + ".")]
            if betas and os.environ.get("ACCEPT_BETA", "").lower() == "true":
                return betas[-1], None  # the user chose to release on the beta (repo variable LOADER_ACCEPT_BETA)
            return None, (f"NeoForge for {self.line} is still in beta ({betas[-1]})" if betas
                          else f"no NeoForge for {self.line} yet")
        status, text, _ = http("https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml")
        if status != 200:
            return None, f"Forge's maven answered HTTP {status}"
        builds = [v for v in re.findall(r"<version>([^<]+)</version>", text)
                  if re.fullmatch(rf"{line}(\.\d+)?-\d+\.\d+\.\d+", v)]
        if not builds:
            return None, f"no Forge for {self.line} yet"
        _, _, headers = http(f"https://maven.minecraftforge.net/net/minecraftforge/forge/{builds[0]}/"
                             f"forge-{builds[0]}.pom", method="HEAD")
        modified = headers.get("Last-Modified") or headers.get("last-modified")
        if modified:
            first = datetime.datetime.strptime(modified, "%a, %d %b %Y %H:%M:%S %Z").replace(
                tzinfo=datetime.timezone.utc)
            if now() - first < datetime.timedelta(hours=FORGE_SETTLE_HOURS):
                due = (first + datetime.timedelta(hours=FORGE_SETTLE_HOURS)).strftime("%Y-%m-%d %H:%M UTC")
                return None, f"Forge {builds[0]} is out; waiting until {due} for fixes to land"
        return builds[-1], None

    # ---- editing a checkout

    def add_loader(self, path, loader, version):
        """mc/<line>.properties: the loader's version, and the loader in loaders= (dropped once all
        three are in). Returns False when the line already has it."""
        name = os.path.join(path, "mc", f"{self.line}.properties")
        old = open(name, encoding="utf-8").read()
        listed = re.search(r"^loaders=(.*)$", old, flags=re.M)
        loaders = [l.strip() for l in listed.group(1).split(",")] if listed else list(LOADER_NAMES)
        if loader in loaders and f"{loader}_version={version}" in old:
            return False
        text = set_prop(old, f"{loader}_version", version)
        if loader not in loaders:
            loaders.append(loader)
        body = [l for l in text.splitlines() if not l.startswith("#")]
        header = [f"# Minecraft {self.line} build: ./gradlew build -Pmc={self.line}. Overrides gradle.properties."]
        if set(loaders) >= set(LOADER_NAMES):
            body = [l for l in body if not l.startswith("loaders=")]
        else:
            ordered = [l for l in LOADER_NAMES if l in loaders]
            body = [f"loaders={','.join(ordered)}" if l.startswith("loaders=") else l for l in body]
            missing = [LOADER_NAMES[l] for l in LOADER_NAMES if l not in loaders]
            header.append(f"# {' and '.join(missing)} not yet: add its version here and drop it from loaders= when it")
            header.append(f"# supports {self.line} (loader-release.yml does this by itself).")
        with open(name, "w", encoding="utf-8") as f:
            f.write("\n".join(header + body) + "\n")
        return True

    def loaders_on_line(self, path):
        text = open(os.path.join(path, "mc", f"{self.line}.properties"), encoding="utf-8").read()
        listed = re.search(r"^loaders=(.*)$", text, flags=re.M)
        return [l.strip() for l in listed.group(1).split(",")] if listed else list(LOADER_NAMES)

    def changelog(self, path, version, entry):
        name = os.path.join(path, "CHANGELOG.md")
        text = open(name, encoding="utf-8").read()
        if f"## [{version}]" in text:
            return
        today = datetime.date.today().isoformat()
        first = re.search(r"^## \[([^\]]+)\]", text, flags=re.M)
        if first and first.group(1) == "Unreleased":
            text = text.replace("## [Unreleased]\n", f"## [{version}] - {today}\n\n{entry}", 1)
        elif first:
            text = text[:first.start()] + f"## [{version}] - {today}\n\n{entry}\n" + text[first.start():]
        else:
            text = text.rstrip("\n") + f"\n\n## [{version}] - {today}\n\n{entry}"
        with open(name, "w", encoding="utf-8") as f:
            f.write(text)

    def clone(self, repo, name):
        target = os.path.join(self.work, name)
        shutil.rmtree(target, ignore_errors=True)
        run(["git", "clone", "-q", "-b", "main", self.url(repo), target])
        return target

    def build(self, path, extra=(), lines=None):
        """Builds the given lines (None: the default line); one retry for downloads that time out.
        Returns None, or the end of the failing build's output."""
        for line in lines or [None]:
            cmd = ["./gradlew", "build", "--no-daemon", "-q", *extra] + ([f"-Pmc={line}"] if line else [])
            out = run(cmd, cwd=path, check=False, quiet=True)
            if out.returncode:
                out = run(cmd, cwd=path, check=False, quiet=True)
            if out.returncode:
                return f"{line or 'default line'}: " + tail(out.stdout + out.stderr)
        return None

    def set_announce(self, repo, on):
        api(f"/repos/{OWNER}/{repo}/actions/variables/ANNOUNCE_RELEASES",
            {"name": "ANNOUNCE_RELEASES", "value": "true" if on else "false"}, "PATCH")

    # ---- 2. Mycel

    def prepare_mycel(self, loader, entry):
        path = self.clone(MYCEL_REPO, "MyCelium")
        gp = open(os.path.join(path, "gradle.properties"), encoding="utf-8").read()
        current = props(gp)["version"].strip()
        name = LOADER_NAMES[loader]
        if loader in self.loaders_on_line(path) and not self.rehearse:
            # An earlier run pushed this and stopped before the tag: finish it.
            subject = run(["git", "log", "-1", "--format=%s"], cwd=path, quiet=True).stdout.strip()
            if not subject.startswith(f"{name} on Minecraft {self.line}"):
                raise Halt(f"Mycel's main already builds {name} on {self.line}, but not from this wave; check by hand")
            if f"refs/tags/{current}" not in self.refs(MYCEL_REPO):
                run(["git", "tag", current], cwd=path)
                run(["git", "push", "-q", "origin", f"refs/tags/{current}"], cwd=path)
            entry["mycel"] = current
            entry["phase"] = "mycel-release"
            self.note(entry, f"Mycel {current} with {name} is tagged; its release is running")
            return
        version = next_patch(current)
        self.add_loader(path, loader, entry["loader_version"])
        with open(os.path.join(path, "gradle.properties"), "w", encoding="utf-8") as f:
            f.write(set_prop(gp, "version", version))
        java = os.path.join(path, "common/src/main/java/my/celium/org/Mycel.java")
        code = open(java, encoding="utf-8").read()
        with open(java, "w", encoding="utf-8") as f:
            f.write(re.sub(r'(VERSION = ")[^"]+(")', rf"\g<1>{version}\2", code))
        self.changelog(path, version, f"### Added\n- {name} support on Minecraft {self.line} "
                       f"({name} {entry['loader_version']}).\n")
        self.intro(path, loader)
        lines = sorted(os.path.basename(p)[:-11] for p in glob.glob(os.path.join(path, "mc", "*.properties")))
        problem = self.build(path) or self.build(path, lines=lines)
        if problem:
            raise Halt(f"Mycel does not build with {name} {entry['loader_version']}: {problem}")
        if self.rehearse:
            run(["./gradlew", ":universal:publishToMavenLocal", "--no-daemon", "-q", f"-Pmc={self.line}",
                 f"-Pversion={version}-{self.line}"], cwd=path)
            entry["mycel"] = version
            return
        run(["git", "add", "-A"], cwd=path)
        run(["git", *BOT, "commit", "-q", "-m", f"{name} on Minecraft {self.line}: Mycel {version}"], cwd=path)
        self.set_announce(MYCEL_REPO, False)
        run(["git", "push", "-q", "origin", "main"], cwd=path)
        run(["git", "tag", version], cwd=path)
        run(["git", "push", "-q", "origin", f"refs/tags/{version}"], cwd=path)
        entry["mycel"] = version
        entry["phase"] = "mycel-release"
        self.note(entry, f"Mycel {version} with {name} is tagged; its release is running")

    def intro(self, path, loader):
        """The CHANGELOG intro says which loaders the line has ("26.4 on Fabric for now;")."""
        name = os.path.join(path, "CHANGELOG.md")
        text = open(name, encoding="utf-8").read()
        loaders = self.loaders_on_line(path)
        if set(loaders) >= set(LOADER_NAMES):
            new = re.sub(rf"\({re.escape(self.line)} on [^;)]*for now; ([^)]*?) on Fabric \+ Forge \+ NeoForge\)",
                         rf"({self.line}, \1 on Fabric + Forge + NeoForge)", text, count=1)
        else:
            names = " and ".join(LOADER_NAMES[l] for l in LOADER_NAMES if l in loaders)
            new = re.sub(rf"{re.escape(self.line)} on [A-Za-z +and]+ for now", f"{self.line} on {names} for now",
                         text, count=1)
        if new != text:
            with open(name, "w", encoding="utf-8") as f:
                f.write(new)

    def release_run(self, repo, tag):
        status, data = api(f"/repos/{OWNER}/{repo}/actions/runs?event=push&branch={tag}&per_page=20")
        if status != 200:
            return None
        runs = [r for r in data.get("workflow_runs", []) if r.get("path", "").endswith("/release.yml")]
        if not runs:
            return None
        r = max(runs, key=lambda r: r["created_at"])
        return r["status"], r["conclusion"], r["html_url"], r["id"], r.get("run_attempt", 1)

    def rerun(self, repo, state):
        """Failed jobs of a release run are re-run, up to 10 attempts in all (downloads time out)."""
        _, conclusion, url, run_id, attempt = state
        if conclusion not in ("failure", "timed_out") or attempt >= 10:
            return False
        path = f"/repos/{OWNER}/{repo}/actions/runs/{run_id}/rerun-failed-jobs"
        status, _ = api(path, {}, "POST")
        if status >= 300 and repo == MYCEL_REPO and ACTIONS_TOKEN:
            status, _ = api(path, {}, "POST", ACTIONS_TOKEN)
        if status >= 300:
            log(f"Could not re-run {url} (HTTP {status})")
            return False
        report(f"Re-running the failed jobs of {repo}'s release (attempt {attempt + 1}): {url}")
        return True

    def mycel_released(self, entry):
        version = entry["mycel"]
        state = self.release_run(MYCEL_REPO, version)
        if state is None:
            return f"Mycel {version}: release run not started yet"
        if state[0] != "completed":
            return f"Mycel {version}: release running"
        if state[1] != "success":
            if self.rerun(MYCEL_REPO, state):
                return f"Mycel {version}: re-running the failed jobs of its release"
            raise Halt(f"Mycel {version}'s release failed 10 times: {state[2]}")
        status, listing = api(f"/repos/{OWNER}/{MYCEL_REPO}/contents/mc?ref={version}")
        if status != 200:
            return f"cannot list Mycel's lines (HTTP {status})"
        tags = [version] + [f"{version}-{f['name'][:-11]}" for f in listing if f["name"].endswith(".properties")]
        refs = self.refs(MYCEL_REPO)
        missing = [t for t in tags if f"refs/tags/{t}" not in refs]
        if missing:
            return f"Mycel per-line tags not there yet: {', '.join(missing)}"
        waiting = []
        for tag in tags:
            _, text, _ = http(f"https://jitpack.io/api/builds/com.github.{OWNER}/{MYCEL_REPO}/{tag}")
            try:
                state = str(json.loads(text).get("status", "")).lower()
            except ValueError:
                state = ""
            if state == "ok":
                continue
            if state == "error":
                # JitPack reports "error" for a moment and then builds fine on its own (1.8.2-26.4 on
                # 2026-12-11: error at 13:33, ok at 13:36). Halt only when it stays an error.
                first = entry.setdefault("jitpack_errors", {}).setdefault(tag, stamp())
                age = now() - datetime.datetime.fromisoformat(first.replace("Z", "+00:00"))
                if age > datetime.timedelta(minutes=30):
                    raise Halt(f"JitPack could not build Mycel {tag} for 30 minutes: "
                               f"https://jitpack.io/com/github/{OWNER}/{MYCEL_REPO}/{tag}/build.log")
            else:
                entry.get("jitpack_errors", {}).pop(tag, None)
            http(f"https://jitpack.io/com/github/{OWNER}/{MYCEL_REPO}/{tag}/{MYCEL_REPO}-{tag}.pom", timeout=20)
            waiting.append(tag)
        if waiting:
            return f"JitPack building Mycel {', '.join(waiting)}"
        return None

    # ---- 3. mods, each on its own

    def prepare_mod(self, loader, entry, folder, repo):
        """Returns ("tagged", version) or ("held", why) or ("skipped", why)."""
        path = self.clone(repo, f"mod-{repo}")
        if not os.path.isfile(os.path.join(path, "mc", f"{self.line}.properties")):
            return "skipped", f"no mc/{self.line}.properties"
        name = LOADER_NAMES[loader]
        if loader in self.loaders_on_line(path):
            # Pushed by an earlier run that stopped before the tag: tag it now. Else someone added
            # the loader by hand; leave the mod alone.
            subject = run(["git", "log", "-1", "--format=%s"], cwd=path, quiet=True).stdout.strip()
            if not subject.startswith(f"{name} on Minecraft {self.line}") or self.rehearse:
                return "skipped", f"already builds {name} on {self.line}"
            current = props(open(os.path.join(path, "gradle.properties"), encoding="utf-8").read())["version"].strip()
            if f"refs/tags/{current}" not in self.refs(repo):
                run(["git", "tag", current], cwd=path)
                run(["git", "push", "-q", "origin", f"refs/tags/{current}"], cwd=path)
            return "tagged", current
        mycel = entry["mycel"]
        gp = open(os.path.join(path, "gradle.properties"), encoding="utf-8").read()
        old_version = props(gp)["version"].strip()
        version = next_patch(old_version)
        self.add_loader(path, loader, entry["loader_version"])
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
        self.changelog(path, version, f"### Added\n- {name} support on Minecraft {self.line}.\n\n"
                       f"### Changed\n- Requires Mycel {mycel} or newer.\n")
        extra = []
        if self.rehearse:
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
                return "held", f"release check failed: {tail(out.stdout + out.stderr, 6)}"
        if self.rehearse:
            return "tagged", version
        run(["git", "add", "-A"], cwd=path)
        run(["git", *BOT, "commit", "-q", "-m", f"{name} on Minecraft {self.line}: {version}"], cwd=path)
        self.set_announce(repo, False)
        if run(["git", "push", "-q", "origin", "main"], cwd=path, check=False).returncode:
            return "held", "push to main was rejected (main moved?); retried next run"
        run(["git", "tag", version], cwd=path)
        run(["git", "push", "-q", "origin", f"refs/tags/{version}"], cwd=path)
        return "tagged", version

    # ---- 4. finish

    def finish(self, loader, entry):
        mods = entry.setdefault("mods", {})
        running = []
        for repo, info in mods.items():
            if info["state"] not in ("tagged", "re-running"):
                continue
            state = self.release_run(repo, info["version"])
            if state is None or state[0] != "completed":
                running.append(repo)
            elif state[1] == "success":
                info["state"] = "released"
            elif self.rerun(repo, state):
                info["state"] = "re-running"
                running.append(repo)
            else:
                info["state"] = "failed"
                info["why"] = state[2]
        if running:
            return f"release runs going: {len(running)}"
        released = sorted((repo, info["version"]) for repo, info in mods.items() if info["state"] == "released")
        if released and not entry.get("announced"):
            self.announce(loader, entry, released)
            entry["announced"] = True
        if not entry.get("wiki"):
            self.update_wiki(loader, entry)
            entry["wiki"] = True
        for repo in [MYCEL_REPO] + list(MODS.values()):
            self.set_announce(repo, True)
        return None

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
        name = LOADER_NAMES[loader]
        listing = "\n".join(f"- **{names.get(repo, folders.get(repo, repo))}** {version}" for repo, version in released)
        payload = {
            "username": "MyCelium",
            "allowed_mentions": {"parse": []},
            "embeds": [{
                "title": f"Our mods are on {name} for Minecraft {self.line}",
                "url": "https://mycelium-gg.org",
                "description": (f"{name} now supports Minecraft {self.line}, and so do these mods. "
                                f"They need Mycel {entry['mycel']}.\n\n{listing}\n\n"
                                f"[All downloads](https://mycelium-gg.org) · [Docs](https://wiki.mycelium-gg.org)")[:4000],
                "color": 0xFF0000,
                "footer": {"text": f"Minecraft {self.line} · {name} · Mycel {entry['mycel']}"},
            }],
        }
        status, text, _ = http(webhook, json.dumps(payload).encode("utf-8"), {"Content-Type": "application/json"}, "POST")
        if status >= 300:
            log(f"Discord answered HTTP {status}: {text[:200]}")
        else:
            report(f"Posted the {name} announcement ({len(released)} mods).")

    def update_wiki(self, loader, entry):
        path = self.clone(WIKI_REPO, "wiki")
        mods_json = os.path.join(path, "public", "mods.json")
        data = json.load(open(mods_json, encoding="utf-8"))
        mc = data.setdefault("minecraft", {"lines": [], "partial": {}})
        partial = mc.setdefault("partial", {})
        have = [l for l in LOADER_NAMES if l == "fabric" or l == loader
                or LOADER_NAMES[l] in partial.get(self.line, "")]
        if len(have) >= 3:
            partial.pop(self.line, None)
        else:
            partial[self.line] = " and ".join(LOADER_NAMES[l] for l in LOADER_NAMES if l in have)
        with open(mods_json, "w", encoding="utf-8") as f:
            f.write(json.dumps(data, indent=2, ensure_ascii=False) + "\n")
        page = os.path.join(path, "public", "getting-started.html")
        if os.path.isfile(page):
            html = open(page, encoding="utf-8").read()
            row = re.search(rf"<tr><td>{re.escape(self.line)}</td>(<td>.*?</td>)(<td>.*?</td>)(<td>.*?</td>)</tr>", html)
            if row:
                cells = [row.group(1), row.group(2), row.group(3)]
                index = {"forge": 1, "neoforge": 2}[loader]
                label = f"{LOADER_NAMES[loader]} {entry['loader_version']}+"
                cells[index] = f"<td>{label}</td>"
                html = html.replace(row.group(0), f"<tr><td>{self.line}</td>{''.join(cells)}</tr>", 1)
                with open(page, "w", encoding="utf-8") as f:
                    f.write(html)
        run([sys.executable, "scripts/bump_versions.py"], cwd=path, check=False)
        run([sys.executable, "scripts/sync_mods.py"], cwd=path)
        run(["git", "add", "-A"], cwd=path)
        if run(["git", "diff", "--cached", "--quiet"], cwd=path, check=False).returncode:
            run(["git", *BOT, "commit", "-q", "-m", f"{LOADER_NAMES[loader]} on Minecraft {self.line}"], cwd=path)
            run(["git", "push", "-q", "origin", "main"], cwd=path)
        report("Wiki updated and pushed (its deploy workflow publishes it).")

    # ---- the step that is due

    def step(self):
        """Does what is due for the first unfinished loader: "waiting", "progress" or "done"."""
        if f"refs/heads/wave/{self.line}-done" not in self.refs(MYCEL_REPO):
            # Never while the line's own release wave (release_wave.py) is still changing the repos.
            entry = self.status.loader(ORDER[0])
            self.note(entry, f"waiting for the Minecraft {self.line} release wave (Fabric) to finish")
            return "waiting"
        for loader in ORDER:
            entry = self.status.loader(loader)
            if entry.get("halted"):
                self.note(entry, f"halted: {entry['halted']}")
                return "halted"
            if entry["phase"] == "done":
                continue
            return self.advance(loader, entry)
        return "done"

    def advance(self, loader, entry):
        name = LOADER_NAMES[loader]
        if entry["phase"] == "waiting":
            version, why = self.available(loader)
            if not version:
                self.note(entry, why)
                return "waiting"
            entry["loader_version"] = version
            entry["phase"] = "mycel"
            entry["started"] = stamp()
            self.note(entry, f"{name} {version} is out: building Mycel with it")
            self.status.save()
        if entry["phase"] == "mycel":
            self.prepare_mycel(loader, entry)
            return "progress"
        if entry["phase"] == "mycel-release":
            waiting = self.mycel_released(entry)
            if waiting:
                self.note(entry, waiting)
                return "waiting"
            entry["phase"] = "mods"
            self.note(entry, f"Mycel {entry['mycel']} is out: building the mods with {name}")
            self.status.save()
        if entry["phase"] == "mods":
            mods = entry.setdefault("mods", {})
            for folder, repo in MODS.items():
                if repo in mods and mods[repo]["state"] != "retry":
                    continue
                try:
                    state, detail = self.prepare_mod(loader, entry, folder, repo)
                except Halt as e:
                    state, detail = "held", str(e)
                info = {"state": state}
                if state == "tagged":
                    info["version"] = detail
                else:
                    info["why"] = detail[:1500]
                if state == "held" and "retried next run" in detail and mods.get(repo, {}).get("tries", 0) < 2:
                    info = {"state": "retry", "tries": mods.get(repo, {}).get("tries", 0) + 1, "why": detail}
                mods[repo] = info
                log(f"{folder}: {state} {detail if state != 'tagged' else ''}")
                self.status.save()
            if any(info["state"] == "retry" for info in mods.values()):
                return "waiting"
            if self.rehearse:
                return "done"
            entry["phase"] = "releasing"
            tagged = sum(1 for info in mods.values() if info["state"] == "tagged")
            held = [repo for repo, info in mods.items() if info["state"] == "held"]
            self.note(entry, f"{tagged} mods tagged with {name}" + (f"; held back: {', '.join(held)}" if held else ""))
            self.status.save()
            return "progress"
        if entry["phase"] == "releasing":
            waiting = self.finish(loader, entry)
            if waiting:
                self.note(entry, waiting)
                return "waiting"
            mods = entry.get("mods", {})
            released = sum(1 for info in mods.values() if info["state"] == "released")
            problems = [repo for repo, info in mods.items() if info["state"] in ("held", "failed")]
            entry["phase"] = "done"
            entry["finished"] = stamp()
            self.note(entry, f"done: {released} mods released on {name}"
                      + (f"; need a look: {', '.join(problems)}" if problems else ""))
            self.status.save()
            return "progress"
        raise Halt(f"unknown phase {entry['phase']!r}")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--line", required=True)
    parser.add_argument("--work", default=os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "loader-wave"))
    parser.add_argument("--stay", type=int, default=0, metavar="MINUTES",
                        help="keep going (a check every 2 minutes) for this long")
    parser.add_argument("--rehearse", metavar="LOADER=VERSION",
                        help="build Mycel and every mod with this loader version; push nothing")
    args = parser.parse_args()
    if not TOKEN:
        sys.exit("GH_TOKEN is not set")
    os.makedirs(args.work, exist_ok=True)
    wave = LoaderWave(args)
    state = "waiting"
    try:
        wave.status.load()
    except Exception as e:  # GitHub hiccup: try again next run
        log(f"Status file unreadable this time: {e}")
        state = "error"
    if state != "error":
        if args.rehearse:
            loader = next(iter(wave.rehearse))
            entry = {"phase": "mycel", "loader_version": wave.rehearse[loader]}
            try:
                wave.prepare_mycel(loader, entry)
                entry["phase"] = "mods"
                wave.advance(loader, entry)
            except Halt as e:
                report(f"REHEARSAL HALTED: {e}")
                return 1
            for repo, info in entry.get("mods", {}).items():
                report(f"{repo}: {info['state']} {info.get('version', info.get('why', ''))[:600]}")
            return 0
        wave.token_expiry()
        deadline = time.time() + args.stay * 60
        while True:
            entry = None
            try:
                state = wave.step()
                wave.status.data["crashes"] = 0
            except Halt as e:
                loader = next((l for l in ORDER if wave.status.loader(l)["phase"] != "done"), None)
                if loader:
                    entry = wave.status.loader(loader)
                    entry["halted"] = str(e)[:2000]
                    wave.note(entry, f"halted: {e}")
                report(f"HALTED: {e}")
                state = "halted"
            except Exception as e:  # anything unexpected: the next run tries again; 5 in a row halt
                crashes = wave.status.data.get("crashes", 0) + 1
                wave.status.data["crashes"] = crashes
                wave.status.data["last_error"] = f"{type(e).__name__}: {e}"[:500]
                log(traceback.format_exc())
                if crashes >= MAX_CRASHES:
                    loader = next((l for l in ORDER if wave.status.loader(l)["phase"] != "done"), None)
                    if loader:
                        wave.status.loader(loader)["halted"] = f"{crashes} errors in a row, last: {e}"[:2000]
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
    if state == "done":
        api(f"/repos/{OWNER}/{MYCEL_REPO}/actions/workflows/loader-release.yml/disable", {}, "PUT")
    return 1 if state == "halted" else 0


if __name__ == "__main__":
    sys.exit(main())
