"""Measure candidate ayah boundaries against the exact MP3Quran Yasser r1 recording."""
from argparse import ArgumentParser
from pathlib import Path
import hashlib
import json
import statistics
import subprocess

MODEL_SHA256 = "58de6db034bb4f6516b3bc1c68e7a0ac4e77abffe603a550ee87b39dcd0c7ac6"
SOURCE = "https://cdn.mp3quran.net/audio/yasser-salama/r1/"
ROOT = Path(__file__).resolve().parents[1]


def checksum(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def duration_ms(audio):
    duration = subprocess.check_output(
        ["ffprobe", "-v", "error", "-show_entries", "format=duration",
         "-of", "default=noprint_wrappers=1:nokey=1", str(audio)],
        text=True,
    )
    return round(float(duration.strip()) * 1000)


def summarize(audio, surah, words, aligned):
    duration = duration_ms(audio)
    expected = [ayah for chapter, ayah in words if chapter == surah]
    if sorted(aligned) != expected:
        raise ValueError(f"Expected {expected}, got {sorted(aligned)}")
    result = []
    warnings = []
    previous_end = 0
    for ayah in expected:
        segments = aligned[ayah]
        expected_words = {token[0] for token in words[surah, ayah]}
        if {segment[0] for segment in segments} != expected_words:
            warnings.append(f"{surah}:{ayah} incomplete word alignment")
        start = min(segment[1] for segment in segments)
        end = max(segment[2] for segment in segments)
        # The acoustic frames are 40 ms wide and may round a trailing edge past EOF.
        if duration < end <= duration + 40:
            end = duration
        if not previous_end <= start < end <= duration:
            warnings.append(f"{surah}:{ayah} overlapping or invalid boundaries")
        confidence = statistics.mean(segment[3] for segment in segments)
        worst = min(segment[3] for segment in segments)
        if confidence < .75 or worst < .35:
            warnings.append(f"{surah}:{ayah} weak alignment")
        result.append({"ayah": ayah, "start_ms": start, "end_ms": end,
                       "average_confidence": round(confidence, 3), "min_confidence": round(worst, 3)})
        previous_end = end
    return {
        "reciter": "Yasser Salama", "riwayah": "hafs", "surah": surah,
        "audio_url": f"{SOURCE}{surah:03}.mp3", "sha256": checksum(audio), "duration_ms": duration,
        "status": "pending_listening_review", "warnings": warnings, "verses": result,
    }


def main():
    args = ArgumentParser(description=__doc__)
    args.add_argument("surahs", nargs="+", type=int, choices=range(1, 115), metavar="SURAH")
    args.add_argument("--model", type=Path, required=True)
    args.add_argument("--input", type=Path, default=ROOT / ".tools/downloads")
    args.add_argument("--output", type=Path, default=ROOT / "build-check/yasser-candidates")
    options = args.parse_args()
    if checksum(options.model) != MODEL_SHA256:
        raise ValueError("Unexpected acoustic-model SHA-256")
    import quran_word_align.align as align
    align.MODEL = options.model.resolve()
    words = align.mushaf_words("hafs")
    model = align.Model()
    options.output.mkdir(parents=True, exist_ok=True)
    for surah in options.surahs:
        audio = options.input / f"yasser-{surah:03}.mp3"
        aligned = align.align_recording(surah, audio, words, model)
        result = summarize(audio, surah, words, aligned)
        target = options.output / f"{surah:03}.json"
        target.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
        print(f"{surah:03}: {len(result['verses'])} candidate boundaries, {len(result['warnings'])} warnings")


if __name__ == "__main__":
    main()
