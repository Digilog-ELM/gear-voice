#!/usr/bin/env python3
"""Convert 8 voice packs (pack1..pack8 x p/r/n/d .wav/.mp3) into:
  1) app/assets/voice/pack{1..8}/{p,r,n,d}.pcm  (22,050 Hz mono s16le, loudness-normalized)
  2) preview/audio/pack{1..8}/{p,r,n,d}.wav    (same processed audio wrapped as WAV for browser preview)

Supports either `pack1..pack8` folders or the numbered display-name folders:
  1.Girl KO(child1), 2.Girl KO(child2), 3.Girl KO(사투리),
  4.Male KO(standard), 5.Female KO(standard),
  6.Female ENG, 7.Male ENG, 8.Robotics

Processing per clip:
  - Trim leading/trailing silence (-45 dB)
  - Normalize integrated loudness to -12 LUFS (same perceived loudness across all 8 packs & 4 gears)
  - Limit peaks to -1 dBFS (alimiter=limit=0.89)
  - Prepend 150 ms silence so the Micom mix channel is fully open before speech starts

Usage:
  python tools/make_clips.py <source_root>
"""
import os
import shutil
import subprocess
import sys
import wave

PACK_SPECS = [
    ("pack1", ("pack1", "1.Girl KO(child1)")),
    ("pack2", ("pack2", "2.Girl KO(child2)")),
    ("pack3", ("pack3", "3.Girl KO(사투리)")),
    ("pack4", ("pack4", "4.Male KO(standard)")),
    ("pack5", ("pack5", "5.Female KO(standard)")),
    ("pack6", ("pack6", "6.Female ENG")),
    ("pack7", ("pack7", "7.Male ENG")),
    ("pack8", ("pack8", "8.Robotics")),
]

AUDIO_EXTS = (".mp3", ".wav", ".m4a", ".ogg", ".flac")


def find_ffmpeg():
    exe = shutil.which("ffmpeg")
    if exe:
        return exe
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception:
        pass
    sys.exit("ffmpeg not found. Install ffmpeg or `pip install imageio-ffmpeg`.")


def resolve_pack_dir(src_root, candidates):
    for name in candidates:
        p = os.path.join(src_root, name)
        if os.path.isdir(p):
            return p
    sys.exit(f"Missing pack directory in {src_root}: tried {candidates}")


def find_gear_file(pack_dir, gear):
    for fn in sorted(os.listdir(pack_dir)):
        stem, ext = os.path.splitext(fn)
        if stem.lower() == gear and ext.lower() in AUDIO_EXTS:
            return os.path.join(pack_dir, fn)
    sys.exit(f"Missing {gear}.* in {pack_dir}")


def main():
    if len(sys.argv) < 2:
        sys.exit("Usage: python tools/make_clips.py <folder containing pack1..pack8>")

    src_root = sys.argv[1]
    proj_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    pcm_root = os.path.join(proj_root, "app", "assets", "voice")
    wav_root = os.path.join(proj_root, "preview", "audio")
    ffmpeg = find_ffmpeg()

    trim = "silenceremove=start_periods=1:start_threshold=-45dB:start_silence=0.02"
    af = ",".join([
        trim, "areverse", trim, "areverse",
        "loudnorm=I=-12:TP=-1.5:LRA=7",
        "alimiter=limit=0.89",
        "adelay=150:all=1",
    ])

    total_bytes = 0
    for pack_id, candidates in PACK_SPECS:
        pack_src = resolve_pack_dir(src_root, candidates)
        pack_pcm_dir = os.path.join(pcm_root, pack_id)
        pack_wav_dir = os.path.join(wav_root, pack_id)
        os.makedirs(pack_pcm_dir, exist_ok=True)
        os.makedirs(pack_wav_dir, exist_ok=True)

        for g in "prnd":
            src_file = find_gear_file(pack_src, g)
            dst_pcm = os.path.join(pack_pcm_dir, g + ".pcm")
            subprocess.run([
                ffmpeg, "-v", "error", "-y", "-i", src_file,
                "-af", af,
                "-ar", "22050", "-ac", "1", "-f", "s16le", dst_pcm
            ], check=True)

            with open(dst_pcm, "rb") as fh:
                pcm_bytes = fh.read()
            secs = len(pcm_bytes) / 2.0 / 22050.0
            assert 0.3 < secs < 6.5, f"{dst_pcm} is {secs:.2f}s long: check recording"
            total_bytes += len(pcm_bytes)

            dst_wav = os.path.join(pack_wav_dir, g + ".wav")
            with wave.open(dst_wav, "wb") as wf:
                wf.setnchannels(1)
                wf.setsampwidth(2)
                wf.setframerate(22050)
                wf.writeframes(pcm_bytes)

            print(f"{pack_id}/{g}.pcm  {len(pcm_bytes):7d} B  ({secs:.2f}s)  <- {os.path.basename(src_file)}")

    print(f"TOTAL: 32 clips, {total_bytes / 1024 / 1024:.2f} MB")


if __name__ == "__main__":
    main()
