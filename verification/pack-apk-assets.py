"""Append app assets with portable ZIP entry paths before APK alignment and signing."""
from pathlib import Path
import sys
import zipfile

apk, dex, assets = map(Path, sys.argv[1:])
with zipfile.ZipFile(apk, "a", compression=zipfile.ZIP_DEFLATED, compresslevel=3) as output:
    output.write(dex, "classes.dex")
    for file in sorted(assets.rglob("*")):
        if file.is_file():
            output.write(file, "assets/" + file.relative_to(assets).as_posix())
