#!/usr/bin/env python3
"""Converts the Frost Samurai 2D frame art into ModelEngine blueprints:
  frost_frame_1..54  — the head-slot variant (the _lc*/_rc1/_rc1235 flipbook layers)
  frost_hand_32..37  — the right-hand variant (the _rc2 layer, dashes 6-10 of Arctic Dance)
into ./generated-blueprints/frost_frames/.

The frames ship inside ModelEngine's single generated pack and play through the existing
HexModels flipbook mechanism, so there is no second client pack to install or keep in sync.

Sources:
  - Geometry template: reference-pack-frostsamurai/ItemsAdder/.../models/lostassetsoriginal/1.json
      one flat quad, from [-14.5,-14,16.5] to [30.5,31,16.501] (vanilla item-model space,
      centered on (8,8)), north + south faces, shade:false, 16x16 UV space.
  - Frame art: .../textures/lostassetsoriginal/frost/<n>.png for n = 1..54 (weapon art skipped).

Each blueprint reproduces that quad in bbmodel format 4.10 (structure matched against
lostassetsoriginal_frostsamurai.bbmodel and vfx_dusk_cut.bbmodel): one bone, one zero-thickness
quad element, the frame texture embedded base64. Coordinates are re-centered on the bone origin
(the vanilla model's center (8, 8) maps to bone (0, 0)).

The source frames were WORN on armor-stand equipment slots, so the on-screen result includes the
frame model's display.<slot> transform (read data-driven from the template json — head: scale
[2,2,1], rotation [-90,0,0], translation [0,-13,0]; righthand: scale [4,4,4], translation
[0,0,-24]) applied about the item center, PLUS the slot's height above the stand's feet (= the
summon point the MEG bone anchors to). The _rc2 stand also randomizes its arm pose — approximated
at runtime by spawning the hand variant with a random yaw.

SCALE is a uniform multiplier on the final geometry (default 1.0). Tune and reconvert +
/meg reload if the frames read too small/large in-game.
"""

import base64
import json
import shutil
import struct
import uuid
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
FROST_ASSETS = (REPO / "reference-pack-frostsamurai" / "ItemsAdder" / "contents"
                / "LostAssets_OriginalClassPack_01_FrostSamurai" / "assets" / "minecraft")
FROST_TEX_DIR = FROST_ASSETS / "textures" / "lostassetsoriginal" / "frost"
TEMPLATE_MODEL = FROST_ASSETS / "models" / "lostassetsoriginal" / "1.json"
OUT_DIR = REPO / "generated-blueprints" / "frost_frames"
FRAME_COUNT = 54
SCALE = 1.0

# Template quad (vanilla model space 0..16, center (8,8)) re-centered on the bone origin:
# x -14.5..30.5 -> -22.5..22.5 ; y -14..31 -> -22..23 ; zero thickness at z=0 (like vfx_dusk_cut).
QUAD_X = (-22.5, 22.5)
QUAD_Y = (-22.0, 23.0)

# Slot pivot heights above the stand's feet, in model px (16 px = 1 block).
HEAD_PIVOT_Y_PX = 28.0   # ~1.75 blocks
HAND_PIVOT_Y_PX = 16.0   # ~1.0 block (right hand)

# The _rc2 hand layer uses the same six textures as _rc1.
HAND_FRAMES = range(32, 38)

# UUIDs are deterministic (uuid5 of the blueprint name) so regeneration is byte-stable.
NS = uuid.UUID("6f726f73-7466-7261-6d65-000000000000")


def template_display(slot):
    """The template's display.<slot> block — the transform class the first port missed."""
    model = json.loads(TEMPLATE_MODEL.read_text(encoding="utf-8"))
    disp = model.get("display", {}).get(slot)
    if disp is None:
        raise SystemExit(f"BUILD FAILED: {TEMPLATE_MODEL} has no display.{slot} block")
    return disp


def apply_display_transform(x, y, z, disp, pivot_y_px):
    """v' = translation + Rx(rotation) * (scale * v), the vanilla item-display order, plus the
    slot pivot height. Only axis-aligned X rotations (0/±90/180) are supported — anything else
    in a future pack must fail loudly rather than render subtly wrong."""
    sx, sy, sz = disp.get("scale", [1, 1, 1])
    rx, ry, rz = disp.get("rotation", [0, 0, 0])
    tx, ty, tz = disp.get("translation", [0, 0, 0])
    if ry or rz or rx % 90:
        raise SystemExit(f"BUILD FAILED: unsupported display rotation {disp.get('rotation')}")
    x, y, z = x * sx, y * sy, z * sz
    for _ in range(int(rx / 90) % 4 if rx >= 0 else 4 - (int(-rx / 90) % 4)):
        # +90° about X: (x, y, z) -> (x, -z, y); applied repeatedly for multiples.
        x, y, z = x, -z, y
    return x + tx, y + ty + pivot_y_px, z + tz


def png_size(path):
    """Width/height from the PNG IHDR chunk (stdlib-only; Pillow not required)."""
    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n" or data[12:16] != b"IHDR":
        raise SystemExit(f"BUILD FAILED: {path.name} is not a valid PNG")
    w, h = struct.unpack(">II", data[16:24])
    return w, h, data


def blueprint(prefix, n, tex_path, disp, pivot_y_px):
    name = f"{prefix}_{n}"
    w, h, png = png_size(tex_path)
    element_id = str(uuid.uuid5(NS, name + ":element"))
    bone_id = str(uuid.uuid5(NS, name + ":bone"))
    texture_id = str(uuid.uuid5(NS, name + ":texture"))

    # The authored quad corners, through the slot's display transform (this is what the
    # armor-stand slot actually rendered), then the extra tuning SCALE.
    c1 = apply_display_transform(QUAD_X[0], QUAD_Y[0], 0.0, disp, pivot_y_px)
    c2 = apply_display_transform(QUAD_X[1], QUAD_Y[1], 0.0, disp, pivot_y_px)
    lo = [min(a, b) * SCALE for a, b in zip(c1, c2)]
    hi = [max(a, b) * SCALE for a, b in zip(c1, c2)]

    # Face orientation follows the transformed plane: flat quad (y-const) textures up/down
    # (the -90°X head rotation lays the slash horizontal); upright (z-const) textures north/south.
    empty = {"uv": [0, 0, 0, 0], "texture": None}
    faces = {k: dict(empty) for k in ("north", "south", "east", "west", "up", "down")}
    if abs(hi[1] - lo[1]) < 1e-6:
        faces["down"] = {"uv": [0, 16, 16, 0], "texture": 0}                     # was north
        faces["up"] = {"uv": [0, 0, 16, 16], "rotation": 180, "texture": 0}      # was south
    else:
        faces["north"] = {"uv": [0, 16, 16, 0], "texture": 0}
        faces["south"] = {"uv": [0, 0, 16, 16], "rotation": 180, "texture": 0}

    element = {
        "name": "frame",
        "box_uv": False,
        "rescale": False,
        "locked": False,
        "render_order": "default",
        "allow_mirror_modeling": True,
        "shade": False,
        "from": lo,
        "to": hi,
        "autouv": 0,
        "color": 0,
        "origin": [0, 0, 0],
        "faces": faces,
        "type": "cube",
        "uuid": element_id,
    }
    bone = {
        "name": "bone",
        "origin": [0, 0, 0],
        "color": 0,
        "uuid": bone_id,
        "export": True,
        "mirror_uv": False,
        "isOpen": True,
        "locked": False,
        "visibility": True,
        "autouv": 0,
        "selected": False,
        "children": [element_id],
    }
    texture = {
        "path": "",
        "name": f"{n}.png",
        "folder": "",
        "namespace": "",
        "id": "0",
        "width": w,
        "height": h,
        "uv_width": 16,
        "uv_height": 16,
        "particle": False,
        "use_as_default": False,
        "layers_enabled": False,
        "sync_to_project": "",
        "render_mode": "default",
        "render_sides": "auto",
        "frame_time": 1,
        "frame_order_type": "loop",
        "frame_order": "",
        "frame_interpolate": False,
        "visible": True,
        "internal": True,
        "saved": False,
        "uuid": texture_id,
        "source": "data:image/png;base64," + base64.b64encode(png).decode("ascii"),
    }
    return {
        "meta": {"format_version": "4.10", "model_format": "free", "box_uv": False},
        "name": name,
        "model_identifier": "",
        "visible_box": [1, 1, 0],
        "resolution": {"width": 16, "height": 16},
        "elements": [element],
        "outliner": [bone],
        "textures": [texture],
        "animations": [],
    }


def main():
    missing = [n for n in range(1, FRAME_COUNT + 1) if not (FROST_TEX_DIR / f"{n}.png").is_file()]
    if missing:
        raise SystemExit(f"BUILD FAILED: missing frame textures under {FROST_TEX_DIR}: {missing}")

    head = template_display("head")
    hand = template_display("thirdperson_righthand")
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    for n in range(1, FRAME_COUNT + 1):
        bp = blueprint("frost_frame", n, FROST_TEX_DIR / f"{n}.png", head, HEAD_PIVOT_Y_PX)
        (OUT_DIR / f"frost_frame_{n}.bbmodel").write_text(
            json.dumps(bp, separators=(",", ":")), encoding="utf-8")
    for n in HAND_FRAMES:
        bp = blueprint("frost_hand", n, FROST_TEX_DIR / f"{n}.png", hand, HAND_PIVOT_Y_PX)
        (OUT_DIR / f"frost_hand_{n}.bbmodel").write_text(
            json.dumps(bp, separators=(",", ":")), encoding="utf-8")

    print("== frost frame blueprint report ==")
    print(f"  head frames : {FRAME_COUNT} (frost_frame_1..{FRAME_COUNT}) — display.head"
          f" scale={head.get('scale')} rot={head.get('rotation')} tr={head.get('translation')}"
          f" + pivot {HEAD_PIVOT_Y_PX}px")
    print(f"  hand frames : {len(list(HAND_FRAMES))} (frost_hand_32..37) — thirdperson_righthand"
          f" scale={hand.get('scale')} rot={hand.get('rotation', [0, 0, 0])}"
          f" tr={hand.get('translation')} + pivot {HAND_PIVOT_Y_PX}px")
    print(f"  output      : {OUT_DIR}  (SCALE={SCALE})")

    server_dir = None
    for candidate in [REPO / "plugins" / "ModelEngine" / "blueprints",
                      REPO.parent / "plugins" / "ModelEngine" / "blueprints"]:
        if candidate.is_dir():
            server_dir = candidate
            break
    if server_dir:
        dest = server_dir / "frost_frames"
        shutil.copytree(OUT_DIR, dest, dirs_exist_ok=True)
        print(f"  copied to server : {dest}")
    else:
        print("  server not found : copy generated-blueprints/frost_frames/ into your server's")
        print("                     plugins/ModelEngine/blueprints/ and run /meg reload")


if __name__ == "__main__":
    main()
