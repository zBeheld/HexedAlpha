#!/usr/bin/env python3
"""
merge_pack.py  --  Overlay the generated HexedAlpha VFX assets onto an existing HexedAlpha
resource pack, producing a single distributable zip with correct (forward-slash) entry names.

Usage:
    python tools/merge_pack.py <existing_pack.zip> <output_pack.zip>

Copies every entry of the existing pack verbatim, then adds:
    assets/hexedalpha/textures/vfx/*   (VFX textures)
    assets/hexedalpha/models/vfx/*     (VFX item models)
    assets/minecraft/items/paper.json  (custom_model_data range_dispatch for the flipbook cmds)
The existing pack.mcmeta (pack_format) is kept as-is.
"""

import os
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
VFX = os.path.join(ROOT, "resourcepack")


def add_tree(zf, disk_dir, arc_prefix):
    count = 0
    for base, _dirs, files in os.walk(disk_dir):
        for f in files:
            full = os.path.join(base, f)
            rel = os.path.relpath(full, disk_dir).replace(os.sep, "/")
            zf.write(full, arc_prefix + "/" + rel)
            count += 1
    return count


def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: merge_pack.py <existing_pack.zip> <output_pack.zip>")
    existing, output = sys.argv[1], sys.argv[2]

    added = {
        "assets/hexedalpha/textures/vfx",
        "assets/hexedalpha/models/vfx",
        "assets/minecraft/items/paper.json",
    }

    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as out:
        # 1) copy existing pack, skipping anything we are about to overwrite
        copied = 0
        with zipfile.ZipFile(existing, "r") as src:
            for item in src.infolist():
                name = item.filename
                if any(name == a or name.startswith(a + "/") for a in added):
                    continue
                out.writestr(item, src.read(item.filename))
                copied += 1

        # 2) overlay VFX assets (forward-slash arcnames)
        t = add_tree(out, os.path.join(VFX, "assets", "hexedalpha", "textures", "vfx"),
                     "assets/hexedalpha/textures/vfx")
        m = add_tree(out, os.path.join(VFX, "assets", "hexedalpha", "models", "vfx"),
                     "assets/hexedalpha/models/vfx")
        out.write(os.path.join(VFX, "assets", "minecraft", "items", "paper.json"),
                  "assets/minecraft/items/paper.json")

    print(f"Merged pack -> {output}")
    print(f"  copied {copied} existing entries, added {t} textures + {m} models + paper.json")


if __name__ == "__main__":
    main()
