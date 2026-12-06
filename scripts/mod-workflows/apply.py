"""Writes the shared mod workflows (build, smoke, release) and .github/lines.py into mods.

  python3 apply.py <mod folder>...

Each mod differs only in its mod id and name (gradle.properties mod_id / mod_name). Edit the
templates here, then run this for every mod instead of editing one mod's workflows.
"""
import os
import re
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))


def prop(folder, key):
    with open(os.path.join(folder, "gradle.properties"), encoding="utf-8") as file:
        for line in file:
            match = re.match(rf"\s*{key}\s*=\s*(.*)", line)
            if match:
                return match.group(1).strip()
    sys.exit(f"{folder}: no {key} in gradle.properties")


for folder in sys.argv[1:]:
    mod_id, mod_name = prop(folder, "mod_id"), prop(folder, "mod_name")
    workflows = os.path.join(folder, ".github", "workflows")
    for name in ("build.yml", "smoke.yml", "release.yml"):
        with open(os.path.join(HERE, name), encoding="utf-8") as file:
            text = file.read().replace("MODID", mod_id).replace("MODNAME", mod_name)
        with open(os.path.join(workflows, name), "w", encoding="utf-8") as file:
            file.write(text)
    shutil.copyfile(os.path.join(HERE, "lines.py"), os.path.join(folder, ".github", "lines.py"))
    print(f"{folder}: {mod_id} / {mod_name}")
