"""Check local documentation links, web assets and JSON examples offline."""
import json
import re
from pathlib import Path
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parent
sources = [*ROOT.glob("*.md"), *ROOT.glob("docs/*.md"), *ROOT.glob("docs/*.html"),
           ROOT / "web/index.html"]
errors = []
for source in sources:
    text = source.read_text(encoding="utf-8")
    for block in re.findall(r"^```json\n(.*?)^```", text, re.M | re.S):
        try:
            json.loads(block)
        except ValueError as exc:
            errors.append(f"{source.name}: invalid JSON example ({exc})")
    for link in re.findall(r'(?:\]\(|(?:href|src)=")([^"\s)]+)', text):
        url = urlsplit(link)
        if url.scheme or url.netloc:
            continue
        path = unquote(url.path)
        target = source.parent / path.lstrip("/") if path else source
        if not target.exists():
            errors.append(f"{source.name}: missing {link}")
        elif url.fragment and target.suffix == ".html":
            if f'id="{unquote(url.fragment)}"' not in target.read_text(encoding="utf-8"):
                errors.append(f"{source.name}: missing anchor {link}")

if errors:
    raise SystemExit("\n".join(errors))
print(f"Checked local links and JSON examples in {len(sources)} files.")
