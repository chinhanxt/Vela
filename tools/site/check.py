"""python3 tools/site/check.py site: mọi tệp và mỏ neo mà trang nhắc tới đều phải có thật."""
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])
html = (root / "index.html").read_text(encoding="utf-8")
css = (root / "style.css").read_text(encoding="utf-8")
wanted = set(re.findall(r'(?:src|href|poster)="([^"#][^"]*)"', html)) | set(re.findall(r"url\(([^)]+)\)", css))
local = {w for w in wanted if not re.match(r"(?:https?:|mailto:|data:)", w)}
bad = sorted(w for w in local if not (root / w).is_file())
ids = set(re.findall(r'\bid="([^"]+)"', html))
bad += sorted("#" + a for a in set(re.findall(r'href="#([^"]+)"', html)) if a not in ids)
bad += sorted(set(re.findall(r"\{\{[^}]*\}\}", html)))
if bad:
    sys.exit("Thiếu: " + ", ".join(bad))
print(f"{len(local)} tệp, {len(ids)} mỏ neo: đủ")
