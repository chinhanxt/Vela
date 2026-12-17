# Vela Brand & Logo Identity Specification (Wave 2 Final — Concept D)

## 1. Brand Concept & Adversarial Design Debate Evolution
- **Name**: **Vela** (rebranding `mika` into a Vietnamese hands-free AI assistant for non-tech-savvy and busy-hands users).
- **Core Meaning**:
  - Astronomical constellation *Vela* (Latin: *The Sails* — *"Cánh buồm dẫn lối"*).
  - Warm acoustic wave & guiding hearth flame (*"Ngọn lửa ấm dẫn đường bằng giọng nói"*).
- **Adversarial Design Debate Synthesis (`Concept A` -> `Concept B` -> `Concept D` Winner)**:
  - **Wave 1 (`Concept A — Harmonic Arcs`)**: Two detached curved arcs risked reading as floating crescents/boomerangs on a dark app tile and lacked hardware cohesion with Vela's Braun / Dieter Rams / Teenage Engineering Smoked-Obsidian UI (`vela_acoustic_orb.png`).
  - **Foundation (`Concept B — Compass Beacon V`)**: Rock-solid geometric balance down to `16px` via a grounded `45°` `V` cradle, though its purely symmetric upper diamond felt slightly static.
  - **Wave 2 Winner (`Concept D — Beacon-Sail V`, `concept-d.svg`, `100/100` `svg_audit.py`)**: Synthesizes Concept B's monumental, precision-chamfered **`45°` Hardware `V` Cradle** (in **Crisp Warm Ivory `#FAF8F5`**) with a `G1`-continuous **forward-billowing Guiding Sail / Warm Acoustic Flame Beacon** (in **Vela Ember Orange `#F05A1A`**) nested across an exact `22-unit` `45°` negative-space chevron channel.

## 2. Approved Color Palette & Small-Size Contrast Proof
| Token | Role | HEX | RGB | Contrast vs `#141619` |
|---|---|---|---|---|
| `Crisp Warm Ivory` | Hardware `V` Cradle & Wordmark | `#FAF8F5` | `250, 248, 245` | **17.28 : 1** (WCAG AAA Pass) |
| `Vela Ember Orange` | Guiding Sail / Acoustic Flame Beacon | `#F05A1A` | `240, 90, 26` | **5.34 : 1** (WCAG AA Pass) |
| `Smoked Obsidian` | App Icon Tile / Launcher Background | `#141619` | `20, 22, 25` | 1.00 : 1 |
| `Deep Obsidian` | System Canvas | `#121316` | `18, 19, 22` | 5.47 : 1 vs `#F05A1A` |
| `Monochrome Black` | 1-Color Light Print/UI Master | `#000000` | `0, 0, 0` | 21.00 : 1 vs `#FFFFFF` |
| `Monochrome White` | Notification (`24dp`) & Material You (`108dp`) | `#FFFFFF` | `255, 255, 255` | 18.06 : 1 vs `#141619` |

### Why Dual-Tone (`#FAF8F5` V-Cradle + `#F05A1A` Sail-Flame) Won Over 1-Color Solid `#F05A1A`
Tested side-by-side at `512px`, `64px`, `32px`, `24px`, and `16px` (`debate_d/png_{512,64,32,24,16}/`):
- At `16x16 px` and `24x24 px`, 1-color solid orange (`d1-tile-ember.png`) partially anti-aliases the upper beacon into the V-valley; in **Dual-Tone (`d1-tile-dualtone.png`)**, the high-luminance Ivory `#FAF8F5` `V` (`17.28:1`) and saturated Ember `#F05A1A` Sail-Flame (`5.34:1`) maintain **instantaneous chromatic + luminance figure separation even at 16x16 px**, while directly mirroring the Smoked-Obsidian + Ivory + Glowing-Ember industrial hardware vocabulary of `vela_acoustic_orb.png`.
- Dedicated 1-color monochrome cuts (`vela_launcher_monochrome.xml` and `ic_notification.xml`) widen the `45°` negative-space V-channel (`+2.5u` at `108dp`, `+4.5u` at `24dp`) so 1-color status-bar and Android 13+ Material You icons remain razor-sharp with zero channel closure.

## 3. Production Deployment Targets
- `app/src/main/res/drawable/mika_launcher_foreground.xml` (`108dp` Dual-Tone VectorDrawable within `66x66` safe zone `[29.7..78.3]`)
- `app/src/main/res/drawable/vela_launcher_monochrome.xml` (`108dp` `#FFFFFFFF` Android 13+ Material You layer)
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` (wires `@drawable/vela_launcher_monochrome`)
- `app/src/main/res/values/colors_launcher.xml` (`#141619`)
- `app/src/main/res/drawable/ic_notification.xml` (`24dp` `#FFFFFFFF` monochrome small-size cut)
- `app/src/main/res/drawable-nodpi/mika_launcher_art.png` (`512x512` RGB square launcher art)
- `app/src/main/res/drawable-nodpi/vela_acoustic_orb.png` (`512x512` optimized hardware acoustic orb)
- `docs/media/logo.svg` & `docs/media/logo.png` (`512x512` rounded tile)
- `companions/mika/scripts/mika_desk/mika-logo.png` (`108x108` RGB companion icon)
