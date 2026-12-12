"""Build the 604 SVG pages from QPC V4 glyphs and independently check their ayah mapping."""
import argparse
import csv
import hashlib
import io
import itertools
import json
import re
from pathlib import Path
from zipfile import ZipFile

from fontTools.pens.boundsPen import BoundsPen
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.ttLib import TTFont

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / ".tools/downloads"
ASSETS = ROOT / "app/src/main/assets/mushaf"
SOURCE_DIGESTS = {
    "v4-words-complete.csv": "b89ffa7264ca8cf1436889b13c98b92ae55712680cb7890e49e43fb0814162f0",
    "complete-KFGQPC_V4_layout.zip": "aa0e490fe0db87a2158e5ed94bd99c099a2ae6265ef4b0cb3c0092d4b5cf5aca",
}
WIDTH, HEIGHT = 345, 550
EDGE = 8
LINE = 34.8


def shape(font, token):
    glyphs = font.getGlyphSet()
    palette = font["CPAL"].palettes[0] if "CPAL" in font else None
    colors = font["COLR"].ColorLayers if palette else {}
    cmap = font.getBestCmap()
    advance = 0
    paths = []
    bounds = []
    for char in token:
        code = cmap[ord(char)]
        layers = [(layer.name, layer.colorID) for layer in colors.get(code, [])]
        for glyph, color in layers or [(code, 0xffff)]:
            pen = SVGPathPen(glyphs)
            glyphs[glyph].draw(pen)
            if not pen.getCommands():
                continue
            ink = palette[color] if color != 0xffff else None
            fill = f"#{ink.red:02x}{ink.green:02x}{ink.blue:02x}" if ink else "#000000"
            box = BoundsPen(glyphs)
            glyphs[glyph].draw(box)
            if box.bounds:
                bounds.append((box.bounds[0] + advance, box.bounds[2] + advance))
            paths.append(f'<path fill="{fill}" transform="translate({advance} 0)" d="{pen.getCommands()}"/>')
        advance += font["hmtx"][code][0]
    assert paths and advance >= 0, token
    return advance, min((left for left, _ in bounds), default=0), max((right for _, right in bounds), default=advance), "".join(paths)


def page_svg(page, archive, prefix, words, headers, decoration, index):
    number = page["page_number"]
    font = TTFont(io.BytesIO(archive.read(prefix + f"fonts/p{number}.woff2")))
    groups = {}
    art = []
    page_addresses = []
    for row in page["lines"]:
        line = row["line_number"] - 1
        baseline = 36 + line * LINE if number > 2 else 152 + line * LINE
        if row["line_type"] != "ayah":
            section = row["line_type"]
            token = headers[row["surah_number"] - 1].strip() if section == "surah_name" else decoration[1]
            advance, left, right, ink = shape(decoration[0] if section == "surah_name" else decoration[2], token)
            scale = min(0.011, 180 / max(1, right - left))
            art.append(f'<g transform="translate({WIDTH / 2 - (left + right) / 2 * scale:.3f} {baseline:.3f}) scale({scale:.8f} {-scale:.8f})">{ink}</g>')
            continue

        start, end = row["first_word_id"], row["last_word_id"]
        tokens = row["content"].split()
        assert len(tokens) == end - start + 1, (number, line, start, end)
        keys = [words[item] for item in range(start, end + 1)]
        page_addresses.extend(keys)
        shapes = [shape(font, token) for token in tokens]
        unit = font["head"].unitsPerEm
        gap = unit * 0.15
        units = sum(item[0] for item in shapes) + (len(shapes) - 1) * gap
        nominal = (32 if number <= 2 else 29) / unit
        if row["is_centered"] or len(shapes) == 1:
            scale = min(nominal, (WIDTH - EDGE * 2 - 4) / units)
            cursor = (WIDTH + units * scale) / 2
        else:
            scale = min(nominal, (WIDTH - EDGE * 2 - 4) / units)
            gap = ((WIDTH - EDGE * 2 - 4) / scale - sum(item[0] for item in shapes)) / (len(shapes) - 1)
            cursor = WIDTH - EDGE - 2

        for key, (advance, left, right, ink) in zip(keys, shapes):
            origin = cursor - advance * scale
            art.append(f'<g transform="translate({origin:.4f} {baseline:.3f}) scale({scale:.9f} {-scale:.9f})">{ink}</g>')
            x1 = min(origin - gap * scale / 2, origin + left * scale)
            x2 = max(cursor + gap * scale / 2, origin + right * scale)
            boxes = groups.setdefault(key, {})
            prev = boxes.get(line, (x1, x2, baseline))
            boxes[line] = min(prev[0], x1), max(prev[1], x2), baseline
            cursor = origin - gap * scale

    assert list(dict.fromkeys(page_addresses)) == index[str(number)], (number, list(dict.fromkeys(page_addresses)), index[str(number)])
    polygons = []
    for key, boxes in groups.items():
        surah, ayah = key.split(":")
        d = []
        for x1, x2, baseline in boxes.values():
            a, b, top, bottom = max(0, x1), min(WIDTH, x2), baseline - 26.5, baseline + 8.1
            d.append(f"M {a:.3f} {top:.3f} L {b:.3f} {top:.3f} L {b:.3f} {bottom:.3f} L {a:.3f} {bottom:.3f} Z")
        polygons.append(f'<path class="ayahPolygon" surah="{surah}" ayah="{ayah}" fill-opacity="0" d="{" ".join(d)}"/>')
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {WIDTH} {HEIGHT}">{"".join(art)}{"".join(polygons)}</svg>'


def mark_verse_artwork(svg, page, words):
    """Tag the word groups and give adjacent ayahs a shared touch boundary."""
    keys = []
    for line in page["lines"]:
        if line["line_type"] == "ayah":
            keys.extend(words[word] for word in range(line["first_word_id"], line["last_word_id"] + 1))
        else:
            keys.append(None)
    groups = list(re.finditer(r'<g transform="translate\(', svg))
    assert len(groups) == len(keys), page["page_number"]
    for match, verse in reversed(list(zip(groups, keys))):
        if verse is not None:
            pos = match.start() + len("<g ")
            svg = svg[:pos] + f'data-word-verse="{verse}" ' + svg[pos:]
    paths = list(re.finditer(r'class="ayahPolygon"[^>]+ d="([^"]+)"', svg))
    rectangles = []
    lines = {}
    for path in paths:
        bounds = []
        for part in path[1].split(" Z"):
            if not part.strip():
                continue
            values = list(map(float, re.findall(r'-?\d+(?:\.\d+)?', part)))
            rect = [values[0], values[2], values[1], values[5]]
            bounds.append(rect)
            lines.setdefault(rect[2], []).append(rect)
        rectangles.append(bounds)
    for row in lines.values():
        ordered = sorted(row, key=lambda r: r[0] + r[1])
        for left, right in zip(ordered, ordered[1:]):
            if left[1] > right[0]:
                edge = (left[1] + right[0]) / 2
                left[1] = right[0] = edge
    for path, bounds in reversed(list(zip(paths, rectangles))):
        data = " ".join(f"M {a:.3f} {y:.3f} L {b:.3f} {y:.3f} L {b:.3f} {z:.3f} L {a:.3f} {z:.3f} Z" for a,b,y,z in bounds)
        svg = svg[:path.start(1)] + data + svg[path.end(1):]
    return svg


def verify_inputs():
    for filename, expected in SOURCE_DIGESTS.items():
        with (SOURCE / filename).open("rb") as source:
            if hashlib.file_digest(source, "sha256").hexdigest() != expected:
                raise ValueError(f"Unverified font or layout input: {filename}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--first", type=int, default=1)
    parser.add_argument("--last", type=int, default=604)
    parser.add_argument("--tag-existing", action="store_true")
    args = parser.parse_args()
    assert 1 <= args.first <= args.last <= 604
    verify_inputs()

    with (SOURCE / "v4-words-complete.csv").open(encoding="utf-8-sig", newline="") as file:
        words = {int(row["id"]): f'{row["surah"]}:{row["ayah"]}' for row in csv.DictReader(file)}
    assert len(words) == 83668
    index = json.loads((ASSETS / "hafs/index.json").read_bytes())
    with ZipFile(SOURCE / "complete-KFGQPC_V4_layout.zip") as archive:
        prefix = "KFGQPC_V4_layout/"
        pages = json.loads(archive.read(prefix + "script/quran_pages.json"))
        assert [page["page_number"] for page in pages] == list(range(1, 605))
        headers = json.loads(archive.read(prefix + "surah_name.json"))
        header = TTFont(io.BytesIO(archive.read(prefix + "fonts/NeoHeader_COLOR-Regular.woff2")))
        basmala = TTFont(io.BytesIO(archive.read(prefix + "fonts/bismillah.woff2")))
        basmala_text = next(chr(code) for code in basmala.getBestCmap() if code > 0x20 and code != 0xa0)
        keys = [key for page in pages for line in page["lines"] if line["line_type"] == "ayah"
                for key in range(line["first_word_id"], line["last_word_id"] + 1)]
        assert keys == list(range(1, 83669))
        output = ASSETS / "tajweed"
        output.mkdir(exist_ok=True)
        for page in pages[args.first - 1:args.last]:
            path = output / f'{page["page_number"]:03}.svg'
            if args.tag_existing:
                artwork = path.read_text(encoding="utf-8")
                if 'data-word-verse=' in artwork:
                    continue
            else:
                artwork = page_svg(page, archive, prefix, words, headers, (header, basmala_text, basmala), index)
            path.write_text(mark_verse_artwork(artwork, page, words), encoding="utf-8")
    print(f"QPC V4 pages {args.first} to {args.last} verified against the Hafs page index")


if __name__ == "__main__":
    main()
