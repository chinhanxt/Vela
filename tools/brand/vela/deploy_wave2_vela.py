#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Wave 2 Production Synthesis & Deployment — Concept D (Vela Beacon-Sail V).

Synthesizes Concept B's grounded Braun/TE 45-deg Hardware V-Cradle with an asymmetric
G1-continuous forward-billowing Guiding Sail / Warm Acoustic Flame Beacon.

Deploys verified Dual-Tone (#FAF8F5 Warm Ivory V-Cradle + #F05A1A Vela Ember Sail-Flame on #141619 Smoked Obsidian)
and Monochrome (#FFFFFFFF / #000000) assets across dist/ and owned Android/docs/companion targets.
"""

import math
from pathlib import Path
from PIL import Image

from generate_concepts_v3 import (
    build_vela_wordmark_paths,
    circle_intersections,
    cw_angle_span,
    fmt,
    norm,
    pt_add,
    pt_mul,
    pt_sub,
    rounded_polygon_path,
)

VELA_DIR = Path(__file__).resolve().parent
DIST_DIR = VELA_DIR / "dist"
ANDROID_DIST = DIST_DIR / "android"
PNG_DIR = DIST_DIR / "png"
ROOT = VELA_DIR.parents[2]

EMBER_ORANGE = "#F05A1A"
SMOKED_OBSIDIAN = "#141619"
SMOKED_OBSIDIAN_DEEP = "#121316"
WARM_IVORY = "#FAF8F5"
PURE_BLACK = "#000000"
PURE_WHITE = "#FFFFFF"


def concept_d_geometry(
    scale: float = 1.0,
    canvas: float = 256.0,
    cradle_thin: float = 1.0,
    beacon_thin: float = 1.0,
    channel_boost: float = 0.0,
    offset_256=(0.0, 3.6),
) -> tuple[str, str]:
    """Return (v_cradle_path, sail_beacon_path) on `canvas x canvas`.
    Default `offset_256=(0.0, 3.6)` optically & geometrically balances top/bottom margins (T31.6, B32.2 -> 100/100 svg_audit).
    `channel_boost > 0` widens the 45-deg negative-space V-channel for tiny 16-24px monochrome cuts."""

    def tx(p):
        return (
            canvas / 2.0 + (p[0] - 128.0 + offset_256[0]) * scale,
            canvas / 2.0 + (p[1] - 128.0 + offset_256[1]) * scale,
        )

    # 1. Lower Braun / Teenage-Engineering 45-deg Hardware V-Cradle
    arm = 31.0 * cradle_thin
    half_span = 96.0
    y_wing = 131.0 + channel_boost * 0.5
    y_keel = y_wing + half_span
    pts_cradle = [
        tx((128.0 - half_span, y_wing)),
        tx((128.0 - half_span + arm, y_wing - arm)),
        tx((128.0, y_keel - 2.0 * arm)),
        tx((128.0 + half_span - arm, y_wing - arm)),
        tx((128.0 + half_span, y_wing)),
        tx((128.0, y_keel)),
    ]
    radii_cradle = [r * scale for r in (12.0, 9.5, 8.0, 9.5, 12.0, 16.5)]
    cradle_d = rounded_polygon_path(pts_cradle, radii_cradle)

    # 2. Upper Forward-Billowing Guiding Sail / Warm Acoustic Flame Beacon
    # Nests with precision uniform 45-deg base cheeks inside the V-cradle
    s2 = math.sqrt(0.5)
    p_bot_v = tx((128.0, 135.5 - channel_boost))
    r_bot = 8.5 * scale * beacon_thin
    c_bot = (p_bot_v[0], p_bot_v[1] - r_bot * math.sqrt(2.0))
    t_bot_l = (c_bot[0] - r_bot * s2, c_bot[1] + r_bot * s2)
    t_bot_r = (c_bot[0] + r_bot * s2, c_bot[1] + r_bot * s2)

    # Symmetrical-nested 45-deg base cheeks (L_left=36, L_right=38.5) so the 45-deg negative-space V-channel is dead-even!
    L_left = 36.0 * scale * beacon_thin
    t_left_low = (t_bot_l[0] - L_left * s2, t_bot_l[1] - L_left * s2)
    r_left = 10.5 * scale * beacon_thin
    c_left = (t_left_low[0] + r_left * s2, t_left_low[1] - r_left * s2)

    L_right = 38.5 * scale * beacon_thin
    t_right_low = (t_bot_r[0] + L_right * s2, t_bot_r[1] - L_right * s2)
    r_right = 12.5 * scale * beacon_thin
    c_right = (t_right_low[0] - r_right * s2, t_right_low[1] - r_right * s2)

    # Forward-leaning masthead peak circle (subtle forward wind lean at x=135.0, top y=28.0 - channel_boost*0.3)
    r_top = 8.2 * scale * beacon_thin
    c_top = tx((135.0, 28.0 + 8.2 - channel_boost * 0.3))

    # Windward left luff (taut concave circular arc catching left-to-right breeze)
    r_luff = 200.0 * scale
    _, o_luff = circle_intersections(c_left, r_luff + r_left, c_top, r_luff + r_top)
    t_left_hi = pt_add(c_left, pt_mul(norm(pt_sub(o_luff, c_left)), r_left))
    t_top_l = pt_add(c_top, pt_mul(norm(pt_sub(o_luff, c_top)), r_top))

    # Leeward right leech (full convex circular sail-belly / warm flame curve)
    r_leech = 108.0 * scale
    o_leech, _ = circle_intersections(c_top, r_leech - r_top, c_right, r_leech - r_right)
    t_top_r = pt_add(o_leech, pt_mul(norm(pt_sub(c_top, o_leech)), r_leech))
    t_right_hi = pt_add(o_leech, pt_mul(norm(pt_sub(c_right, o_leech)), r_leech))

    la_left = 1 if cw_angle_span(c_left, t_left_low, t_left_hi) > math.pi else 0
    la_top = 1 if cw_angle_span(c_top, t_top_l, t_top_r) > math.pi else 0
    la_right = 1 if cw_angle_span(c_right, t_right_hi, t_right_low) > math.pi else 0

    beacon_d = (
        f"M{fmt(t_bot_r[0])},{fmt(t_bot_r[1])} "
        f"A{fmt(r_bot)},{fmt(r_bot)} 0 0,1 {fmt(t_bot_l[0])},{fmt(t_bot_l[1])} "
        f"L{fmt(t_left_low[0])},{fmt(t_left_low[1])} "
        f"A{fmt(r_left)},{fmt(r_left)} 0 {la_left},1 {fmt(t_left_hi[0])},{fmt(t_left_hi[1])} "
        f"A{fmt(r_luff)},{fmt(r_luff)} 0 0,0 {fmt(t_top_l[0])},{fmt(t_top_l[1])} "
        f"A{fmt(r_top)},{fmt(r_top)} 0 {la_top},1 {fmt(t_top_r[0])},{fmt(t_top_r[1])} "
        f"A{fmt(r_leech)},{fmt(r_leech)} 0 0,1 {fmt(t_right_hi[0])},{fmt(t_right_hi[1])} "
        f"A{fmt(r_right)},{fmt(r_right)} 0 {la_right},1 {fmt(t_right_low[0])},{fmt(t_right_low[1])} Z"
    )
    return cradle_d, beacon_d


def write_all_svgs_and_xmls():
    DIST_DIR.mkdir(parents=True, exist_ok=True)
    ANDROID_DIST.mkdir(parents=True, exist_ok=True)
    PNG_DIR.mkdir(parents=True, exist_ok=True)

    # 1. Master 256x256 paths
    cradle_256, beacon_256 = concept_d_geometry(1.0, 256.0)
    mono_256 = f"{cradle_256} {beacon_256}"

    # Reversed white monochrome cut (thinned 4% + slightly wider channel to counter white irradiation bloom)
    cradle_rev, beacon_rev = concept_d_geometry(1.0, 256.0, cradle_thin=0.96, beacon_thin=0.96, channel_boost=2.0)
    rev_256 = f"{cradle_rev} {beacon_rev}"

    # Small-size cut (16-24px: bolder features + boosted channel gap)
    cradle_sm, beacon_sm = concept_d_geometry(1.02, 256.0, cradle_thin=1.03, beacon_thin=1.04, channel_boost=3.5)

    # Save Concept D master & lockup in tools/brand/vela/
    (VELA_DIR / "concept-d.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Concept D — Hardware V-Cradle + Guiding Sail-Flame Beacon</title>\n'
        f'  <path fill="{PURE_BLACK}" d="{mono_256}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )

    wm_d, wm_end = build_vela_wordmark_paths(x_start=260.0, y_top=72.0, h=112.0)
    lock_w = int(round(wm_end + 34.0))
    (VELA_DIR / "concept-d-lockup.svg").write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {lock_w} 256" width="{lock_w}" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Concept D Horizontal Lockup</title>\n'
        f'  <g id="symbol"><path fill="{PURE_BLACK}" d="{mono_256}"/></g>\n'
        f'  <g id="wordmark"><path fill="{PURE_BLACK}" fill-rule="evenodd" d="{wm_d}"/></g>\n'
        '</svg>\n',
        encoding="utf-8",
    )

    # 2. Complete dist/ SVG Production Kit
    # Dual-Tone symbol (transparent bg, for dark UI surfaces)
    (DIST_DIR / "vela-symbol-dualtone.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Symbol — Dual-Tone (Warm Ivory V-Cradle + Ember Sail-Flame)</title>\n'
        f'  <path id="v-cradle" fill="{WARM_IVORY}" d="{cradle_256}"/>\n'
        f'  <path id="sail-beacon" fill="{EMBER_ORANGE}" d="{beacon_256}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )
    # Dual-Tone symbol for light UI surfaces (Smoked Obsidian V-Cradle + Ember Sail-Flame)
    (DIST_DIR / "vela-symbol-dualtone-light.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Symbol — Light Mode Dual-Tone (Obsidian V-Cradle + Ember Sail-Flame)</title>\n'
        f'  <path id="v-cradle" fill="{SMOKED_OBSIDIAN}" d="{cradle_256}"/>\n'
        f'  <path id="sail-beacon" fill="{EMBER_ORANGE}" d="{beacon_256}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )
    # 1-Color Solid Ember, Monochrome Black, Monochrome White, Warm Ivory, Small Cut
    (DIST_DIR / "vela-symbol-ember.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Symbol — Solid Ember Orange</title>\n'
        f'  <path fill="{EMBER_ORANGE}" d="{mono_256}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )
    (DIST_DIR / "vela-symbol-black.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Symbol — Monochrome Black</title>\n'
        f'  <path fill="{PURE_BLACK}" d="{mono_256}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )
    (DIST_DIR / "vela-symbol-white.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Symbol — Monochrome White (Irradiation Compensated)</title>\n'
        f'  <path fill="{PURE_WHITE}" d="{rev_256}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )
    (DIST_DIR / "vela-symbol-ivory.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Symbol — Crisp Warm Ivory</title>\n'
        f'  <path fill="{WARM_IVORY}" d="{rev_256}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )
    (DIST_DIR / "vela-symbol-small.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Symbol — Small-Size Optical Cut (16-24px)</title>\n'
        f'  <path fill="{WARM_IVORY}" d="{cradle_sm}"/>\n'
        f'  <path fill="{EMBER_ORANGE}" d="{beacon_sm}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )

    # App Icon Tiles (512x512 rounded & full-bleed square): Winning Dual-Tone + Solid Ember companion
    s512 = (512.0 * 0.625) / 192.0
    c512, b512 = concept_d_geometry(s512, 512.0, cradle_thin=0.98, beacon_thin=1.0, channel_boost=1.0)
    (DIST_DIR / "vela-app-icon.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela App Icon — Tactile Ivory V-Cradle &amp; Ember Sail-Flame on Smoked Obsidian</title>\n'
        f'  <rect width="512" height="512" rx="115.2" fill="{SMOKED_OBSIDIAN}"/>\n'
        f'  <path fill="{WARM_IVORY}" d="{c512}"/>\n'
        f'  <path fill="{EMBER_ORANGE}" d="{b512}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )
    (DIST_DIR / "vela-app-icon-ember.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela App Icon — 1-Color Solid Ember Variant</title>\n'
        f'  <rect width="512" height="512" rx="115.2" fill="{SMOKED_OBSIDIAN}"/>\n'
        f'  <path fill="{EMBER_ORANGE}" d="{c512} {b512}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )
    (DIST_DIR / "vela-launcher-art.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela In-App Launcher Art (Full-Bleed Tile)</title>\n'
        f'  <rect width="512" height="512" fill="{SMOKED_OBSIDIAN}"/>\n'
        f'  <path fill="{WARM_IVORY}" d="{c512}"/>\n'
        f'  <path fill="{EMBER_ORANGE}" d="{b512}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )

    # Horizontal Lockups (Custom geometric outlined VELA wordmark — ZERO <text>!)
    (DIST_DIR / "vela-lockup-horizontal-on-dark.svg").write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {lock_w} 256" width="{lock_w}" height="256" role="img" aria-labelledby="title">\n'
        f'  <title id="title">Vela Horizontal Lockup (Dark Mode)</title>\n'
        f'  <g id="symbol">\n'
        f'    <path fill="{WARM_IVORY}" d="{cradle_256}"/>\n'
        f'    <path fill="{EMBER_ORANGE}" d="{beacon_256}"/>\n'
        f'  </g>\n'
        f'  <g id="wordmark">\n'
        f'    <path fill="{WARM_IVORY}" fill-rule="evenodd" d="{wm_d}"/>\n'
        f'  </g>\n'
        f'</svg>\n',
        encoding="utf-8",
    )
    (DIST_DIR / "vela-lockup-banner-obsidian.svg").write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {lock_w + 80} 320" width="{lock_w + 80}" height="320" role="img" aria-labelledby="title">\n'
        f'  <title id="title">Vela Brand Banner — Obsidian, Ivory &amp; Ember</title>\n'
        f'  <rect width="{lock_w + 80}" height="320" rx="36" fill="{SMOKED_OBSIDIAN}"/>\n'
        f'  <g transform="translate(40, 32)">\n'
        f'    <path fill="{WARM_IVORY}" d="{cradle_256}"/>\n'
        f'    <path fill="{EMBER_ORANGE}" d="{beacon_256}"/>\n'
        f'    <path fill="{WARM_IVORY}" fill-rule="evenodd" d="{wm_d}"/>\n'
        f'  </g>\n'
        f'</svg>\n',
        encoding="utf-8",
    )
    (DIST_DIR / "vela-lockup-horizontal-on-light.svg").write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {lock_w} 256" width="{lock_w}" height="256" role="img" aria-labelledby="title">\n'
        f'  <title id="title">Vela Horizontal Lockup (Light Mode)</title>\n'
        f'  <g id="symbol">\n'
        f'    <path fill="{SMOKED_OBSIDIAN}" d="{cradle_256}"/>\n'
        f'    <path fill="{EMBER_ORANGE}" d="{beacon_256}"/>\n'
        f'  </g>\n'
        f'  <g id="wordmark">\n'
        f'    <path fill="{SMOKED_OBSIDIAN}" fill-rule="evenodd" d="{wm_d}"/>\n'
        f'  </g>\n'
        f'</svg>\n',
        encoding="utf-8",
    )
    (DIST_DIR / "vela-lockup-horizontal-black.svg").write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {lock_w} 256" width="{lock_w}" height="256" role="img" aria-labelledby="title">\n'
        f'  <title id="title">Vela Horizontal Lockup — Monochrome Black</title>\n'
        f'  <g id="symbol"><path fill="{PURE_BLACK}" d="{mono_256}"/></g>\n'
        f'  <g id="wordmark"><path fill="{PURE_BLACK}" fill-rule="evenodd" d="{wm_d}"/></g>\n'
        f'</svg>\n',
        encoding="utf-8",
    )
    (DIST_DIR / "vela-lockup-horizontal-white.svg").write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {lock_w} 256" width="{lock_w}" height="256" role="img" aria-labelledby="title">\n'
        f'  <title id="title">Vela Horizontal Lockup — Monochrome White</title>\n'
        f'  <g id="symbol"><path fill="{PURE_WHITE}" d="{rev_256}"/></g>\n'
        f'  <g id="wordmark"><path fill="{PURE_WHITE}" fill-rule="evenodd" d="{wm_d}"/></g>\n'
        f'</svg>\n',
        encoding="utf-8",
    )

    # 3. Android Production VectorDrawables (108x108 adaptive + 66x66 safe zone, 108x108 monochrome, 24x24 notification)
    # On 108x108 viewport, 45% width = 48.6dp ([29.7..78.3]), strictly inside 66x66 safe zone [21..87] (>8.5dp margin all around)!
    s108 = (108.0 * 0.45) / 192.0
    c108_fg, b108_fg = concept_d_geometry(s108, 108.0, cradle_thin=0.98, beacon_thin=1.0, channel_boost=1.0)
    c108_mono, b108_mono = concept_d_geometry(s108, 108.0, cradle_thin=0.96, beacon_thin=0.98, channel_boost=2.5)
    mono_108_d = f"{c108_mono} {b108_mono}"

    fg_xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<!-- Vela adaptive launcher icon foreground (108dp viewport, 66dp safe zone). Generated by tools/brand/vela/ -->\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="108dp"\n'
        '    android:height="108dp"\n'
        '    android:viewportWidth="108"\n'
        '    android:viewportHeight="108">\n'
        '    <path\n'
        '        android:fillColor="#FFFAF8F5"\n'
        f'        android:pathData="{c108_fg}" />\n'
        '    <path\n'
        '        android:fillColor="#FFF05A1A"\n'
        f'        android:pathData="{b108_fg}" />\n'
        '</vector>\n'
    )
    mono_xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<!-- Vela Android 13+ Material You monochrome launcher layer (108dp viewport). Generated by tools/brand/vela/ -->\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="108dp"\n'
        '    android:height="108dp"\n'
        '    android:viewportWidth="108"\n'
        '    android:viewportHeight="108">\n'
        '    <path\n'
        '        android:fillColor="#FFFFFFFF"\n'
        f'        android:pathData="{mono_108_d}" />\n'
        '</vector>\n'
    )
    colors_xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<!-- Vela launcher background (Smoked Obsidian); generated by tools/brand/vela/ -->\n'
        '<resources>\n'
        f'    <color name="mika_launcher_background">{SMOKED_OBSIDIAN}</color>\n'
        '</resources>\n'
    )
    ic_launcher_xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<!-- Vela adaptive launcher icon with dedicated Android 13+ monochrome layer -->\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@color/mika_launcher_background" />\n'
        '    <foreground android:drawable="@drawable/mika_launcher_foreground" />\n'
        '    <monochrome android:drawable="@drawable/vela_launcher_monochrome" />\n'
        '</adaptive-icon>\n'
    )

    # 24dp Monochrome Status-Bar Notification Icon (78% of 24dp = 18.7dp [2.6..21.4] with widened 4.5u channel boost for 1x clarity!)
    s24 = (24.0 * 0.78) / 192.0
    c24, b24 = concept_d_geometry(s24, 24.0, cradle_thin=0.98, beacon_thin=1.02, channel_boost=4.5)
    notif_24_d = f"{c24} {b24}"
    notif_xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<!-- Vela status-bar notification small icon (24dp monochrome white silhouette). Generated by tools/brand/vela/ -->\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="24dp"\n'
        '    android:height="24dp"\n'
        '    android:viewportWidth="24"\n'
        '    android:viewportHeight="24">\n'
        '    <path\n'
        '        android:fillColor="#FFFFFFFF"\n'
        f'        android:pathData="{notif_24_d}" />\n'
        '</vector>\n'
    )

    # Write to dist/android/
    (ANDROID_DIST / "mika_launcher_foreground.xml").write_text(fg_xml, encoding="utf-8")
    (ANDROID_DIST / "vela_launcher_monochrome.xml").write_text(mono_xml, encoding="utf-8")
    (ANDROID_DIST / "colors_launcher.xml").write_text(colors_xml, encoding="utf-8")
    (ANDROID_DIST / "ic_launcher.xml").write_text(ic_launcher_xml, encoding="utf-8")
    (ANDROID_DIST / "ic_notification.xml").write_text(notif_xml, encoding="utf-8")

    # Visual verification SVGs for 108dp safe zone & 24dp 1x monochrome notification
    (ANDROID_DIST / "preview_adaptive_108.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="108" height="108" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela 108dp Adaptive Icon + 66dp Safe Zone Preview</title>\n'
        f'  <rect width="108" height="108" fill="{SMOKED_OBSIDIAN}"/>\n'
        '  <circle cx="54" cy="54" r="36" fill="none" stroke="#2D3139" stroke-width="0.5"/>\n'
        '  <circle cx="54" cy="54" r="33" fill="none" stroke="#FAF8F5" stroke-width="0.4" stroke-dasharray="2,2"/>\n'
        f'  <path fill="{WARM_IVORY}" d="{c108_fg}"/>\n'
        f'  <path fill="{EMBER_ORANGE}" d="{b108_fg}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )
    (ANDROID_DIST / "preview_notification_24.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="24" height="24" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela 24dp Notification Icon Preview</title>\n'
        f'  <rect width="24" height="24" rx="4" fill="{SMOKED_OBSIDIAN_DEEP}"/>\n'
        f'  <path fill="{PURE_WHITE}" d="{notif_24_d}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )

    # Write directly to owned Android XML & docs/media/logo.svg production files!
    (ROOT / "app/src/main/res/drawable/mika_launcher_foreground.xml").write_text(fg_xml, encoding="utf-8")
    (ROOT / "app/src/main/res/drawable/vela_launcher_monochrome.xml").write_text(mono_xml, encoding="utf-8")
    (ROOT / "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").write_text(ic_launcher_xml, encoding="utf-8")
    (ROOT / "app/src/main/res/values/colors_launcher.xml").write_text(colors_xml, encoding="utf-8")
    (ROOT / "app/src/main/res/drawable/ic_notification.xml").write_text(notif_xml, encoding="utf-8")
    (ROOT / "docs/media/logo.svg").write_text((DIST_DIR / "vela-app-icon.svg").read_text(encoding="utf-8"), encoding="utf-8")

    print("108dp foreground cradle:", c108_fg)
    print("108dp foreground beacon:", b108_fg)
    print("108dp monochrome:", mono_108_d)
    print("24dp notification:", notif_24_d)


if __name__ == "__main__":
    write_all_svgs_and_xmls()
