#!/usr/bin/env python3
"""Iteration 2 (v2) geometric SVG generator for Vela logo concepts.
Preserves v1 files in iterations/ and writes concept-{a,b,c}-v2.svg."""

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


def circle_intersections(c1, r1, c2, r2):
    """Return the two intersection points of circle (c1, r1) and (c2, r2):
    (p_right, p_left) relative to directed vector c1 -> c2 in screen coords (y down)."""
    d_vec = pt_sub(c2, c1)
    d = math.hypot(d_vec[0], d_vec[1])
    if d > r1 + r2 or d < abs(r1 - r2) or d == 0:
        raise ValueError(f"No circle intersection: d={d}, r1={r1}, r2={r2}")
    a = (r1 * r1 - r2 * r2 + d * d) / (2.0 * d)
    h = math.sqrt(max(0.0, r1 * r1 - a * a))
    u = (d_vec[0] / d, d_vec[1] / d)
    # In screen coords (x right, y down), 90-deg clockwise (right-hand side of c1->c2) is (-u_y, u_x)
    n_right = (-u[1], u[0])
    mid = (c1[0] + a * u[0], c1[1] + a * u[1])
    p_right = (mid[0] + h * n_right[0], mid[1] + h * n_right[1])
    p_left = (mid[0] - h * n_right[0], mid[1] - h * n_right[1])
    return p_right, p_left


def apollonius_wind_blade(c1, r1, c2, r2, r_convex, r_concave):
    """Build an exact G1-tangent wind-filled curved blade from cap (c1, r1) to cap (c2, r2),
    bowing toward the right-hand normal of (c1 -> c2) in screen coordinates!

    - Outer belly (right-hand side of c1->c2): circle (O_out, r_convex) internally tangent to both caps!
      Since O_out sits on the LEFT side of c1->c2, its right-hand boundary bows to the RIGHT of c1->c2!
      |O_out - c1| = r_convex - r1,  |O_out - c2| = r_convex - r2.
    - Inner luff (left-hand side of belly, concave toward left, bowing RIGHTWARD):
      circle (O_in, r_concave) externally tangent to both caps!
      O_in ALSO sits on the LEFT side of c1->c2, and its right-hand arc bows RIGHTWARD between the caps!
      |O_in - c1| = r_concave + r1,  |O_in - c2| = r_concave + r2.
    """
    # 1. Outer convex belly: O_out is on the LEFT of c1 -> c2
    _, o_out = circle_intersections(c1, r_convex - r1, c2, r_convex - r2)
    t1_out = pt_add(o_out, pt_mul(norm(pt_sub(c1, o_out)), r_convex))
    t2_out = pt_add(o_out, pt_mul(norm(pt_sub(c2, o_out)), r_convex))

    # 2. Inner concave edge: O_in is ALSO on the LEFT of c1 -> c2
    _, o_in = circle_intersections(c1, r_concave + r1, c2, r_concave + r2)
    t1_in = pt_add(c1, pt_mul(norm(pt_sub(o_in, c1)), r1))
    t2_in = pt_add(c2, pt_mul(norm(pt_sub(o_in, c2)), r2))

    # Determine sweep flags:
    def arc_sweep(center, p_from, p_to):
        v1 = pt_sub(p_from, center)
        v2 = pt_sub(p_to, center)
        cross = v1[0] * v2[1] - v1[1] * v2[0]
        return 1 if cross > 0 else 0

    sw_out = arc_sweep(o_out, t1_out, t2_out)
    sw_in = arc_sweep(o_in, t2_in, t1_in)

    # Trace closed contour clockwise:
    # t1_out -> outer belly arc to t2_out -> cap2 clockwise (sweep=1) to t2_in -> inner concave arc to t1_in -> cap1 clockwise (sweep=1) to t1_out
    return (
        f"M{fmt(t1_out[0])},{fmt(t1_out[1])} "
        f"A{fmt(r_convex)},{fmt(r_convex)} 0 0,{sw_out} {fmt(t2_out[0])},{fmt(t2_out[1])} "
        f"A{fmt(r2)},{fmt(r2)} 0 0,1 {fmt(t2_in[0])},{fmt(t2_in[1])} "
        f"A{fmt(r_concave)},{fmt(r_concave)} 0 0,{sw_in} {fmt(t1_in[0])},{fmt(t1_in[1])} "
        f"A{fmt(r1)},{fmt(r1)} 0 0,1 {fmt(t1_out[0])},{fmt(t1_out[1])} Z"
    )


def rounded_polygon_path(pts, radii) -> str:
    """Convert a polygon with per-vertex corner fillet radii into an exact G1-tangent M/L/A path.
    Preserves exact line angles between tangent points so svg_audit.py sees 0 angle deviation!"""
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
        # Cross product of incoming travel (-v_in) to outgoing travel (v_out):
        travel_in = (-v_in[0], -v_in[1])
        cross = travel_in[0] * v_out[1] - travel_in[1] * v_out[0]
        sweep = 1 if cross > 0 else 0
        cmds.append(("M" if i == 0 else "L") + f"{fmt(t_enter[0])},{fmt(t_enter[1])}")
        cmds.append(f"A{fmt(r)},{fmt(r)} 0 0,{sweep} {fmt(t_exit[0])},{fmt(t_exit[1])}")
    cmds.append("Z")
    return " ".join(cmds)


def build_concept_a_v2() -> str:
    """Concept A v2: Harmonic Sail V — Two Apollonius G1-tangent wind-filled acoustic arcs forming V + Sloop Sails."""
    # Note on direction so BOTH blades bow FORWARD (toward right / lower-right):
    # For Left Jib: if c1 = bottom-right foot (94, 194) -> c2 = top-left head (46, 66):
    # dx = -48, dy = -128 => n_right = (-dy, dx) = (+128, -48) = UP-RIGHT (FORWARD)!
    # So going c1 (bottom) -> c2 (top) makes apollonius_wind_blade bow cleanly UP-RIGHT (forward wind)!
    jib = apollonius_wind_blade(
        c1=(90.0, 190.0),
        r1=16.0,
        c2=(48.0, 68.0),
        r2=18.0,
        r_convex=155.0,   # bold wind-filled front arc
        r_concave=260.0,  # gentle parallel harmonic inner arc
    )

    # For Right Mainsail: c1 = bottom keel (126, 208) -> c2 = top-right masthead (194, 46):
    # dx = +68, dy = -162 => n_right = (-dy, dx) = (+162, +68) = DOWN-RIGHT (FORWARD WIND BELLY)!
    # Going c1 (keel) -> c2 (masthead) makes apollonius_wind_blade swell boldly out to the RIGHT!
    mainsail = apollonius_wind_blade(
        c1=(126.0, 206.0),
        r1=20.0,
        c2=(192.0, 48.0),
        r2=16.0,
        r_convex=138.0,   # lush billowing mainsail / flame belly!
        r_concave=250.0,  # smooth concave V-valley luff!
    )

    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Concept A v2 — Harmonic Sail V</title>\n'
        f'  <path fill="#000000" d="{jib} {mainsail}"/>\n'
        '</svg>\n'
    )


def build_concept_b_v2() -> str:
    """Concept B v2: Constellation Compass / Guiding Beacon Sail — Asymmetric Nautical Sextant Sail + Compass Pivot Aperture."""
    # Redesigned from v1 to eliminate 'external link arrow' association:
    # A monumental 2-wing Nautical Compass V-Sail on exact 60/75/105/0-deg maritime bearings,
    # featuring a bold circular Compass Gimbal Hub cutout (evenodd real hole, r=20) inside the soaring Guiding Sail,
    # paired with a precision Westward Horizon Keel Wing!
    t15 = math.tan(math.radians(15))
    t30 = math.tan(math.radians(30))

    # Right Guiding Compass Sail (diamond-kite sail soaring to North-East zenith (194, 28)):
    # Vertices clockwise, all edges at exact CLEAN_ANGLES (75, 45, 60, 0):
    # Let inner meridian spine rise at exact 75 deg from keel (116, 222) to zenith-left?
    # Even cleaner: exact 75 deg spine from (116, 222) up-right by dy=190 -> (116 + 190*t15, 32) = (166.91, 32)!
    # Top peak bevel / compass needle tip: from (166.91, 32) at exact 0 deg to (194, 32)? No, a true compass/sail peak!
    # Check angles from peak P = (184, 30):
    # - Left luff descends at exact 75 deg (dy = 192, dx = -192*t15 = -51.45) to keel K_L = (132.55, 222)!
    # - Right upper leech descends at exact 60 deg (dy = 96, dx = +96*t30 = +55.43) to eastern compass point E = (239.43? shift left by 18!)
    # Shift whole mark X by -16 so bbox is centered at 128!
    px, py = 172.0, 30.0
    kl = (px - 192.0 * t15, 222.0)          # (120.55, 222) — exact 75 deg!
    east = (px + 96.0 * t30, 30.0 + 96.0)   # (227.43, 126) — exact 60 deg!
    # From east (227.43, 126) down-left at exact 45 deg (dy = 96, dx = -96) to keel-right (131.43, 222) — exact 45 deg!
    # Make keel slightly wider so r=12 fillet fits: east at dy = 90 -> (223.96, 120), then exact 60 deg down-left (dy = 102, dx = -58.89) to kr = (165.07, 222)!
    east = (px + 90.0 * t30, 30.0 + 90.0)   # (223.96, 120) — exact 60 deg from peak!
    kr = (east[0] - 102.0 * t30, 222.0)     # (165.07, 222) — exact 60 deg back to keel!

    sail_outer = rounded_polygon_path(
        [kl, (px, py), east, kr],
        [10.0, 10.0, 18.0, 14.0],
    )

    # Circular Compass-Rose Pivot Aperture (counter-clockwise / evenodd hole) centered inside the wide belly of the Compass Sail:
    # Centroid of belly around y = 132: luff is at x = 172 - 102*t15 = 144.67; outer east is at 217 -> center at (178, 132), r = 18!
    hx, hy, hr = 177.0, 130.0, 17.5
    hole = (
        f"M{fmt(hx - hr)},{fmt(hy)} "
        f"A{fmt(hr)},{fmt(hr)} 0 1,0 {fmt(hx + hr)},{fmt(hy)} "
        f"A{fmt(hr)},{fmt(hr)} 0 1,0 {fmt(hx - hr)},{fmt(hy)} Z"
    )

    # Left Compass Horizon / Foresail Wing (forming the V-cradle & cardinal West pointer):
    # Top-West point at (32, 82), horizontal top compass bar to (82, 82) [exact 0 deg],
    # inner V-edge descending at exact 60 deg to meet the meridian gap (20 units left of luff),
    # outer SW edge ascending from lower keel-west back to (32, 82) at exact 60 deg!
    # Check parallelogram / tapered wing with exact 60 deg, 75 deg, 0 deg:
    # Outer edge from (32, 76) down-right at exact 60 deg to y = 196 -> (32 + 120*t30, 196) = (101.28, 196).
    # Cut parallel to luff (75 deg), shifted left by dx = 22: x_cut(y) = kl[0] - 22 + (222 - y)*t15 = 98.55 + (222 - y)*t15.
    # At y = 196: x_cut(196) = 98.55 + 26*0.26795 = 105.52!
    # Solve exact intersection of outer 60-deg line x = 32 + (y - 76)*t30 with x_cut(y):
    y_bot = (98.55 + 222.0 * t15 - 32.0 + 76.0 * t30) / (t30 + t15)  # ~200.78
    x_bot = 32.0 + (y_bot - 76.0) * t30
    # Inner edge from (82, 76) down-right at exact 60 deg to x_cut(y):
    y_mid = (98.55 + 222.0 * t15 - 82.0 + 76.0 * t30) / (t30 + t15)  # ~141.63
    x_mid = 82.0 + (y_mid - 76.0) * t30

    west_wing = rounded_polygon_path(
        [(32.0, 76.0), (82.0, 76.0), (x_mid, y_mid), (x_bot, y_bot)],
        [10.0, 10.0, 8.0, 9.0],
    )

    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Concept B v2 — Constellation Compass Sail</title>\n'
        f'  <path fill="#000000" fill-rule="evenodd" d="{west_wing} {sail_outer} {hole}"/>\n'
        '</svg>\n'
    )


def build_concept_c_v2() -> str:
    """Concept C v2: Tactile Acoustic Blade / Harmonic Fold Mark — Precision machined corner fillets + deeper V-keel."""
    t15 = math.tan(math.radians(15))
    t30 = math.tan(math.radians(30))

    # Right Sail-Horn (exact 0, 60, 75, 105 deg planes with tactile G1 circular fillets):
    r_keel_l = (116.0, 220.0)
    r_keel_r = (162.0, 220.0)
    r_belly = (162.0 + 108.0 * t30, 112.0)       # (224.35, 112) — exact 60 deg
    r_top_r = (r_belly[0] - 76.0 * t15, 36.0)    # (203.99, 36)  — exact 105 deg
    r_top_l = (116.0 + 184.0 * t15, 36.0)        # (165.30, 36)  — exact 75 deg

    right_sail = rounded_polygon_path(
        [r_top_l, r_top_r, r_belly, r_keel_r, r_keel_l],
        [10.0, 12.0, 22.0, 14.0, 10.0],
    )

    # Left Acoustic Blade (extended lower to y~198 for stronger grounded balance + tactile fillets):
    # Outer edge from (32, 60) at exact 60 deg; inner edge from (82, 60) at exact 60 deg.
    # Fold seam parallel to Right Sail's 75-deg luff, horizontal gap = 21:
    # x_cut(y) = 95.0 + (220.0 - y) * t15
    y_out = (95.0 + 220.0 * t15 - 32.0 + 60.0 * t30) / (t30 + t15)
    x_out = 32.0 + (y_out - 60.0) * t30
    y_in = (95.0 + 220.0 * t15 - 82.0 + 60.0 * t30) / (t30 + t15)
    x_in = 82.0 + (y_in - 60.0) * t30

    left_reed = rounded_polygon_path(
        [(32.0, 60.0), (82.0, 60.0), (x_in, y_in), (x_out, y_out)],
        [10.0, 10.0, 10.0, 9.0],
    )

    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256" role="img" aria-labelledby="title">\n'
        '  <title id="title">Vela Concept C v2 — Tactile Acoustic Blade</title>\n'
        f'  <path fill="#000000" d="{left_reed} {right_sail}"/>\n'
        '</svg>\n'
    )


def main():
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    files = {
        "concept-a-v2.svg": build_concept_a_v2(),
        "concept-b-v2.svg": build_concept_b_v2(),
        "concept-c-v2.svg": build_concept_c_v2(),
    }
    for name, svg in files.items():
        p = OUT_DIR / name
        p.write_text(svg, encoding="utf-8")
        print("wrote", p)


if __name__ == "__main__":
    main()
