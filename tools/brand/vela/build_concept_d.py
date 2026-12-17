#!/usr/bin/env python3
"""Wave 2 Adversarial Critique Synthesis — Concept D (Hardware V-Cradle + Asymmetric Guiding Sail / Flame Beacon).

Compares:
  - D1 (Harmonic Billowing Sail-Flame Beacon nested in Precision 45-deg Hardware V-Cradle)
  - D2 (Braun/TE Chamfered Asymmetric Sail-Facet Beacon nested in Precision 45-deg Hardware V-Cradle)
Across 3 color modes:
  1. Phase 4 Black-on-White master (for svg_audit.py 100/100 & structural check)
  2. Solid Vela Ember (#F05A1A) on Smoked Obsidian (#141619)
  3. Dual-Tone (#FAF8F5 Crisp Warm Ivory V-Cradle + #F05A1A Vela Ember Guiding Sail-Beacon) on Smoked Obsidian (#141619)
"""

import math
from pathlib import Path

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

BASE_DIR = Path(__file__).resolve().parent
DEBATE_DIR = BASE_DIR / "debate_d"

EMBER_ORANGE = "#F05A1A"
SMOKED_OBSIDIAN = "#141619"
WARM_IVORY = "#FAF8F5"
PURE_BLACK = "#000000"
PURE_WHITE = "#FFFFFF"


def hardware_v_cradle(scale: float = 1.0, canvas: float = 256.0, thin: float = 1.0, offset=(0.0, 0.0)) -> str:
    """Grounded Braun / Teenage-Engineering 45-deg Hardware V-Cradle.
    Ultra-crisp, symmetrical, authoritative letter V at 512px down to 16px."""
    # Thickness of V arms = 31 * sqrt(2) = 43.84 units on 256 canvas (thin adjusts stroke weight slightly if needed)
    arm = 31.0 * thin
    half_span = 96.0
    y_wing = 131.0
    y_keel = y_wing + half_span  # 227.0
    pts_256 = [
        (128.0 - half_span, y_wing),               # West outer corner (32, 131)
        (128.0 - half_span + arm, y_wing - arm),   # West top shoulder (63, 100)
        (128.0, y_keel - 2.0 * arm),               # Inner V valley (128, 165)
        (128.0 + half_span - arm, y_wing - arm),   # East top shoulder (193, 100)
        (128.0 + half_span, y_wing),               # East outer corner (224, 131)
        (128.0, y_keel),                           # South grounded keel (128, 227)
    ]
    radii_256 = [12.0, 9.5, 8.0, 9.5, 12.0, 16.5]

    def tx(p):
        return (
            canvas / 2.0 + (p[0] - 128.0 + offset[0]) * scale,
            canvas / 2.0 + (p[1] - 128.0 + offset[1]) * scale,
        )

    pts = [tx(p) for p in pts_256]
    radii = [r * scale for r in radii_256]
    return rounded_polygon_path(pts, radii)


def billowing_sail_beacon_d1(scale: float = 1.0, canvas: float = 256.0, thin: float = 1.0, offset=(0.0, 0.0)) -> str:
    """D1 Upper Element: Wind-Filled Guiding Sail & Warm Acoustic Flame nested cleanly inside the 45-deg V-Cradle.
    Constructed solely from exact 45-deg lower chevron lines + G1-continuous circular arcs (0 near-miss angles!):
    - Bottom corner at (128, 135) [30 units above inner V valley y=165 => exact 21.2-unit perpendicular 45-deg channel!]
    - Lower-left cheek at (91, 98) [exact 45 deg], lower-right cheek at (169, 94) [exact 45 deg]
    - Forward-leaning masthead peak circle centered at (136, 36.5), r_peak = 8.5 (reaches y = 28.0!)
    - Windward left luff: gentle concave circular arc catching left-to-right voice breeze
    - Leeward right leech: lush convex circular sail-belly tangent to peak cap and right cheek fillet!"""
    def tx(p):
        return (
            canvas / 2.0 + (p[0] - 128.0 + offset[0]) * scale,
            canvas / 2.0 + (p[1] - 128.0 + offset[1]) * scale,
        )

    # Define 4 cap circles in 256-space for 100% G1-continuous tangency:
    # 1. Bottom chevron tip circle: vertex would be (128, 136.5 - shift_for_thin)
    gap_shift = (1.0 - thin) * 3.0
    p_bot_v = tx((128.0, 136.5 - gap_shift))
    r_bot = 8.5 * scale * thin
    # Center of bottom fillet circle tucked inside the 90-deg bottom corner (45 deg left & 45 deg right):
    # Distance from 90-deg corner vertex to fillet center = r_bot * sqrt(2)
    c_bot = (p_bot_v[0], p_bot_v[1] - r_bot * math.sqrt(2.0))
    # Exact 45-deg tangent points on c_bot:
    s2 = math.sqrt(0.5)
    t_bot_l = (c_bot[0] - r_bot * s2, c_bot[1] + r_bot * s2)
    t_bot_r = (c_bot[0] + r_bot * s2, c_bot[1] + r_bot * s2)

    # 2. Left cheek fillet circle (tangent to the lower-left 45-deg line going up-left from t_bot_l!):
    # Lower-left 45-deg line has outward normal (-s2, +s2). Go up-left along (-s2, -s2) by length L_left:
    L_left = 34.0 * scale * thin
    t_left_low = (t_bot_l[0] - L_left * s2, t_bot_l[1] - L_left * s2)
    r_left = 10.0 * scale * thin
    c_left = (t_left_low[0] + r_left * s2, t_left_low[1] - r_left * s2)

    # 3. Right cheek fillet circle (tangent to the lower-right 45-deg line going up-right from t_bot_r!):
    # Extending slightly wider/higher on the right (L_right = 41) gives the billowing sail belly authentic nautical fullness!
    L_right = 41.0 * scale * thin
    t_right_low = (t_bot_r[0] + L_right * s2, t_bot_r[1] - L_right * s2)
    r_right = 13.0 * scale * thin
    c_right = (t_right_low[0] - r_right * s2, t_right_low[1] - r_right * s2)

    # 4. Top-North-East Sail Peak circle (subtle forward wind lean at x = 135.5, top y = 28.0):
    r_top = 8.0 * scale * thin
    c_top = tx((135.5, 28.0 + 8.0))

    # Connect c_left -> c_top with a taut, gently concave windward luff arc (or straight/subtle inward curve R_luff = 210):
    # External tangency on the right/inner side of (c_left -> c_top) so the arc bows gently INWARD (rightward, filled with wind!):
    r_luff = 195.0 * scale
    # For vector c_left -> c_top (going up-right), right-hand normal points DOWN-RIGHT (into the sail).
    # If O_luff is on the UP-LEFT side (p_left of circle_intersections), external tangent arc bows DOWN-RIGHT (concave windward luff)!
    _, o_luff = circle_intersections(c_left, r_luff + r_left, c_top, r_luff + r_top)
    t_left_hi = pt_add(c_left, pt_mul(norm(pt_sub(o_luff, c_left)), r_left))
    t_top_l = pt_add(c_top, pt_mul(norm(pt_sub(o_luff, c_top)), r_top))

    # Connect c_top -> c_right with a lush, convex billowing leeward sail-belly arc (R_leech = 108):
    # Internal tangency enclosing both c_top and c_right!
    # For vector c_top -> c_right (going down-right), right-hand normal points DOWN-LEFT (inside the sail),
    # so O_leech sits on the DOWN-LEFT side (p_right of circle_intersections) and outer arc bows UP-RIGHT!
    r_leech = 108.0 * scale
    o_leech, _ = circle_intersections(c_top, r_leech - r_top, c_right, r_leech - r_right)
    t_top_r = pt_add(o_leech, pt_mul(norm(pt_sub(c_top, o_leech)), r_leech))
    t_right_hi = pt_add(o_leech, pt_mul(norm(pt_sub(c_right, o_leech)), r_leech))

    # Verify clockwise travel around the entire closed sail-beacon contour:
    # Start at t_bot_r -> A (c_bot clockwise to t_bot_l) -> L (45 deg up-left to t_left_low)
    # -> A (c_left clockwise to t_left_hi) -> A (o_luff concave CCW, sweep=0 to t_top_l)
    # -> A (c_top clockwise to t_top_r) -> A (o_leech convex CW, sweep=1 to t_right_hi)
    # -> A (c_right clockwise to t_right_low) -> L (45 deg down-left to t_bot_r) Z
    la_left = 1 if cw_angle_span(c_left, t_left_low, t_left_hi) > math.pi else 0
    la_top = 1 if cw_angle_span(c_top, t_top_l, t_top_r) > math.pi else 0
    la_right = 1 if cw_angle_span(c_right, t_right_hi, t_right_low) > math.pi else 0

    return (
        f"M{fmt(t_bot_r[0])},{fmt(t_bot_r[1])} "
        f"A{fmt(r_bot)},{fmt(r_bot)} 0 0,1 {fmt(t_bot_l[0])},{fmt(t_bot_l[1])} "
        f"L{fmt(t_left_low[0])},{fmt(t_left_low[1])} "
        f"A{fmt(r_left)},{fmt(r_left)} 0 {la_left},1 {fmt(t_left_hi[0])},{fmt(t_left_hi[1])} "
        f"A{fmt(r_luff)},{fmt(r_luff)} 0 0,0 {fmt(t_top_l[0])},{fmt(t_top_l[1])} "
        f"A{fmt(r_top)},{fmt(r_top)} 0 {la_top},1 {fmt(t_top_r[0])},{fmt(t_top_r[1])} "
        f"A{fmt(r_leech)},{fmt(r_leech)} 0 0,1 {fmt(t_right_hi[0])},{fmt(t_right_hi[1])} "
        f"A{fmt(r_right)},{fmt(r_right)} 0 {la_right},1 {fmt(t_right_low[0])},{fmt(t_right_low[1])} Z"
    )


def chamfered_sail_beacon_d2(scale: float = 1.0, canvas: float = 256.0, thin: float = 1.0, offset=(0.0, 0.0)) -> str:
    """D2 Upper Element: Pure Architectural Braun/TE Asymmetric Sail-Facet Beacon (exact 45/60/75-deg clean angles!).
    - Left luff rises steeper at exact 75 deg (lean, taut mast edge!) to forward peak (136, 27)!
    - Right billowing leech flares wider at exact 60 deg down-right to (172, 89.35), then folds down-left at exact 45 deg
      to bottom chevron tip (128, 133.35), and up-left at exact 45 deg to meet the 75-deg luff!"""
    t15 = math.tan(math.radians(15))
    t30 = math.tan(math.radians(30))

    gap_shift = (1.0 - thin) * 3.0
    px, py = 136.0, 27.0 + gap_shift
    bot_x, bot_y = 128.0, 135.5 - gap_shift

    # Right corner: intersection of 60-deg line from peak (x = px + (y - py)*t30)
    # and 45-deg line from bottom (x = bot_x + (bot_y - y)):
    # px + (y - py)*t30 = bot_x + bot_y - y  =>  y*(1 + t30) = bot_x + bot_y - px + py*t30
    yr = (bot_x + bot_y - px + py * t30) / (1.0 + t30)
    xr = bot_x + (bot_y - yr)

    # Left corner: intersection of 75-deg luff from peak (x = px - (y - py)*t15)
    # and 45-deg line from bottom (x = bot_x - (bot_y - y)):
    # px - (y - py)*t15 = bot_x - bot_y + y  =>  y*(1 + t15) = px + py*t15 - bot_x + bot_y
    yl = (px + py * t15 - bot_x + bot_y) / (1.0 + t15)
    xl = bot_x - (bot_y - yl)

    pts_256 = [(px, py), (xr, yr), (bot_x, bot_y), (xl, yl)]
    radii_256 = [9.0 * thin, 12.0 * thin, 8.5 * thin, 10.0 * thin]

    def tx(p):
        return (
            canvas / 2.0 + (p[0] - 128.0 + offset[0]) * scale,
            canvas / 2.0 + (p[1] - 128.0 + offset[1]) * scale,
        )

    return rounded_polygon_path([tx(p) for p in pts_256], [r * scale for r in radii_256])


def write_tile_svg(path: Path, title: str, cradle_d: str, beacon_d: str, cradle_color: str, beacon_color: str):
    path.write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512" role="img" aria-labelledby="title">\n'
        f'  <title id="title">{title}</title>\n'
        f'  <rect width="512" height="512" rx="115.2" fill="{SMOKED_OBSIDIAN}"/>\n'
        f'  <path fill="{cradle_color}" d="{cradle_d}"/>\n'
        f'  <path fill="{beacon_color}" d="{beacon_d}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )


def main():
    DEBATE_DIR.mkdir(parents=True, exist_ok=True)

    # 1. Black-on-white 256x256 masters for svg_audit.py
    cradle_256 = hardware_v_cradle(1.0, 256.0, offset=(0.0, -0.5))
    b_d1_256 = billowing_sail_beacon_d1(1.0, 256.0, offset=(0.0, -0.5))
    b_d2_256 = chamfered_sail_beacon_d2(1.0, 256.0, offset=(0.0, -0.5))

    (DEBATE_DIR / "concept-d1-master.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Concept D1 — Billowing Sail-Flame Beacon + Hardware V-Cradle</title>\n'
        f'  <path fill="{PURE_BLACK}" d="{cradle_256} {b_d1_256}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )
    (DEBATE_DIR / "concept-d2-master.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Concept D2 — Chamfered Sail-Facet Beacon + Hardware V-Cradle</title>\n'
        f'  <path fill="{PURE_BLACK}" d="{cradle_256} {b_d2_256}"/>\n'
        '</svg>\n',
        encoding="utf-8",
    )

    # 2. App-icon tiles (512x512, optical scale 62.5% of tile) in Solid Ember vs Dual-Tone
    s512 = (512.0 * 0.625) / 196.0
    c512 = hardware_v_cradle(s512, 512.0, offset=(0.0, -1.5))
    d1_512 = billowing_sail_beacon_d1(s512, 512.0, offset=(0.0, -1.5))
    d2_512 = chamfered_sail_beacon_d2(s512, 512.0, offset=(0.0, -1.5))

    write_tile_svg(DEBATE_DIR / "d1-tile-ember.svg", "Vela D1 — Solid Ember on Obsidian", c512, d1_512, EMBER_ORANGE, EMBER_ORANGE)
    write_tile_svg(DEBATE_DIR / "d1-tile-dualtone.svg", "Vela D1 — Dual-Tone Ivory V + Ember Sail", c512, d1_512, WARM_IVORY, EMBER_ORANGE)
    write_tile_svg(DEBATE_DIR / "d2-tile-ember.svg", "Vela D2 — Solid Ember on Obsidian", c512, d2_512, EMBER_ORANGE, EMBER_ORANGE)
    write_tile_svg(DEBATE_DIR / "d2-tile-dualtone.svg", "Vela D2 — Dual-Tone Ivory V + Ember Sail", c512, d2_512, WARM_IVORY, EMBER_ORANGE)

    print("Wrote D1 & D2 debate masters and app-icon tiles to", DEBATE_DIR)


if __name__ == "__main__":
    main()
