#!/usr/bin/env python3
"""Checks a mod's mixins against a Minecraft jar without starting the game.

A mixin whose target method was renamed or changed still compiles, then fails (or silently
does nothing) at runtime. This reads the mixin sources one Minecraft line uses and looks every
target up in the deobfuscated game jar Loom made for that line:

  python3 check_mixins.py --line 26.4 --jar <minecraft-merged-deobf-...jar> <mod folder>...

Checked: @Mixin classes, method = "..." of injectors, @At(target = "L...;name(desc)") calls and
fields, @Shadow members, @Accessor/@Invoker names. Lambda targets (lambda$...) are reported
because their numbering changes between versions. Targets outside net.minecraft / com.mojang
(Fabric API, other mods) are skipped. Exit code 1 when anything is missing.
"""
import argparse
import glob
import os
import re
import subprocess
import sys

INJECTORS = ("Inject", "Redirect", "ModifyArg", "ModifyArgs", "ModifyVariable", "ModifyConstant",
             "WrapOperation", "WrapWithCondition", "ModifyExpressionValue", "ModifyReturnValue",
             "ModifyReceiver", "WrapMethod", "Overwrite")
GAME = ("net/minecraft/", "com/mojang/")
_cache = {}


class ClassInfo:
    def __init__(self, name, sup, interfaces, methods, fields):
        self.name, self.sup, self.interfaces, self.methods, self.fields = name, sup, interfaces, methods, fields


def load(jar, internal):
    """Methods {(name, desc)} and fields {name} of a class, via javap; None when absent."""
    if internal in _cache:
        return _cache[internal]
    out = subprocess.run(["javap", "-p", "-s", "-cp", jar, internal.replace("/", ".")],
                         capture_output=True, text=True)
    if out.returncode != 0 or "Compiled from" not in out.stdout and "class " not in out.stdout and "interface " not in out.stdout:
        _cache[internal] = None
        return None
    lines = out.stdout.splitlines()
    header = next((l for l in lines if re.search(r"\b(class|interface|enum|record)\b", l)), "")
    sup = re.search(r"\bextends ([\w.$]+)", header)
    impl = re.search(r"\bimplements ([\w.$, <>?]+)", header)
    methods, fields = set(), set()
    for i, line in enumerate(lines):
        if "descriptor:" in line:
            decl = lines[i - 1].strip()
            desc = line.split("descriptor:", 1)[1].strip()
            if desc.startswith("("):
                if "(" in decl:
                    before = decl[:decl.index("(")].split()
                    name = before[-1] if before else ""
                    if name == internal.replace("/", ".") or name.endswith("." + internal.split("/")[-1].replace("$", ".")) \
                            or name == internal.replace("/", ".").replace("$", "."):
                        name = "<init>"
                    elif decl.startswith("static {}"):
                        name = "<clinit>"
                    methods.add((name.split(".")[-1] if name != "<init>" else name, desc))
                elif decl.startswith("static {}"):
                    methods.add(("<clinit>", desc))
            else:
                name = decl.rstrip(";").split()[-1]
                fields.add(name)
    info = ClassInfo(internal, sup.group(1).replace(".", "/") if sup else None,
                     [re.sub(r"<.*", "", i.strip()).replace(".", "/") for i in impl.group(1).split(",")] if impl else [],
                     methods, fields)
    _cache[internal] = info
    return info


def hierarchy(jar, internal):
    seen, todo = [], [internal]
    while todo:
        name = todo.pop(0)
        if not name or name in [s.name for s in seen]:
            continue
        info = load(jar, name)
        if info:
            seen.append(info)
            todo += [info.sup] + info.interfaces
    return seen


def resolve(simple, imports, package, jar):
    """FQN (internal) of a class named in source: imports, then same package, then java.lang."""
    simple = simple.strip()
    if "." in simple and simple.split(".")[0][0].islower():
        parts = simple.split(".")
        for i in range(len(parts), 0, -1):
            candidate = "/".join(parts[:i]) + ("$" + "$".join(parts[i:]) if parts[i:] else "")
            if load(jar, candidate):
                return candidate
        return simple.replace(".", "/")
    head, _, rest = simple.partition(".")
    base = imports.get(head) or f"{package}/{head}"
    return base + ("$" + rest.replace(".", "$") if rest else "")


def parse_desc_target(target):
    """L owner ; name (desc)  or  L owner ; name : type"""
    m = re.match(r"L([\w/$]+);([\w$<>]+)(\(.*)?(?::(.+))?$", target.replace(" ", ""))
    return (m.group(1), m.group(2), m.group(3), m.group(4)) if m else None


def method_matches(infos, name, desc, declared_only):
    pool = infos[:1] if declared_only else infos
    for info in pool:
        for mname, mdesc in info.methods:
            if mname == name and (desc is None or mdesc == desc or (desc.endswith(")") and mdesc.startswith(desc))):
                return True
    return False


def annotations(text, names):
    """(name, body, position) for each @Name(...) with balanced parentheses, and bare @Name."""
    for m in re.finditer(r"@(" + "|".join(names) + r")\b(\s*\()?", text):
        if not m.group(2):
            yield m.group(1), "", m.start()
            continue
        depth, i = 1, m.end()
        while i < len(text) and depth:
            depth += {"(": 1, ")": -1}.get(text[i], 0)
            i += 1
        yield m.group(1), text[m.end():i - 1], m.start()


def strings(body):
    return re.findall(r'"((?:[^"\\]|\\.)*)"', body)


def check_file(path, jar, problems, notes):
    text = open(path, encoding="utf-8").read()
    if "@Mixin" not in text:
        return 0
    package = (re.search(r"^package ([\w.]+);", text, flags=re.M) or [None, ""])[1].replace(".", "/")
    imports = {i.split(".")[-1]: i.replace(".", "/") for i in re.findall(r"^import ([\w.]+);", text, flags=re.M)}
    rel = path
    mixin = next(annotations(text, ["Mixin"]), None)
    if not mixin:
        return 0
    body = mixin[1]
    targets = [resolve(c, imports, package, jar) for c in re.findall(r"([\w.]+)\.class", body)]
    targets += [t.replace(".", "/") for t in re.findall(r'targets\s*=\s*\{?\s*"([^"]+)"', body)]
    targets = [t for t in targets if t.startswith(GAME)]
    if not targets:
        return 0
    checked = 0
    for target in targets:
        infos = hierarchy(jar, target)
        if not infos:
            problems.append(f"{rel}: target class {target} not in the jar")
            continue
        for kind, ann, pos in annotations(text, INJECTORS + ("Shadow", "Accessor", "Invoker")):
            line = text.count("\n", 0, pos) + 1
            where = f"{rel}:{line}"
            if kind in ("Accessor", "Invoker"):
                names = strings(ann)
                if not names:
                    continue  # name from the method; not checked
                name = names[0]
                if kind == "Accessor" and not any(name in i.fields for i in infos):
                    problems.append(f"{where}: @Accessor field {name} not in {target}")
                if kind == "Invoker" and not method_matches(infos, name, None, False):
                    problems.append(f"{where}: @Invoker method {name} not in {target}")
                checked += 1
                continue
            if kind == "Shadow":
                after = text[pos:pos + 400]
                # The declaration right after @Shadow / @Shadow(...), past any other annotations.
                decl = re.match(r"@Shadow\s*(?:\([^)]*\))?\s*(?:@[\w.]+(?:\([^)]*\))?\s*)*"
                                r"(?:(?:public|protected|private|static|final|abstract|native)\s+)*"
                                r"[\w.<>\[\], ?]+?\s+(\w+)\s*([(;=])", after)
                if decl:
                    name, kind2 = decl.group(1), decl.group(2)
                    prefix = re.search(r'prefix\s*=\s*"([^"]+)"', ann)
                    if prefix and name.startswith(prefix.group(1)):
                        name = name[len(prefix.group(1)):]
                    ok = (method_matches(infos, name, None, False) if kind2 == "("
                          else any(name in i.fields for i in infos))
                    if not ok:
                        problems.append(f"{where}: @Shadow {name} not in {target}")
                    checked += 1
                continue
            method_part = re.search(r"method\s*=\s*(\{[^}]*\}|\"[^\"]*\")", ann)
            # Several names (one per Minecraft line or loader): Mixin needs only one of them to exist.
            missing, found = [], False
            for spec in strings(method_part.group(1)) if method_part else []:
                spec = spec.replace(" ", "")
                m = re.match(r"([\w$<>*]+)(\(.*)?$", spec.split(";")[-1] if spec.startswith("L") else spec)
                if not m:
                    continue
                name, desc = m.group(1), m.group(2)
                if name.startswith("lambda$"):
                    notes.append(f"{where}: targets {name} (lambda numbering can change; check in game)")
                    continue
                if "*" in name:
                    continue
                checked += 1
                if method_matches(infos, name, desc, True):
                    found = True
                else:
                    inherited = method_matches(infos, name, desc, False)
                    missing.append(f"{name}{desc or ''}" + (" (only inherited)" if inherited else ""))
            if missing and not found:
                problems.append(f"{where}: {kind} target not in {target}: {', '.join(missing)}")
            for at_target in re.findall(r'target\s*=\s*"([^"]+)"', ann):
                parsed = parse_desc_target(at_target)
                if not parsed or not parsed[0].startswith(GAME):
                    continue
                owner, name, desc, ftype = parsed
                owner_infos = hierarchy(jar, owner)
                checked += 1
                if not owner_infos:
                    problems.append(f"{where}: @At owner {owner} not in the jar")
                elif desc:
                    if not method_matches(owner_infos, name, desc, False):
                        problems.append(f"{where}: @At call {owner}.{name}{desc} not found")
                elif not any(name in i.fields for i in owner_infos):
                    problems.append(f"{where}: @At field {owner}.{name} not found")
    return checked


def sources(folder, line):
    roots = [f"{folder}/common/src/main/java", f"{folder}/common/src/mc/{line}/java",
             f"{folder}/fabric/src/main/java", f"{folder}/fabric/src/mc/{line}/java"]
    for root in roots:
        yield from glob.glob(f"{root}/**/*.java", recursive=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--line", required=True)
    parser.add_argument("--jar", required=True)
    parser.add_argument("folders", nargs="+")
    args = parser.parse_args()
    failed = False
    for folder in args.folders:
        problems, notes, checked = [], [], 0
        for path in sources(folder, args.line):
            checked += check_file(path, args.jar, problems, notes)
        status = "OK" if not problems else f"{len(problems)} PROBLEM(S)"
        print(f"{os.path.basename(folder.rstrip('/'))}: {checked} targets checked, {status}")
        for p in problems:
            print("  -", os.path.relpath(p.split(":")[0], folder) + ":" + ":".join(p.split(":")[1:]))
        for n in notes:
            print("  note:", os.path.relpath(n.split(":")[0], folder) + ":" + ":".join(n.split(":")[1:]))
        failed |= bool(problems)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
