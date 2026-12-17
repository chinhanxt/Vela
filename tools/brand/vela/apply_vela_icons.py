#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Brand Asset Updater for Vela (Wave 2 Final — Concept D: Beacon-Sail V).

Deploys all verified Vela production assets from `tools/brand/vela/dist/`
into the Android app (`app/src/main/res/`), README media (`docs/media/`), and desktop companion
(`companions/mika/scripts/mika_desk/`).

Usage:
  Dry-run verification:  python3 tools/brand/vela/apply_vela_icons.py --dry-run
  Apply to repository:   python3 tools/brand/vela/apply_vela_icons.py --apply
"""

import argparse
import shutil
from pathlib import Path
from PIL import Image

VELA_DIR = Path(__file__).resolve().parent
DIST_DIR = VELA_DIR / "dist"
ROOT = VELA_DIR.parents[2]


TARGETS = [
    (
        DIST_DIR / "android" / "mika_launcher_foreground.xml",
        ROOT / "app/src/main/res/drawable/mika_launcher_foreground.xml",
        "text",
    ),
    (
        DIST_DIR / "android" / "vela_launcher_monochrome.xml",
        ROOT / "app/src/main/res/drawable/vela_launcher_monochrome.xml",
        "text",
    ),
    (
        DIST_DIR / "android" / "ic_launcher.xml",
        ROOT / "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml",
        "text",
    ),
    (
        DIST_DIR / "android" / "colors_launcher.xml",
        ROOT / "app/src/main/res/values/colors_launcher.xml",
        "text",
    ),
    (
        DIST_DIR / "android" / "ic_notification.xml",
        ROOT / "app/src/main/res/drawable/ic_notification.xml",
        "text",
    ),
    (
        DIST_DIR / "vela-app-icon.svg",
        ROOT / "docs/media/logo.svg",
        "text",
    ),
    (
        DIST_DIR / "png" / "512" / "vela-app-icon.png",
        ROOT / "docs/media/logo.png",
        "rgba_png",
    ),
    (
        DIST_DIR / "png" / "512" / "vela-launcher-art.png",
        ROOT / "app/src/main/res/drawable-nodpi/mika_launcher_art.png",
        "rgb_png",
    ),
    (
        DIST_DIR / "png" / "108" / "vela-launcher-art.png",
        ROOT / "companions/mika/scripts/mika_desk/mika-logo.png",
        "rgb_png",
    ),
]


def run(apply_changes: bool) -> int:
    missing = [str(src) for src, _, _ in TARGETS if not src.exists()]
    if missing:
        raise FileNotFoundError("Missing staged source assets:\n  " + "\n  ".join(missing))

    mode = "APPLY" if apply_changes else "DRY-RUN"
    print(f"[{mode}] Vela icon & brand asset deployment plan ({len(TARGETS)} targets):")
    for src, dst, kind in TARGETS:
        rel_src = src.relative_to(ROOT)
        rel_dst = dst.relative_to(ROOT)
        exists_note = "overwrites existing" if dst.exists() else "creates new"
        print(f"  {rel_src}  ->  {rel_dst}  ({kind}, {exists_note})")
        if apply_changes:
            dst.parent.mkdir(parents=True, exist_ok=True)
            if kind == "rgb_png":
                im = Image.open(src).convert("RGB")
                im.save(dst, format="PNG", optimize=True)
            elif kind == "rgba_png":
                im = Image.open(src).convert("RGBA")
                im.save(dst, format="PNG", optimize=True)
            else:
                shutil.copyfile(src, dst)

    if apply_changes:
        print("All Vela brand icon assets deployed.")
    else:
        print("Dry-run complete.")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    g = ap.add_mutually_exclusive_group()
    g.add_argument("--dry-run", action="store_true", help="Verify staged files and print deployment targets without writing")
    g.add_argument("--apply", action="store_true", help="Write Vela assets into app/src/main/res, docs/media, and companions")
    args = ap.parse_args()
    return run(apply_changes=bool(args.apply))


if __name__ == "__main__":
    raise SystemExit(main())
