"""Verify and pack the complete offline Medina editions from Quran SVG 1.1.1."""
from pathlib import Path
from zipfile import ZipFile
import hashlib
import json
import xml.etree.ElementTree as ET
import re

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / ".tools/downloads"
ASSETS = ROOT / "app/src/main/assets/mushaf"
PAGE_COUNT = 604
ARTWORK_HASHES = {
    "hafs": "5d5e29eae66d9353dd8e0e51af4274c7768f81f722414b538dfd7c8de014fc91",
    "warsh": "bee1286ad1993e7c9feb835c2ab3018454bcb5915c48ec19f6073f70921280f2",
}
EDITIONS = (
    ("hafs", "v1.1.1-hafs-kfqc-json.zip", "27dd192cec6b5f919ffd6e7df5216464aa57a671e326fc1a37a9d82dee3f6c13", 6236),
    ("warsh", "warsh-kfqc-json.zip", "7afc9145135a2571d225bc4c70c949f8e6266a48405ba6cafbc083ffcb300ff4", 6214),
)


def collect_index(archive):
    with ZipFile(archive) as source:
        return {
            str(page): [
                f"{verse['surahNumber']}:{verse['ayahNumber']}"
                for verse in json.loads(source.read(f"{page:03}.json"))
            ]
            for page in range(1, PAGE_COUNT + 1)
        }


def main():
    for name, filename, digest, verse_count in EDITIONS:
        archive = SOURCE / filename
        assert hashlib.sha256(archive.read_bytes()).hexdigest() == digest, filename
        index = collect_index(archive)
        keys = {key for keys in index.values() for key in keys}
        assert len(keys) == verse_count and {int(k.split(":")[0]) for k in keys} == set(range(1, 115)), name
        assert all(index.values()), name
        folder = ASSETS / name
        folder.mkdir(parents=True, exist_ok=True)
        (folder / "index.json").write_text(json.dumps(index, separators=(",", ":")), encoding="utf-8")
        prepared = SOURCE / f"complete-{name}-kfqc-svg.zip"
        full = prepared if prepared.exists() else SOURCE / f"{name}-kfqc-svg.zip"
        with full.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() != ARTWORK_HASHES[name]:
                raise ValueError(f"Incomplete or unverified archive: {full}")

        def save(page, data):
            root = ET.fromstring(data)
            addresses = {
                f"{path.attrib['surah']}:{path.attrib['ayah']}"
                for path in root
                if path.attrib.get("class") == "ayahPolygon"
            }
            assert root.tag.endswith("}svg") and "viewBox" in root.attrib, (name, page)
            assert addresses == set(index[str(page)]), (name, page, addresses ^ set(index[str(page)]))
            (folder / f"{page:03}.svg").write_bytes(data)

        with ZipFile(full) as illustrations:
            members = {Path(key).name: key for key in illustrations.namelist()
                       if re.fullmatch(r"\d{3}\.svg", Path(key).name)}
            for page in range(1, PAGE_COUNT + 1):
                save(page, illustrations.read(members[f"{page:03}.svg"]))
        print(f"{name}: {len(index)} pages, {len(keys)} verses, {len(list(folder.glob('*.svg')))} offline pages")
    (ASSETS / "offline.txt").write_text("hafs 604\nwarsh 604\n", encoding="ascii")


if __name__ == "__main__":
    main()
