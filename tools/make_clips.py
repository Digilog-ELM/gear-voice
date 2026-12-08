#!/usr/bin/env python3
"""Convert 3 voice packs (pack1, pack2, pack3 x p/r/n/d .wav/.mp3) into:
  1) app/assets/voice/pack{1,2,3}/{p,r,n,d}.pcm  (22,050 Hz mono s16le, loudness-normalized)
  2) preview/audio/pack{1,2,3}/{p,r,n,d}.wav    (same processed audio wrapped as WAV for browser preview)

Processing per clip:
  - Trim leading/trailing silence (-45 dB)
  - Normalize integrated loudness to -12 LUFS (same perceived loudness across all 3 packs & 4 gears)
  - Limit peaks to -1 dBFS (alimiter=limit=0.89)
  - Prepend 150 ms silence so the Micom mix channel is fully open before speech starts

Usage:
  python tools/make_clips.py <source_root_with_pack1_pack2_pack3>
"""
import glob
import os
import shutil
import subprocess
import sys
import wave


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


def main():
    if len(sys.argv) < 2:
        sys.exit("Usage: python tools/make_clips.py <folder containing pack1, pack2, pack3>")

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

    for pack in ("pack1", "pack2", "pack3"):
        pack_src = os.path.join(src_root, pack)
        if not os.path.isdir(pack_src):
            sys.exit(f"Missing pack directory: {pack_src}")
        pack_pcm_dir = os.path.join(pcm_root, pack)
        pack_wav_dir = os.path.join(wav_root, pack)
        os.makedirs(pack_pcm_dir, exist_ok=True)
        os.makedirs(pack_wav_dir, exist_ok=True)

        for g in "prnd":
            found = [
                f for f in glob.glob(os.path.join(pack_src, g + ".*"))
                if f.lower().endswith((".mp3", ".wav", ".m4a", ".ogg", ".flac"))
            ]
            if not found:
                sys.exit(f"Missing {g}.* in {pack_src}")

            dst_pcm = os.path.join(pack_pcm_dir, g + ".pcm")
            subprocess.run([
                ffmpeg, "-v", "error", "-y", "-i", found[0],
                "-af", af,
                "-ar", "22050", "-ac", "1", "-f", "s16le", dst_pcm
            ], check=True)

            pcm_bytes = open(dst_pcm, "rb").read()
            secs = len(pcm_bytes) / 2.0 / 22050.0
            assert 0.3 < secs < 6.5, f"{dst_pcm} is {secs:.2f}s long: check recording"

            dst_wav = os.path.join(pack_wav_dir, g + ".wav")
            with wave.open(dst_wav, "wb") as wf:
                wf.setnchannels(1)
                wf.setsampwidth(2)
                wf.setframerate(22050)
                wf.writeframes(pcm_bytes)

            print(f"{pack}/{g}.pcm  {len(pcm_bytes):7d} B  ({secs:.2f}s)  <- {os.path.basename(found[0])}")


if __name__ == "__main__":
    main()
