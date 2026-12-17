#!/usr/bin/env python3
"""Geometric SVG generator for Vela logo concepts (v1 exploration — pure path geometry, black on white)."""

import math
from pathlib import Path

OUT_DIR = Path(__file__).resolve().parent / "iterations"


def fmt(v: float) -> str:
    s = f"{v:.2f}".rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def pt_add(a, b):
    return (a[0] + b[0], a[1] + b[1])


def pt_sub(a, b):
    return (a[0] - b[0], a[1] - b[1])


def pt_mul(a, s):
    return (a[0] * s, a[1] * s)


def norm(v):
    l = math.hypot(v[0], v[1])
    return (v[0] / l, v[1] / l)


def circle_from_chord_sagitta(p1, p2, sagitta, normal_sign=1.0):
    """Return (center, radius, sweep_flag) for circular arc from p1 to p2 bowing by sagitta > 0
    in direction normal_sign * right_hand_normal(p2 - p1) (screen coords: y down)."""
    d = pt_sub(p2, p1)
    chord = math.hypot(d[0], d[1])
    h = chord / 2.0
    s = abs(sagitta)
    r = (h * h + s * s) / (2.0 * s)
    # In screen coords (x right, y down), if d = (dx, dy):
    # (-dy, dx) points 90 deg clockwise (right-hand side of travel p1->p2)
    n_cw = norm((-d[1], d[0]))
    n_bow = pt_mul(n_cw, normal_sign)
    mid = ((p1[0] + p2[0]) / 2.0, (p1[1] + p2[1]) / 2.0)
    # Arc midpoint is mid + s * n_bow. Center is mid + (s - r) * n_bow.
    center = pt_add(mid, pt_mul(n_bow, s - r))
    # Determine SVG sweep-flag (1 = clockwise in screen coords, 0 = counter-clockwise)
    # Cross product (p1 - C) x (p2 - C): if > 0, p1->p2 goes clockwise -> sweep=1
    v1 = pt_sub(p1, center)
    v2 = pt_sub(p2, center)
    cross = v1[0] * v2[1] - v1[1] * v2[0]
    sweep = 1 if cross > 0 else 0
    return center, r, sweep


def blade_with_round_caps(p_start, p_end, r_start, r_end, sag_left, sag_right):
    """Construct a closed wind-filled blade between circle cap (p_start, r_start) and (p_end, r_end).
    Both left and right edges bow toward the right-hand normal of (p_start -> p_end) when sag > 0.
    Uses exact circular arcs tangent/joined cleanly at the rounded end caps."""
    axis = norm(pt_sub(p_end, p_start))
    # n_right = 90 deg clockwise from axis in screen coords
    n_right = (-axis[1], axis[0])

    # Cap tangent points (approximate slightly rotated by arc tangent angle for C1 smoothness!)
    d_centers = math.hypot(p_end[0] - p_start[0], p_end[1] - p_start[1])
    # Angle of chord offset due to radius difference
    beta = math.asin((r_end - r_start) / d_centers)

    # For outer (rightward-bowing) arc and inner (less rightward-bowing) arc, compute exact tangent angles
    # First get approximate endpoints on caps:
    def solve_side(sag, side_sign):
        # side_sign = +1 for n_right side, -1 for -n_right side
        # Refine tangent points iteratively (converges in 6 steps to < 1e-9)
        ang_s = side_sign * (math.pi / 2.0)
        ang_e = side_sign * (math.pi / 2.0)
        for _ in range(10):
            ts = (
                p_start[0] + r_start * (axis[0] * math.cos(ang_s) + n_right[0] * math.sin(ang_s)),
                p_start[1] + r_start * (axis[1] * math.cos(ang_s) + n_right[1] * math.sin(ang_s)),
            )
            te = (
                p_end[0] + r_end * (axis[0] * math.cos(ang_e) + n_right[0] * math.sin(ang_e)),
                p_end[1] + r_end * (axis[1] * math.cos(ang_e) + n_right[1] * math.sin(ang_e)),
            )
            c, r_arc, sweep = circle_from_chord_sagitta(ts, te, abs(sag), 1.0 if sag >= 0 else -1.0)
            # For C1 tangency between cap circle and side arc:
            # If side_sign * sag > 0 (convex outward relative to cap), center C, p_cap, t are collinear with t opposite C
            # Actually radial vector from p_start to ts must align with radial vector from c to ts!
            # Wait: at ts, tangent of arc (ts -> te) has direction perpendicular to (ts - c).
            v_cs = norm(pt_sub(ts, c))
            v_ce = norm(pt_sub(te, c))
            # Arc tangent at ts in direction of travel (sweep=1 => clockwise => (-vy, vx); sweep=0 => (vy, -vx))
            tan_s = (-v_cs[1], v_cs[0]) if sweep == 1 else (v_cs[1], -v_cs[0])
            tan_e = (-v_ce[1], v_ce[0]) if sweep == 1 else (v_ce[1], -v_ce[0])
            # On cap circle going clockwise around blade:
            # For +1 side (going p_start -> p_end), cap normal pointing outward is rotated -90 deg CCW from travel = (tan_y, -tan_x)
            out_s = (tan_s[1], -tan_s[0]) if side_sign > 0 else (-tan_s[1], tan_s[0])
            out_e = (tan_e[1], -tan_e[0]) if side_sign > 0 else (-tan_e[1], tan_e[0])
            ang_s = math.atan2(
                out_s[0] * n_right[0] + out_s[1] * n_right[1],
                out_s[0] * axis[0] + out_s[1] * axis[1],
            )
            ang_e = math.atan2(
                out_e[0] * n_right[0] + out_e[1] * n_right[1],
                out_e[0] * axis[0] + out_e[1] * axis[1],
            )
        return ts, te, r_arc, sweep

    # Right side: travel p_start -> p_end (clockwise around closed contour)
    r_ts, r_te, r_rad, r_sweep = solve_side(sag_right, +1.0)
    # Left side: also measured with sag_left > 0 in n_right direction!
    # Wait: for the left side, travel in closed clockwise path is p_end -> p_start,
    # let's solve p_start -> p_end first with side_sign = -1.0, then reverse the arc!
    l_ts, l_te, l_rad, l_sweep_fwd = solve_side(sag_left, -1.0)
    l_sweep_rev = 1 - l_sweep_fwd

    # Build clockwise path:
    # M r_ts -> A (right side to r_te) -> A (end cap clockwise from r_te to l_te) -> A (left side reversed to l_ts) -> A (start cap clockwise from l_ts to r_ts) Z
    d = (
        f"M{fmt(r_ts[0])},{fmt(r_ts[1])} "
        f"A{fmt(r_rad)},{fmt(r_rad)} 0 0,{r_sweep} {fmt(r_te[0])},{fmt(r_te[1])} "
        f"A{fmt(r_end)},{fmt(r_end)} 0 0,1 {fmt(l_te[0])},{fmt(l_te[1])} "
        f"A{fmt(l_rad)},{fmt(l_rad)} 0 0,{l_sweep_rev} {fmt(l_ts[0])},{fmt(l_ts[1])} "
        f"A{fmt(r_start)},{fmt(r_start)} 0 0,1 {fmt(r_ts[0])},{fmt(r_ts[1])} Z"
    )
    return d


def build_concept_a_v1() -> str:
    """Concept A v1: Harmonic Sail V — two C1-continuous circular-arc blades billowing left-to-right."""
    # Left blade (Foresail Jib / Initial Acoustic Wave): top-left to lower-center-left
    # Note: for travel top-left (46, 66) -> bottom-left (92, 186), n_right points DOWN-LEFT!
    # So bowing RIGHTWARD (forward) means sag < 0 relative to n_right!
    jib = blade_with_round_caps(
        p_start=(46, 66),
        p_end=(92, 188),
        r_start=11.0,
        r_end=10.0,
        sag_left=-26.0,   # front/right leeward edge bows rightward
        sag_right=-12.0,  # back/left windward edge bows gently rightward in parallel!
    )
    # Right blade (Billowing Mainsail / Amplified Harmonic Wave): bottom keel (118, 214) -> masthead (202, 42)
    # For travel bottom (118, 214) -> top (202, 42), dx=+84, dy=-172, n_right = (-dy, dx) = (+172, +84) = DOWN-RIGHT!
    # So bowing DOWN-RIGHT (forward wind belly!) means sag > 0!
    mainsail = blade_with_round_caps(
        p_start=(118, 214),
        p_end=(202, 42),
        r_start=13.0,
        r_end=9.5,
        sag_left=18.0,   # inner luff curves smoothly inward/rightward
        sag_right=44.0,  # outer leech billows generously outward/rightward!
    )
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Concept A v1 — Harmonic Sail V</title>\n'
        f'  <path fill="#000000" d="{jib} {mainsail}"/>\n'
        '</svg>\n'
    )


def build_concept_b_v1() -> str:
    """Concept B v1: Constellation Compass / Guiding Beacon Sail — 270-deg compass gimbal + 45-deg NE sail pointer."""
    # Gimbal ring centered at (118, 138), R_out = 86, R_in = 56 (thickness 30).
    # Open in top-right quadrant: cut vertically at x = 118 (top, angle -90 deg) and horizontally at y = 138 (right, angle 0 deg).
    cx, cy = 118.0, 138.0
    ro, ri = 86.0, 56.0
    # Outer arc from (cx + ro, cy) [0 deg] clockwise 270 deg around bottom, left, top to (cx, cy - ro) [-90 deg]
    # Then vertical line down to (cx, cy - ri) [exact 90 deg], inner arc counter-clockwise 270 deg back to (cx + ri, cy), horizontal line right [exact 0 deg]
    ring = (
        f"M{fmt(cx + ro)},{fmt(cy)} "
        f"A{fmt(ro)},{fmt(ro)} 0 1,1 {fmt(cx)},{fmt(cy - ro)} "
        f"L{fmt(cx)},{fmt(cy - ri)} "
        f"A{fmt(ri)},{fmt(ri)} 0 1,0 {fmt(cx + ri)},{fmt(cy)} Z"
    )
    # Guiding Sail Pointer soaring at 45 deg NE to apex (222, 34), with exact 30-deg and 60-deg wings
    # Apex at (222, 34). Wing length L = 132:
    # Upper-left wing edge goes along direction 180 + 30 = 210 deg? Let's check:
    # From apex (222, 34) pointing down-left at 45 deg is (-cos45, +sin45) = direction 135 deg in screen coords.
    # Half-angle 15 deg => edges at 135 + 15 = 150 deg (30 deg from horizontal!) and 135 - 15 = 120 deg (60 deg from horizontal!).
    ax, ay = 222.0, 34.0
    L = 130.0
    p_left = (ax + L * math.cos(math.radians(150)), ay + L * math.sin(math.radians(150)))
    p_bot = (ax + L * math.cos(math.radians(120)), ay + L * math.sin(math.radians(120)))
    # Inner V-notch at compass center: horizontal edge from p_left rightward, vertical edge from p_bot upward!
    # Wait: p_left = (222 - 112.58, 34 + 65) = (109.42, 99.0)
    # p_bot  = (222 - 65, 34 + 112.58) = (157.0, 146.58)
    # If notch vertex is at (p_bot[0] - 34, p_left[1] + 34)? Wait: (123, 133) -> check angles from p_left to notch:
    # Better: make notch edges exact 0 deg (horizontal) and 90 deg (vertical)!
    # Horizontal from p_left (109.42, 99) right to x = 157? Wait: if x=123, y=99 is above p_left? No, p_left.y = 99!
    # Wait: if notch vertex is at (141, 99)? Let's check: from p_left (109.42, 99) -> right to (157, 99) would contain no notch;
    # Wait: p_left is (109.42, 99), p_bot is (157, 146.58). The interior of the triangle is to the UPPER-RIGHT of segment p_left--p_bot!
    # Midpoint of p_left--p_bot is (133.21, 122.79). Moving INTO the triangle (toward apex 222, 34) goes UP-RIGHT, e.g. to (146, 110)!
    # From p_left (109.42, 99) to (146, 110): dy = +11, dx = +36.58 -> angle ~16.7 deg (NOT clean!).
    # Instead, what clean angles go from p_left (109.42, 99) into the interior and then down to p_bot (157, 146.58)?
    # Exact 0 deg (horizontal right from p_left to (145.42, 99)) and exact 75 deg or 90 deg!
    # Check exact 0 deg from p_left (109.42, 99) right to x = 157.0 -> (157.0, 99.0), then exact 90 deg vertical down to p_bot (157.0, 146.58)!!
    # WAIT A SECOND! (157.0, 99.0) is INSIDE the triangle (since apex is (222, 34), at y=99 the 60-deg edge is at x = 222 - 65/tan(60) = 184.5 > 157.0)!
    # That makes a razor-sharp cardinal North-East compass needle notched at exact (157, 99) with 0-deg and 90-deg inner cuts!
    needle = (
        f"M{fmt(ax)},{fmt(ay)} "
        f"L{fmt(p_bot[0])},{fmt(p_bot[1])} "
        f"L{fmt(p_bot[0])},{fmt(p_left[1])} "
        f"L{fmt(p_left[0])},{fmt(p_left[1])} Z"
    )
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Concept B v1 — Constellation Compass Sail</title>\n'
        f'  <path fill="#000000" d="{ring} {needle}"/>\n'
        '</svg>\n'
    )


def build_concept_c_v1() -> str:
    """Concept C v1: Tactile Acoustic Blade / Harmonic Fold Mark — exact 60-deg & 0-deg folded V-sail with circular fillets."""
    s3 = math.sqrt(3.0)
    # Left Input Blade: parallelogram/folded reed descending at exact 60 deg from y=56 to y=178,
    # sliced parallel to the Right Sail-Blade's rising 60-deg luff (with 18-unit perpendicular gap -> dx_gap = 18 / sin(60) = 20.78).
    # Let Right Sail-Blade's rising 60-deg luff pass through bottom-left tangent near (106, 216) up-right at 60 deg:
    # Line L_right_luff: x(y) = 114 + (224 - y) / s3.
    # At y = 32: x = 114 + 192 / 1.73205 = 114 + 110.85 = 224.85 ( wait: let's shift left so whole mark centers in 256!)
    # Let's center: suppose top-left of Left Blade is x = 32 at y = 56, width = 50 (so inner top is x = 82, y = 56).
    # Left Blade descends at +60 deg (dx = +dy / s3):
    # Outer left edge: x_out(y) = 32 + (y - 56) / s3.
    # Inner left edge: x_in(y)  = 82 + (y - 56) / s3.
    # Now let the fold cut line (parallel to Right Blade's rising -60 deg luff!) have equation:
    # x_cut(y) = x_luff(y) - 22.0  (horizontal gap = 22 -> perpendicular gap = 22 * sin(60) = 19.05 units!).
    # Let Right Blade's rising luff start from bottom keel y = 224 at x_keel = 104:
    # x_luff(y) = 104 + (224 - y) / s3.
    # At y = 32 (top of Right Sail): x_luff(32) = 104 + 192 / s3 = 214.85? Too far right if sail has thickness on the right!
    # Wait: for a Sail, the top head extends RIGHTWARD or the billowing belly extends RIGHTWARD!
    # Let's check: if x_luff(32) = 166, then x_luff(224) = 166 - 192 / s3 = 55.15? No, then keel is at x = 55 (far left!).
    # Why? Because 192 / tan(60) = 110.85! If a 60-deg line rises 192 units, it shifts 111 units right!
    # For a symmetric-ish V of height 184 (y = 36 to y = 220), if keel center is at x = 120:
    # A 60-deg rising luff from (112, 220) rises to y = 36 at x = 112 + 184 / s3 = 218.23!
    # Wait: then the top-right corner IS at x = 218, and the sail's thickness/belly goes DOWN-RIGHT from the top-right or thickens below!
    # Let's check! If luff goes from (100, 200) up-right at 60 deg to (194.69, 36), AND top horizontal sail head goes from (194.69, 36) right to (224, 36),
    # and outer trailing edge goes at 75 deg or 60 deg parallel down to (130, 220) with a bold horizontal keel base from (100, 220) to (136, 220) —
    # OR even better: what if the Right Sail-Blade has TWO folded facets or a wide billowing acoustic horn:
    # Top horizontal edge from x = 170 to x = 224 at y = 36 (width 54), descending at 60 deg down-left to keel (63.77..117.77, 220)?
    # Let's check THOSE numbers!!
    # Look at Right Blade descending from (170..224, 36) at 60 deg down-left (dx = -106.23 for dy = 184):
    # At y = 220 (bottom keel): Right Blade lands at x = 63.77..117.77? Wait: 170 - 106.23 = 63.77 (that's left of center!).
    # Why did 60 deg shift 106 units? Because 60 deg from horizontal is 30 deg from vertical (`tan 30° = 0.577`)!
    # Wait: **75° from horizontal** (`15°` from vertical, `CLEAN_ANGLES` includes `75°` and `105°`!!) shifts `184 * tan(15°) = 49.3 units`!
    # CHECK `CLEAN_ANGLES` IN `svg_audit.py` LINE 27:
    # `CLEAN_ANGLES = [0, 15, 30, 45, 60, 75, 90, 105, 120, 135, 150, 165, 180]`!!
    # `75°` and `105°` ARE IN `CLEAN_ANGLES`!! A standard typographical `V` has legs at **75° and 105°** (`±15°` from vertical, total V-angle `30°`, or `±20-25°`)!
    # Let's check `75°` / `105°` (`tan 15° = 0.26795`) vs `60°` / `120°` (`tan 30° = 0.57735`):
    # Wait: with `60° / 120°`:
    # Left leg top-left `(32, 48)` -> down-right at `60°` by `dy = 160` -> `(32 + 92.38, 208) = (124.38, 208)`!
    # Right leg bottom `(124.38, 208)` -> up-right at `60°` by `dy = 160` -> `(124.38 + 92.38, 48) = (216.76, 48)`!
    # WAIT A SECOND! Look at `(32, 48) -> (124, 208) -> (217, 48)`! That spans `x = 32..224` and `y = 48..208`! That's a classic wide equilateral `V`!
    # Let's build Concept C on exact `60° / 120° / 0°` with a tactile folded sail expansion on the right wing!
    t30 = math.tan(math.radians(30))  # dx / dy = 1 / sqrt(3) = 0.57735

    # Left Blade (Voice Input Reed):
    # Top horizontal at y = 52, x from 30 to 80 (width 50).
    # Descends down-right (angle 60 deg: dx = +dy * t30) until cut by the fold seam!
    # Fold seam is parallel to Right Blade's inner luff (angle 120 deg going up-right, i.e. x_luff(y) = 104 + (212 - y) * t30).
    # Wait: let Right Blade's inner luff go from keel-inner (104, 212) up-right at 60 deg to (104 + (212 - 36)*t30, 36) = (205.61, 36)?
    # No, if Right Blade's inner luff reaches x = 172 at y = 36, then at y = 212 it starts at x = 172 - 176 * t30 = 172 - 101.61 = 70.39? Too far left!
    # Instead, let Right Blade's inner luff start at bottom keel `(128, 152)` (the inner V-vertex!) and go up-right at 60 deg to `(128 + (152-36)*t30, 36) = (194.97, 36)`?
    # Let's trace a folded ribbon V properly!
    # In a folded V ribbon of stroke width W = 46:
    # - Outer bottom apex of V is at (124, 216).
    # - Left outer edge goes up-left at 120 deg from (124, 216) to y = 56 -> x = 124 - (216 - 56)*t30 = 124 - 92.38 = 31.62!
    # - Left inner edge is parallel, shifted right by dx_w = 52: starts at (83.62, 56) and goes down-right to meet the fold cut!
    # - Right outer edge goes from (124, 216) — wait: to make it an asymmetric SAIL + ACOUSTIC FOLD (not just a plain letter V!),
    #   what if the Right Wing is a DOUBLE-WIDTH folded Sail-Horn whose top head spans from x = 166 to x = 226 at y = 36 (width 60),
    #   and whose outer trailing edge drops vertically (exact 90 deg!) from (226, 36) to (226, 106), then sweeps at exact 60 deg down-left to the keel (162.49, 216), with horizontal keel base (124, 216) to (162.49, 216)?!
    # HOLD ON! Compute EVERY vertex of that Right Sail-Blade:
    #   1. Bottom-left keel vertex: (124, 216)
    #   2. Inner luff rises at exact 60 deg from (124, 159.13)? Wait: if inner luff rises from (100, 198) or let's trace the fold seam:
    #      Suppose Right Sail-Blade is ONE solid monumental folded sail polygon:
    #      - Bottom horizontal keel: (116, 216) to (156, 216) [angle 0 deg, len 40]
    #      - Outer right sail leech: rises at exact 60 deg from (156, 216) up-right to (225.28, 96) [dy = 120, dx = 69.28, angle 60 deg],
    #        then rises vertically [angle 90 deg] from (225.28, 96) to (225.28, 36)!
    #      - Top horizontal sail head: from (225.28, 36) left to (173.32, 36) [angle 0 deg, len 51.96]
    #      - Inner luff: descends at exact 60 deg from (173.32, 36) down-left by dy = 180 (dx = 103.92) right down to (69.40, 216)? Wait: 173.32 - 103.92 = 69.40, which would cross left of 116!
    #      Let's check `dy = 180` at **75 deg** (`tan 15° = 0.267949`):
    #      `dx = 180 * 0.267949 = 48.23`!
    #      LOOK AT `75°` (`15°` off vertical — exact clean angle in `svg_audit.py`!):
    #      - Inner luff descends at exact **75°** from `(168.23, 36)` down-left by `dy = 180` → lands at `(120.00, 216)`!!
    #      - Bottom horizontal keel goes from `(120.00, 216)` right to `(162.00, 216)` [exact `0°`]!
    #      - Outer right billowing sail facet goes at exact **60°** from `(162.00, 216)` up-right to `(224.35, 108)` [exact `60°`], then exact **105°** (`15°` inward, matching `75°` symmetry!) from `(224.35, 108)` up-left to `(205.06, 36)` [exact `105°`], then horizontal top `(205.06, 36)` to `(168.23, 36)` [exact `0°`]!
    #      - AND Left Acoustic Reed descends at exact **105°** (`75°` mirrored!) from top `(32.00..78.00, 56)` down-right toward `(120, 216)`, sliced cleanly by a **`20-unit` parallel fold seam** along the `75°` luff line!
    t15 = math.tan(math.radians(15))  # 0.26794919

    # Right Sail-Horn (all angles in {0, 60, 75, 105}):
    r_keel_l = (118.0, 218.0)
    r_keel_r = (160.0, 218.0)
    # From r_keel_r (160, 218) up-right at 60 deg to y = 110 (dy = 108 -> dx = 108 / sqrt(3) = 62.354)
    r_belly = (160.0 + 108.0 * t30, 110.0)  # (222.35, 110)
    # From r_belly (222.35, 110) up-left at 105 deg (15 deg left of vertical) to y = 36 (dy = 74 -> dx = -74 * t15 = -19.83)
    r_top_r = (r_belly[0] - 74.0 * t15, 36.0)  # (202.53, 36)
    # Inner luff rises from r_keel_l (118, 218) at 75 deg (15 deg right of vertical) to y = 36 (dy = 182 -> dx = +182 * t15 = +48.77)
    r_top_l = (118.0 + 182.0 * t15, 36.0)  # (166.77, 36)

    right_sail = (
        f"M{fmt(r_top_l[0])},{fmt(r_top_l[1])} "
        f"L{fmt(r_top_r[0])},{fmt(r_top_r[1])} "
        f"L{fmt(r_belly[0])},{fmt(r_belly[1])} "
        f"L{fmt(r_keel_r[0])},{fmt(r_keel_r[1])} "
        f"L{fmt(r_keel_l[0])},{fmt(r_keel_l[1])} Z"
    )

    # Left Acoustic Blade (Voice Input Reed):
    # Top horizontal at y = 60 from x = 34 to x = 80 (width 46).
    # Descends down-right at 105 deg (dx = +dy * t15? Wait: going down-right at 15 deg from vertical is angle 75 deg from negative-x, i.e., 75 deg!).
    # Wait: let's make Left Blade flare at 60 deg (matching r_keel_r -> r_belly's 60 deg!!) so the V opens wide and boldly!
    # Check 60 deg for Left Blade:
    # Outer left edge starts at (34, 64), goes down-right at 60 deg (dx = +dy * t30).
    # Inner right edge starts at (82, 64), goes down-right at 60 deg (dx = +dy * t30).
    # Fold cut line is parallel to Right Sail's inner luff (75 deg), shifted left horizontally by gap_x = 22.0:
    # x_cut(y) = 118.0 - 22.0 + (218.0 - y) * t15 = 96.0 + (218.0 - y) * t15.
    # Find intersection of outer left edge: 34 + (y - 64) * t30 = 96 + (218 - y) * t15
    # y * (t30 + t15) = 96 + 218 * t15 - 34 + 64 * t30 = 62 + 58.413 + 36.950 = 157.363
    # y_out = 157.363 / (0.577350 + 0.267949) = 186.16 -> x_out = 34 + (186.16 - 64)*0.57735 = 104.53
    # Find intersection of inner right edge: 82 + (y - 64) * t30 = 96 + (218 - y) * t15
    # y * (t30 + t15) = 157.363 - 48 = 109.363 -> y_in = 129.38 -> x_in = 82 + (129.38 - 64)*0.57735 = 119.75
    y_out = (96.0 + 218.0 * t15 - 34.0 + 64.0 * t30) / (t30 + t15)
    x_out = 34.0 + (y_out - 64.0) * t30
    y_in = (96.0 + 218.0 * t15 - 82.0 + 64.0 * t30) / (t30 + t15)
    x_in = 82.0 + (y_in - 64.0) * t30

    left_reed = (
        f"M34,64 L82,64 "
        f"L{fmt(x_in)},{fmt(y_in)} "
        f"L{fmt(x_out)},{fmt(y_out)} Z"
    )

    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Concept C v1 — Tactile Acoustic Blade</title>\n'
        f'  <path fill="#000000" d="{left_reed} {right_sail}"/>\n'
        '</svg>\n'
    )


def main():
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    files = {
        "concept-a-v1.svg": build_concept_a_v1(),
        "concept-b-v1.svg": build_concept_b_v1(),
        "concept-c-v1.svg": build_concept_c_v1(),
    }
    for name, svg in files.items():
        p = OUT_DIR / name
        p.write_text(svg, encoding="utf-8")
        print("wrote", p)


if __name__ == "__main__":
    main()
