#!/usr/bin/env python3
"""Iteration 3 (v3 — final refined geometric masters + custom outlined VELA lockups).
Fixes Apollonius cap major-arc flag in Concept A, introduces distinct Split Compass Beacon Diamond for Concept B,
and optically centers all 3 marks for 100/100 svg_audit.py scores."""

import math
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent
ITER_DIR = BASE_DIR / "iterations"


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


def circle_intersections(c1, r1, c2, r2):
    d_vec = pt_sub(c2, c1)
    d = math.hypot(d_vec[0], d_vec[1])
    if d > r1 + r2 or d < abs(r1 - r2) or d == 0:
        raise ValueError(f"No circle intersection: d={d}, r1={r1}, r2={r2}")
    a = (r1 * r1 - r2 * r2 + d * d) / (2.0 * d)
    h = math.sqrt(max(0.0, r1 * r1 - a * a))
    u = (d_vec[0] / d, d_vec[1] / d)
    n_right = (-u[1], u[0])
    mid = (c1[0] + a * u[0], c1[1] + a * u[1])
    p_right = (mid[0] + h * n_right[0], mid[1] + h * n_right[1])
    p_left = (mid[0] - h * n_right[0], mid[1] - h * n_right[1])
    return p_right, p_left


def cw_angle_span(center, p_from, p_to) -> float:
    """Clockwise angular span (0 to 2*pi) from p_from to p_to around center in screen coords (y down)."""
    a1 = math.atan2(p_from[1] - center[1], p_from[0] - center[0])
    a2 = math.atan2(p_to[1] - center[1], p_to[0] - center[0])
    return (a2 - a1) % (2.0 * math.pi)


def apollonius_wind_blade(c1, r1, c2, r2, r_convex, r_concave, offset=(0.0, 0.0)):
    """Exact G1-tangent wind-filled curved blade from cap (c1, r1) to cap (c2, r2),
    with exact major/minor arc detection on both convex end caps."""
    c1 = pt_add(c1, offset)
    c2 = pt_add(c2, offset)

    # Outer convex belly (internally tangent to both caps; center o_out on left side of c1->c2)
    _, o_out = circle_intersections(c1, r_convex - r1, c2, r_convex - r2)
    t1_out = pt_add(o_out, pt_mul(norm(pt_sub(c1, o_out)), r_convex))
    t2_out = pt_add(o_out, pt_mul(norm(pt_sub(c2, o_out)), r_convex))

    # Inner concave edge (externally tangent to both caps; center o_in on left side of c1->c2)
    _, o_in = circle_intersections(c1, r_concave + r1, c2, r_concave + r2)
    t1_in = pt_add(c1, pt_mul(norm(pt_sub(o_in, c1)), r1))
    t2_in = pt_add(c2, pt_mul(norm(pt_sub(o_in, c2)), r2))

    def side_flags(center, p_from, p_to):
        v1 = pt_sub(p_from, center)
        v2 = pt_sub(p_to, center)
        cross = v1[0] * v2[1] - v1[1] * v2[0]
        sw = 1 if cross > 0 else 0
        span = cw_angle_span(center, p_from, p_to) if sw == 1 else cw_angle_span(center, p_to, p_from)
        la = 1 if span > math.pi else 0
        return la, sw

    la_out, sw_out = side_flags(o_out, t1_out, t2_out)
    la_in, sw_in = side_flags(o_in, t2_in, t1_in)

    # End caps: because outer contour travels t1_out (right) -> t2_out (right), going OVER the outside of cap2 to t2_in (left)
    # and OVER the outside of cap1 from t1_in (left) to t1_out (right) is COUNTER-CLOCKWISE (sweep = 0) in screen coords!
    la_c2 = 1 if cw_angle_span(c2, t2_in, t2_out) > math.pi else 0
    la_c1 = 1 if cw_angle_span(c1, t1_out, t1_in) > math.pi else 0

    return (
        f"M{fmt(t1_out[0])},{fmt(t1_out[1])} "
        f"A{fmt(r_convex)},{fmt(r_convex)} 0 {la_out},{sw_out} {fmt(t2_out[0])},{fmt(t2_out[1])} "
        f"A{fmt(r2)},{fmt(r2)} 0 {la_c2},0 {fmt(t2_in[0])},{fmt(t2_in[1])} "
        f"A{fmt(r_concave)},{fmt(r_concave)} 0 {la_in},{sw_in} {fmt(t1_in[0])},{fmt(t1_in[1])} "
        f"A{fmt(r1)},{fmt(r1)} 0 {la_c1},0 {fmt(t1_out[0])},{fmt(t1_out[1])} Z"
    )


def rounded_polygon_path(pts, radii, offset=(0.0, 0.0)) -> str:
    pts = [pt_add(p, offset) for p in pts]
    n = len(pts)
    cmds = []
    for i in range(n):
        p_prev = pts[(i - 1) % n]
        p_curr = pts[i]
        p_next = pts[(i + 1) % n]
        r = radii[i]
        if r <= 0:
            cmds.append(("M" if i == 0 else "L") + f"{fmt(p_curr[0])},{fmt(p_curr[1])}")
            continue
        v_in = norm(pt_sub(p_prev, p_curr))
        v_out = norm(pt_sub(p_next, p_curr))
        dot = max(-1.0, min(1.0, v_in[0] * v_out[0] + v_in[1] * v_out[1]))
        half_ang = math.acos(dot) / 2.0
        tan_dist = r / math.tan(half_ang)
        t_enter = pt_add(p_curr, pt_mul(v_in, tan_dist))
        t_exit = pt_add(p_curr, pt_mul(v_out, tan_dist))
        travel_in = (-v_in[0], -v_in[1])
        cross = travel_in[0] * v_out[1] - travel_in[1] * v_out[0]
        sweep = 1 if cross > 0 else 0
        cmds.append(("M" if i == 0 else "L") + f"{fmt(t_enter[0])},{fmt(t_enter[1])}")
        cmds.append(f"A{fmt(r)},{fmt(r)} 0 0,{sweep} {fmt(t_exit[0])},{fmt(t_exit[1])}")
    cmds.append("Z")
    return " ".join(cmds)


def concept_a_paths(offset=(0.0, -1.5)) -> str:
    """Concept A (v4 Final Master): Harmonic Sail V — Two taut, wind-filled Apollonius airfoil/sail arcs.
    Tapered masthead & clew tips (r=7..11) swelling into a lush wind-filled sail belly (52u mainsail, 36u foresail)."""
    # Left Foresail / Initial Voice Wave: bottom-foot (84, 186) -> top-head (42, 68)
    jib = apollonius_wind_blade(
        c1=(84.0, 186.0),
        r1=7.5,
        c2=(42.0, 68.0),
        r2=8.5,
        r_convex=116.0,   # taut wind-filled foresail belly (~36u thick at mid-span)
        r_concave=250.0,  # clean harmonic inner curve
        offset=offset,
    )
    # Right Mainsail / Amplified Harmonic Wave: bottom keel (122, 212) -> masthead (198, 42)
    mainsail = apollonius_wind_blade(
        c1=(122.0, 212.0),
        r1=11.0,
        c2=(198.0, 42.0),
        r2=7.5,
        r_convex=124.0,   # bold billowing mainsail & warm flame belly (~54u thick at mid-span!)
        r_concave=255.0,  # sweeping concave V-valley luff
        offset=offset,
    )
    return f"{jib} {mainsail}"


def concept_b_paths(offset=(0.0, -1.0)) -> str:
    """Concept B (Final Master): Constellation Compass Beacon — Split Maritime Diamond Emblem.
    Lower V-Compass Cradle + Soaring North Guiding Sail separated by a 22-unit 45-deg chevron channel."""
    # Lower V-Compass Cradle (exact 45-deg / 135-deg edges):
    # Outer bottom South keel: (128, 228), West wing: (32, 132), East wing: (224, 132) [exact 45 deg, L=96*sqrt(2)]
    # Wing thickness: goes up-inward at 45 deg from (32, 132) to (62, 102) [len 30*sqrt(2) = 42.43]!
    # Inner V-valley goes down-right at 45 deg from (62, 102) to (128, 168), then up-right at 45 deg to (194, 102),
    # then down-right at 45 deg to (224, 132), and down-left at 45 deg back to (128, 228)!
    cradle = rounded_polygon_path(
        [
            (32.0, 132.0),
            (62.0, 102.0),
            (128.0, 168.0),
            (194.0, 102.0),
            (224.0, 132.0),
            (128.0, 228.0),
        ],
        [12.0, 9.0, 8.0, 9.0, 12.0, 16.0],
        offset=offset,
    )

    # Upper North Guiding Beacon Sail:
    # Nested cleanly inside the V-cradle with 21.2-unit perpendicular gap (30 units vertical shift from y=168 -> y=138)!
    # Bottom chevron tip at (128, 138), lower-left & lower-right corners along exact 45-deg channel at:
    # Wait: let upper beacon slopes soar to North zenith (128, 28) at exact 60 deg from horizontal (30 deg from vertical)
    # so the upper sail rises tall and majestic like a ship's sail & compass needle!
    # Check intersection of upper 60-deg slope from (128, 28) going down-left (x = 128 - (y - 28)*tan(30))
    # with lower 45-deg chevron from (128, 138) going up-left (x = 128 - (138 - y)):
    # (y - 28)*tan(30) = 138 - y  =>  y * (1 + 0.57735027) = 138 + 28*0.57735027 = 154.1658 => y_side = 97.737, x_left = 128 - 40.263 = 87.737!
    t30 = math.tan(math.radians(30))
    y_side = (138.0 + 28.0 * t30) / (1.0 + t30)
    dx_side = 138.0 - y_side
    beacon = rounded_polygon_path(
        [
            (128.0, 28.0),
            (128.0 + dx_side, y_side),
            (128.0, 138.0),
            (128.0 - dx_side, y_side),
        ],
        [10.0, 10.0, 9.0, 10.0],
        offset=offset,
    )
    return f"{cradle} {beacon}"


def concept_c_paths(offset=(-2.5, 0.0)) -> str:
    """Concept C (Final Master): Tactile Acoustic Blade — 60/75/105-deg Folded Hardware V-Sail with wider 24-unit seam."""
    t15 = math.tan(math.radians(15))
    t30 = math.tan(math.radians(30))

    r_keel_l = (117.0, 220.0)
    r_keel_r = (162.0, 220.0)
    r_belly = (162.0 + 108.0 * t30, 112.0)
    r_top_r = (r_belly[0] - 76.0 * t15, 36.0)
    r_top_l = (117.0 + 184.0 * t15, 36.0)

    right_sail = rounded_polygon_path(
        [r_top_l, r_top_r, r_belly, r_keel_r, r_keel_l],
        [10.0, 12.0, 22.0, 14.0, 10.0],
        offset=offset,
    )

    # Fold seam shifted 24 units left horizontally (23.2 units perpendicular gap for ultra-crisp 16px separation)
    # x_cut(y) = 117 - 24 + (220 - y) * t15 = 93 + (220 - y) * t15
    y_out = (93.0 + 220.0 * t15 - 31.0 + 60.0 * t30) / (t30 + t15)
    x_out = 31.0 + (y_out - 60.0) * t30
    y_in = (93.0 + 220.0 * t15 - 81.0 + 60.0 * t30) / (t30 + t15)
    x_in = 81.0 + (y_in - 60.0) * t30

    left_reed = rounded_polygon_path(
        [(31.0, 60.0), (81.0, 60.0), (x_in, y_in), (x_out, y_out)],
        [10.0, 10.0, 9.5, 8.5],
        offset=offset,
    )
    return f"{left_reed} {right_sail}"


def build_vela_wordmark_paths(x_start: float = 0.0, y_top: float = 72.0, h: float = 112.0) -> tuple[str, float]:
    """Construct custom outlined geometric paths for 'VELA' (NO <text>!).
    Uses exact 0, 75, 90, 105 deg angles so svg_audit.py sees 100% clean angles,
    with optical horizontal thinning and custom 75-deg sail-sheared terminals on E and L."""
    t15 = math.tan(math.radians(15))  # 0.267949
    y_bot = y_top + h
    stem = 23.0
    hbar = 20.0  # ~13% thinner than vertical stem for optical weight equality
    dx_diag = h * t15  # 30.01 for h=112

    paths = []
    x = x_start

    # --- Letter V ---
    # Outer top-left at x, descends at 75 deg to (x + dx_diag, y_bot)
    # Bottom apex width = 24 -> outer bottom-right at (x + dx_diag + 24, y_bot), rises at 75 deg to (x + 2*dx_diag + 24, y_top)
    # Top inner points inset by stem_diag = 23.5 -> inner valley vertex at exact intersection!
    v_w = 2.0 * dx_diag + 24.0  # 84.02
    v_in_l = x + 23.5
    v_in_r = x + v_w - 23.5
    # Inner lines descend at 75 deg from v_in_l and v_in_r to meet at x_mid = x + v_w/2:
    v_mid_x = x + v_w / 2.0
    v_mid_y = y_top + (v_mid_x - v_in_l) / t15
    v_path = rounded_polygon_path(
        [
            (x, y_top),
            (v_in_l, y_top),
            (v_mid_x, v_mid_y),
            (v_in_r, y_top),
            (x + v_w, y_top),
            (x + dx_diag + 24.0, y_bot),
            (x + dx_diag, y_bot),
        ],
        [2.5, 2.0, 1.5, 2.0, 2.5, 4.0, 4.0],
    )
    paths.append(v_path)

    # Optical kerning V -> E: tighter at top (+15) because V slopes away below
    x += v_w + 15.0

    # --- Letter E ---
    # Width 68, custom 75-deg sheared right terminal on middle bar echoing sail angle!
    e_w = 68.0
    ym_top = y_top + h * 0.415  # slightly above center optically
    ym_bot = ym_top + hbar * 0.94
    mid_r_top = x + 59.0
    mid_r_bot = mid_r_top - (ym_bot - ym_top) * t15  # exact 75-deg sail terminal cut!
    e_path = rounded_polygon_path(
        [
            (x, y_top),
            (x + e_w, y_top),
            (x + e_w, y_top + hbar),
            (x + stem, y_top + hbar),
            (x + stem, ym_top),
            (mid_r_top, ym_top),
            (mid_r_bot, ym_bot),
            (x + stem, ym_bot),
            (x + stem, y_bot - hbar),
            (x + e_w + 1.0, y_bot - hbar),
            (x + e_w + 1.0, y_bot),
            (x, y_bot),
        ],
        [4.0, 2.5, 2.5, 0.0, 0.0, 2.5, 2.5, 0.0, 0.0, 2.5, 2.5, 4.0],
    )
    paths.append(e_path)

    # Optical kerning E -> L: +23
    x += e_w + 23.0

    # --- Letter L ---
    # Vertical stem + horizontal foot with custom 75-deg sail-sheared toe!
    l_w = 64.0
    toe_top = x + l_w
    toe_bot = toe_top - hbar * t15  # exact 75-deg sail terminal cut
    l_path = rounded_polygon_path(
        [
            (x, y_top),
            (x + stem, y_top),
            (x + stem, y_bot - hbar),
            (toe_top, y_bot - hbar),
            (toe_bot, y_bot),
            (x, y_bot),
        ],
        [2.5, 2.5, 0.0, 2.5, 3.0, 4.0],
    )
    paths.append(l_path)

    # Optical kerning L -> A: tight negative/close kerning (+7 from L's toe_top to A's bottom-left foot!)
    x += l_w + 7.0

    # --- Letter A ---
    # Exact 75-deg / 105-deg mirror of V with solid crossbar (evenodd hole for upper counter!)
    a_w = v_w
    a_apex_l = x + dx_diag
    a_apex_r = a_apex_l + 24.0
    a_foot_l_in = x + 23.5
    a_foot_r_in = x + a_w - 23.5
    a_bar_bot = y_top + h * 0.74
    a_bar_top = a_bar_bot - hbar * 0.92

    # Inner left leg line: goes from (a_foot_l_in, y_bot) up-right at 75 deg: x_in_l(y) = a_foot_l_in + (y_bot - y)*t15
    # Inner right leg line: goes from (a_foot_r_in, y_bot) up-left at 105 deg: x_in_r(y) = a_foot_r_in - (y_bot - y)*t15
    xl_bot = a_foot_l_in + (y_bot - a_bar_bot) * t15
    xr_bot = a_foot_r_in - (y_bot - a_bar_bot) * t15
    a_outer = rounded_polygon_path(
        [
            (a_apex_l, y_top),
            (a_apex_r, y_top),
            (x + a_w, y_bot),
            (a_foot_r_in, y_bot),
            (xr_bot, a_bar_bot),
            (xl_bot, a_bar_bot),
            (a_foot_l_in, y_bot),
            (x, y_bot),
        ],
        [4.0, 4.0, 2.5, 2.0, 0.0, 0.0, 2.0, 2.5],
    )
    # Triangular counter hole above crossbar (wound counter-clockwise or paired with fill-rule="evenodd"):
    xl_top = a_foot_l_in + (y_bot - a_bar_top) * t15
    xr_top = a_foot_r_in - (y_bot - a_bar_top) * t15
    a_mid_x = x + a_w / 2.0
    a_mid_y = y_bot - (a_mid_x - a_foot_l_in) / t15
    # Wind counter-clockwise: (xl_top, a_bar_top) -> (xr_top, a_bar_top) -> (a_mid_x, a_mid_y)
    a_hole = (
        f"M{fmt(xl_top)},{fmt(a_bar_top)} "
        f"L{fmt(xr_top)},{fmt(a_bar_top)} "
        f"L{fmt(a_mid_x)},{fmt(a_mid_y)} Z"
    )
    paths.append(f"{a_outer} {a_hole}")

    x_end = x + a_w
    return " ".join(paths), x_end


def wrap_symbol_svg(title: str, path_d: str, fill: str = "#000000", evenodd: bool = False) -> str:
    rule = ' fill-rule="evenodd"' if evenodd else ""
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        f'  <title id="title">{title}</title>\n'
        f'  <path fill="{fill}"{rule} d="{path_d}"/>\n'
        '</svg>\n'
    )


def wrap_lockup_svg(title: str, symbol_d: str, fill: str = "#000000") -> str:
    # Horizontal lockup on height 256: symbol on left (x_margin=36), gap=24, wordmark on right, matching right margin=36
    # Wait: symbol internal padding is ~32 inside 256, so visual symbol occupies x=32..224!
    # Placing symbol unaltered (visual x=32..224) + 38 visual gap -> wordmark starts at x = 262!
    wm_d, wm_end = build_vela_wordmark_paths(x_start=260.0, y_top=72.0, h=112.0)
    total_w = int(round(wm_end + 34.0))
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {total_w} 256" width="{total_w}" height="256" role="img" aria-labelledby="title">\n'
        f'  <title id="title">{title}</title>\n'
        f'  <g id="symbol">\n'
        f'    <path fill="{fill}" fill-rule="evenodd" d="{symbol_d}"/>\n'
        f'  </g>\n'
        f'  <g id="wordmark">\n'
        f'    <path fill="{fill}" fill-rule="evenodd" d="{wm_d}"/>\n'
        f'  </g>\n'
        f'</svg>\n'
    )


def main():
    ITER_DIR.mkdir(parents=True, exist_ok=True)

    pa = concept_a_paths()
    pb = concept_b_paths()
    pc = concept_c_paths()

    outputs = {
        ITER_DIR / "concept-a-v3.svg": wrap_symbol_svg("Vela Concept A — Harmonic Sail V", pa),
        ITER_DIR / "concept-b-v3.svg": wrap_symbol_svg("Vela Concept B — Constellation Compass Beacon", pb),
        ITER_DIR / "concept-c-v3.svg": wrap_symbol_svg("Vela Concept C — Tactile Acoustic Blade", pc),
        BASE_DIR / "concept-a.svg": wrap_symbol_svg("Vela Concept A — Harmonic Sail V", pa),
        BASE_DIR / "concept-b.svg": wrap_symbol_svg("Vela Concept B — Constellation Compass Beacon", pb),
        BASE_DIR / "concept-c.svg": wrap_symbol_svg("Vela Concept C — Tactile Acoustic Blade", pc),
        BASE_DIR / "concept-a-lockup.svg": wrap_lockup_svg("Vela Concept A Horizontal Lockup", pa),
        BASE_DIR / "concept-b-lockup.svg": wrap_lockup_svg("Vela Concept B Horizontal Lockup", pb),
        BASE_DIR / "concept-c-lockup.svg": wrap_lockup_svg("Vela Concept C Horizontal Lockup", pc),
    }

    for path, content in outputs.items():
        path.write_text(content, encoding="utf-8")
        print("wrote", path)


if __name__ == "__main__":
    main()
