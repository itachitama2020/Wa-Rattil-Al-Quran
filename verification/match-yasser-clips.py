"""Find a recording's verse offsets by matching verified EveryAyah waveforms."""
from argparse import ArgumentParser
from pathlib import Path
import hashlib
import json
import subprocess

import numpy as np

RATE = 8000
WINDOW = RATE // 2
MIN_SCORE = .92
MAX_DRIFT = int(.012 * RATE)
ROOT = Path(__file__).resolve().parents[1]
CLIP_DIR = "https://everyayah.com/data/Yaser_Salamah_128kbps/"


def pcm(path):
    decoded = subprocess.check_output([
        "ffmpeg", "-v", "error", "-i", str(path), "-vn", "-ac", "1",
        "-ar", str(RATE), "-f", "f32le", "pipe:1",
    ])
    return np.frombuffer(decoded, dtype="<f4").astype(np.float64)


def file_hash(path, method):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, method).hexdigest()


def speech_span(signal):
    block = RATE // 100
    energy = np.sqrt(np.mean(signal[:len(signal) // block * block].reshape(-1, block) ** 2, axis=1))
    active, = np.nonzero(energy > max(.002, np.quantile(energy, .9) * .035))
    if active.size == 0:
        raise ValueError("Clip has no detectable speech")
    return int(active[0] * block), min(len(signal), int((active[-1] + 1) * block))


def match(full, template, transform, scale):
    pattern = template - np.mean(template)
    norm = np.linalg.norm(pattern)
    if not norm:
        raise ValueError("Silent reference")
    fft_size = 2 ** (len(full) + len(pattern) - 2).bit_length()
    numerator = np.fft.irfft(transform * np.fft.rfft(pattern[::-1], n=fft_size), n=fft_size)
    strengths = numerator[len(pattern) - 1:len(full)] / (norm * scale)
    index = int(np.argmax(strengths))
    return index, float(strengths[index])


def match_chapter(chapter, ayahs, folder, digests):
    path = folder / f"yasser-{chapter:03}.mp3"
    full = pcm(path)
    fft_size = 2 ** (len(full) + WINDOW - 2).bit_length()
    spectrum = np.fft.rfft(full, n=fft_size)
    sums = np.concatenate(([0.], np.cumsum(full)))
    squares = np.concatenate(([0.], np.cumsum(full * full)))
    w_sums = sums[WINDOW:] - sums[:-WINDOW]
    power = squares[WINDOW:] - squares[:-WINDOW] - w_sums * w_sums / WINDOW
    scale = np.sqrt(np.maximum(power, 1.e-8))
    result = []
    previous_end = 0
    for ayah in ayahs:
        filename = f"{chapter:03}{ayah:03}.mp3"
        clip_path = folder / f"clip-{filename}"
        if file_hash(clip_path, "md5") != digests[filename]:
            raise ValueError(f"{filename} checksum mismatch")
        clip = pcm(clip_path)
        start, end = speech_span(clip)
        if end - start < WINDOW:
            raise ValueError(f"{filename} speech too short for comparison")
        anchors = np.linspace(start, end - WINDOW, 3, dtype=int)
        peaks = [match(full, clip[a:a + WINDOW], spectrum, scale) for a in anchors]
        scores = [score for _, score in peaks]
        offsets = [int(peak - x) for (peak, _), x in zip(peaks, anchors)]
        if min(scores) < MIN_SCORE or max(offsets) - min(offsets) > MAX_DRIFT:
            raise ValueError(f"{filename} does not match r1 at all anchors: scores {scores}, offsets {offsets}")
        shift = sorted(offsets)[1]
        left, right = start + shift, end + shift
        if not previous_end <= left < right <= len(full):
            raise ValueError(f"{filename} boundary overlaps another verse or falls outside the recording")
        previous_end = right
        result.append({
            "ayah": ayah, "start_ms": round(left / RATE * 1000), "end_ms": round(right / RATE * 1000),
            "match_min": round(min(scores), 5), "clip_url": CLIP_DIR + filename,
        })
    return {
        "surah": chapter, "audio_sha256": file_hash(path, "sha256"),
        "source_url": f"https://cdn.mp3quran.net/audio/yasser-salama/r1/{chapter:03}.mp3",
        "duration_ms": round(len(full) / RATE * 1000), "method": "three checked waveform anchors per verse",
        "status": "waveform_matched_ear_review_pending", "verses": result,
    }


def main():
    cli = ArgumentParser(description=__doc__)
    cli.add_argument("surahs", type=int, nargs="+", metavar="SURAH")
    cli.add_argument("--input", type=Path, default=ROOT / ".tools/downloads")
    cli.add_argument("--output", type=Path, default=ROOT / "build-check/yasser-wave-matches")
    args = cli.parse_args()
    manifest = (args.input / "yasser-everyayah.md5").read_text(encoding="ascii")
    digests = {filename.lstrip("*"): digest for digest, filename in
               (line.split(maxsplit=1) for line in manifest.splitlines() if line.strip())}
    verses = json.loads((ROOT / "app/src/main/assets/quran.json").read_text(encoding="utf-8"))["ayahs"]
    verse_keys = {verse["verse_key"] for verse in verses}
    expected_files = {f"{int(surah):03}{int(ayah):03}.mp3" for surah, ayah in
                      (key.split(":") for key in verse_keys)}
    if len(verse_keys) != 6236 or set(digests) != expected_files:
        raise ValueError("EveryAyah manifest differs from the 6,236-ayah Hafs index")
    print("EveryAyah checksums cover all 6,236 Hafs ayahs")
    args.output.mkdir(parents=True, exist_ok=True)
    failed = 0
    for chapter in args.surahs:
        ayahs = sorted(int(key.split(":")[1]) for key in verse_keys if key.startswith(f"{chapter}:"))
        if not ayahs:
            raise ValueError(f"Invalid surah {chapter}")
        try:
            result = match_chapter(chapter, ayahs, args.input, digests)
        except (ValueError, OSError, subprocess.CalledProcessError) as error:
            print(f"Surah {chapter:03}: {error}")
            failed += 1
            continue
        (args.output / f"{chapter:03}.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
        print(f"Surah {chapter:03}: {len(ayahs)} waveform-verified verse ranges")
    return int(bool(failed))


if __name__ == "__main__":
    raise SystemExit(main())
