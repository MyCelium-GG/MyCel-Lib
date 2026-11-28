#!/usr/bin/env python3
"""Copies build versions from this repo to every MyCelium repo.

Dependabot only runs here. After a merge, sync-versions.yml runs this script,
which upgrades (never downgrades) in every mod:

  - the Gradle wrapper
  - plugin versions (id '...' version '...')
  - libraries only the mods use, listed in .github/mod-deps
  - GitHub Actions versions (also in the wiki and the home site)

and removes a leftover .github/dependabot.yml, e.g. in a mod copied from an
older one. Mods are found by their shared buildSrc, so new ones need no entry.

  scripts/sync_versions.py            dry run: show what would change
  scripts/sync_versions.py --push     commit and push to each repo's main
  scripts/sync_versions.py --dir DIR  only edit this checkout, no git

Needs gh logged in, or GH_TOKEN with contents + workflows write access.
"""
import argparse
import json
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

OWNER = "MyCelium-GG"
SOURCE_REPO = "MyCel-Lib"
ACTIONS_ONLY = {"MyCelium-Web", "MyCelium-Site"}
MOD_MARKER = "buildSrc/src/main/groovy/modloader-common.gradle"
WRAPPER = [
    "gradlew",
    "gradlew.bat",
    "gradle/wrapper/gradle-wrapper.jar",
    "gradle/wrapper/gradle-wrapper.properties",
]
ROOT = Path(__file__).resolve().parent.parent

PLUGIN = re.compile(r"""(id\s*\(?\s*['"]([\w.-]+)['"]\s*\)?\s*version\s*['"])([^'"]+)(['"])""")
LIBRARY = re.compile(r"""(['"]([\w.-]+:[\w.-]+):)([^'":]+)(['"])""")
ACTION = re.compile(r"(uses:\s*((?!MyCelium-GG/)[\w.-]+/[\w./-]+)@)(v[\w.]+)()")
WRAPPER_VERSION = re.compile(r"gradle-([\d.]+)-(?:bin|all)\.zip")


def run(*args, **kwargs):
    return subprocess.run(args, check=True, text=True, capture_output=True, **kwargs).stdout


def key(version):
    """Comparable form of a plain release version; None for ranges, '1.2+', betas."""
    # Build metadata such as 0.17.5+mixin.0.8.7 compares by all its numbers.
    if not re.fullmatch(r"v?\d+(\.\d+)*(\+[a-z]+\.\d+(\.\d+)*)?", version):
        return None
    parts = [int(n) for n in re.findall(r"\d+", version)]
    while parts and parts[-1] == 0:
        parts.pop()
    return parts


def newer(new, old):
    a, b = key(new), key(old)
    return a is not None and b is not None and a > b


def gradle_files(root):
    for path in sorted(root.rglob("*.gradle")):
        parts = path.relative_to(root).parts
        if not {"build", ".gradle", "buildSrc", ".git", ".github"} & set(parts):
            yield path


def workflow_files(root):
    for folder in ("workflows", "actions"):
        yield from sorted((root / ".github" / folder).rglob("*.yml"))


def collect(files, pattern):
    found = {}
    for path in files:
        for _, name, version, _ in pattern.findall(path.read_text()):
            if key(version) and (name not in found or newer(version, found[name])):
                found[name] = version
    return found


def upgrade(files, pattern, wanted, changes):
    for path in files:
        def replace(match):
            before, name, version, after = match.groups()
            if name in wanted and newer(wanted[name], version):
                changes.add(f"{name} {version} -> {wanted[name]}")
                return before + wanted[name] + after
            return match.group(0)

        # Bytes, so line endings and the final newline stay as they are.
        old = path.read_bytes().decode()
        text = pattern.sub(replace, old)
        if text != old:
            path.write_bytes(text.encode())


def wrapper_version(root):
    path = root / WRAPPER[3]
    match = WRAPPER_VERSION.search(path.read_text()) if path.exists() else None
    return match.group(1) if match else None


def sync(dst, actions_only):
    """Edits dst. Returns (version changes, whether dependabot.yml was removed)."""
    changes = set()
    upgrade(workflow_files(dst), ACTION, collect(workflow_files(ROOT), ACTION), changes)
    if not actions_only:
        extra = [ROOT / ".github/mod-deps/build.gradle"]
        plugins = collect([*gradle_files(ROOT), *extra], PLUGIN)
        upgrade(gradle_files(dst), PLUGIN, plugins, changes)
        upgrade(gradle_files(dst), LIBRARY, collect(extra, LIBRARY), changes)
        new, old = wrapper_version(ROOT), wrapper_version(dst)
        if new and old and newer(new, old):
            for name in WRAPPER:
                shutil.copy(ROOT / name, dst / name)
            changes.add(f"Gradle wrapper {old} -> {new}")
    config = dst / ".github/dependabot.yml"
    removed = config.exists()
    config.unlink(missing_ok=True)
    return sorted(changes), removed


def exists(repo, path):
    result = subprocess.run(
        ["gh", "api", f"repos/{OWNER}/{repo}/contents/{path}", "--silent"],
        capture_output=True, text=True)
    if result.returncode and "HTTP 404" not in result.stderr:
        raise RuntimeError(f"{repo}: {result.stderr.strip()}")
    return result.returncode == 0


def targets():
    lines = run("gh", "api", "--paginate", "user/repos?affiliation=owner&per_page=100",
                "--jq", ".[] | {name, owner: .owner.login, archived, fork} | tojson")
    repos = [json.loads(line) for line in lines.splitlines()]
    for repo in sorted(repos, key=lambda r: r["name"]):
        name = repo["name"]
        if repo["owner"] != OWNER or repo["archived"] or repo["fork"] or name == SOURCE_REPO:
            continue
        if name in ACTIONS_ONLY:
            yield name, True
        elif exists(name, MOD_MARKER):
            yield name, False


def handle(name, actions_only, work, push):
    dst = Path(work) / name
    run("git", "clone", "-q", "--depth", "1", f"https://github.com/{OWNER}/{name}.git", str(dst))
    changes, removed = sync(dst, actions_only)
    if not changes and not removed:
        print(f"{name}: up to date")
        return
    lines = changes + (["no own Dependabot, MyCel-Lib's covers it"] if removed else [])
    print(f"{name}:" + "".join(f"\n  {line}" for line in lines), flush=True)
    if not push:
        return
    # Only a removed config file: nothing to build.
    title = "Build versions from MyCel-Lib" if changes else "Dependabot runs in MyCel-Lib only [skip ci]"
    run("git", "add", "-A", cwd=dst)
    run("git", "commit", "-q", "-m", title, "-m", "\n".join(f"- {line}" for line in lines), cwd=dst)
    run("git", "push", "-q", "origin", "HEAD", cwd=dst)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--push", action="store_true")
    parser.add_argument("--dir", type=Path)
    args = parser.parse_args()
    if args.dir:
        changes, removed = sync(args.dir.resolve(), False)
        print("\n".join(changes + (["removed dependabot.yml"] if removed else [])) or "up to date")
        return 0
    failed = []
    count = 0
    with tempfile.TemporaryDirectory() as work:
        for name, actions_only in targets():
            count += 1
            try:
                handle(name, actions_only, work, args.push)
            except subprocess.CalledProcessError as error:
                failed.append(name)
                print(f"{name}: FAILED\n{error.stderr}", file=sys.stderr)
    print(f"{count} repos checked" + (f", failed: {', '.join(failed)}" if failed else ""))
    # No repos means the token cannot see them.
    return 1 if failed or not count else 0


if __name__ == "__main__":
    sys.exit(main())
