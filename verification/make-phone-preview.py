"""Build the portable phone preview using the same artwork as Android."""
from pathlib import Path
import base64
import json
import re

root = Path(__file__).resolve().parents[1]
here = root / "verification"
assets = root / "app/src/main/assets/mushaf"
java = (root / "app/src/main/java/org/mushaf/app/Surahs.java").read_text(encoding="utf-8")
surahs = re.search(r'\("([^"]+)"\)\.split', java)[1].split("|")
def verse_tuple(key):
    return tuple(map(int, key.split(":")))


quran = json.loads((assets.parent / "quran.json").read_text(encoding="utf-8"))
texts = {verse["verse_key"]: verse["text"] for verse in quran["ayahs"]}
divisions = {}
for name in ("juz", "hizb"):
    keys = json.loads((assets / "hafs" / f"{name}.json").read_text(encoding="utf-8"))
    divisions[name] = [verse_tuple(key) for key in keys]

all_pages = {}
for edition in ("hafs", "warsh"):
    folder = assets / edition
    indexes = json.loads((folder / "index.json").read_text(encoding="utf-8"))
    all_pages[edition] = {}
    preview_pages = (1, 2, 42, 604) if edition == "hafs" else (1, 2, 604)
    for page in preview_pages:
        src = folder / f"{page:03}.svg"
        if not src.is_file():
            continue
        labels = []
        for address in indexes[str(page)]:
            surah, verse = map(int, address.split(":"))
            labels.append(f"{surahs[surah - 1]} · الآية {verse}")
        keys = indexes[str(page)]
        data = {"svg": base64.b64encode(src.read_bytes()).decode("ascii"), "verses": labels, "keys": keys}
        data["chapters"] = [verse_tuple(key)[0] for key in keys if verse_tuple(key)[1] == 1]
        if page == 1:
            data["thumbnail"] = base64.b64encode((folder / "sample.png").read_bytes()).decode("ascii")
        if edition == "hafs":
            data["parts"] = [dict(number=i, key=f"{address[0]}:{address[1]}")
                             for i, address in enumerate(divisions["juz"], start=1)
                             if f"{address[0]}:{address[1]}" in keys]
            data["texts"] = [texts[key] for key in keys]
            for name, boundaries in divisions.items():
                data[name] = sum(boundary <= verse_tuple(keys[0]) for boundary in boundaries)
                data[name + "End"] = sum(boundary <= verse_tuple(keys[-1]) for boundary in boundaries)
        all_pages[edition][page] = data
template = (here / "phone-preview.template.html").read_text(encoding="utf-8")
fit = (assets.parent / "artwork-fit.js").read_text(encoding="utf-8")
preview = template.replace("__ARTWORK_FIT__", fit).replace("__ARTWORK__", json.dumps(all_pages, ensure_ascii=True))
(here / "phone-preview.html").write_text(preview, encoding="utf-8")
