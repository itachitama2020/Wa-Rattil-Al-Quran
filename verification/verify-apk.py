"""Verify asset paths as stored in a final APK, plus edition completeness."""
import argparse
import json
import re
import zipfile

parser = argparse.ArgumentParser()
parser.add_argument("apk")
parser.add_argument("--complete", action="store_true")
parser.add_argument("--tajweed", action="store_true")
args = parser.parse_args()
with zipfile.ZipFile(args.apk) as apk:
    names = [entry.orig_filename for entry in apk.infolist()]
    assert all("\\" not in name for name in names), "Invalid separators in APK entries"
    assert len(set(names)) == len(names), "Duplicate APK entries"
    assert apk.testzip() is None, "Bad APK entry checksum"
    assert not any(re.search(r"\.(mp3|wav|m4a|ogg|aac|jks|keystore)$", name, re.I) for name in names)
    assert len(json.loads(apk.read("assets/quran.json"))["ayahs"]) == 6236
    for edition, verses in (("hafs", 6236), ("warsh", 6214)):
        prefix = f"assets/mushaf/{edition}/"
        index = json.loads(apk.read(prefix + "index.json"))
        assert set(index) == {str(page) for page in range(1, 605)}
        assert len({key for values in index.values() for key in values}) == verses
        if args.complete:
            assert all(f"{prefix}{page:03}.svg" in names for page in range(1, 605))
    if args.tajweed:
        for page in range(1, 605):
            name = f"assets/mushaf/tajweed/{page:03}.svg"
            assert name in names, page
            assert b"data-word-verse=" in apk.read(name), page
    for name, count in (("juz", 30), ("hizb", 60)):
        assert len(json.loads(apk.read(f"assets/mushaf/hafs/{name}.json"))) == count
print("APK entry paths, page indexes, and checksums verified.")
