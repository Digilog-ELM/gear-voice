# GearVoice (`hmgapi.gear-voice`)

Korean gear-shift voice announcer for Hyundai/Kia **Gen5W AVNT** head units (Android 4.4.2 KitKat, NEMESIS + HMG-API).

현대·기아 **Gen5W** 헤드유닛(Android 4.4.2, NEMESIS + HMG-API)용 **기어 변속 음성 안내** 패키지입니다.

---

## Features / 주요 기능

- **Settled-gear announcement (0.6s debounce)**: Ignores intermediate gears swept on the shift dial (e.g. `P → R → N → D`) and speaks only the final settled gear once. Silent on boot/wake baseline.
- **3 selectable voice packs per gear**: Independently assign `음성 1` / `음성 2` / `음성 3` for each gear (`D`, `R`, `N`, `P`) in the 1920×720 settings screen.
- **Instant preview**: Tapping any voice pack button saves the choice and immediately plays a preview clip.
- **Per-gear & master toggles + live gear display**: Enable/disable individual gears and view live detected gear and vehicle signal source.
- **Launch from App Icon or NEMESIS Manager**: Tapping the app icon or **Launch** in NEMESIS Manager opens the settings screen directly.

## Safety Architecture / 안전 설계

- **Never touches head-unit or Android volumes**: No `AudioManager` volume read/write calls exist anywhere in the codebase. On Gen5W, notification/navi/TTS volumes are linked; keeping them untouched prevents sudden volume spikes.
- **Loudness-normalized PCM audio**: All 12 clips (3 packs × P/R/N/D) are normalized to `-12 LUFS` with `-1.5 dBTP` limiting and `150 ms` leading silence (`22,050 Hz` mono `s16le` PCM). The in-app volume slider strictly attenuates (`0%–100%`, never boosts above `1.0x`).
- **Safe Micom audio mix channel (`MicomMix`)**: Clears any stale stream with `endAudio()` before `startAudio()`, and closes the channel cleanly `700 ms` after playback completes.
- **Off-UI root daemon (`GearVoiceDaemon`)**: Reads vehicle gear signals (`ISystemService.getGearPStatus`, `IPgsService.isReverseStatus`, `tm_hscan_service.getGearPosition`, dynamic `com.hkmc*` gear discovery, power-off check) in a separate root Dalvik process managed by `hmgapid` (`restart: true`), with KitKat `LocalSocket` FD leak prevention (`closeAccepted`).
- **Diagnostic logging**: Records discovered services, raw gear transitions, announced gears, and errors to `/data/local/tmp/gear-voice.log`.

## Requirements / 요구 사항

- Hyundai / Kia **Gen5W** head unit (Android 4.4.2 KitKat)
- **NEMESIS** + **HMG-API (`>= 1.0.2`)** installed

> **Important**: If an older gear-voice package (such as `hmgapi.mq4-gear-voice`) is installed, uninstall it first to avoid duplicate announcements.

## Installation & Removal / 설치 및 제거

- **NEMESIS Package Store**: Install `GearVoice` (`hmgapi.gear-voice`) from NEMESIS Manager, then reboot the head unit.
- **USB Install**: Extract `gear-voice-<version>-nemesis.zip` onto the root of a FAT32/exFAT USB stick (`NEMESIS.data` and `packages/hmgapi.gear-voice.zip`), plug into the head unit, confirm install, and reboot.
- **Uninstall**: Remove `GearVoice` from NEMESIS Manager (or run `nemesis uninstall hmgapi.gear-voice`) and reboot.
- See [README_KO.txt](README_KO.txt) for detailed Korean instructions.

## Project Layout / 프로젝트 구조

```text
app/            Android app (MainActivity, VoiceService, MicomMix, VoicePrefs, BootReceiver) & PCM clips
svc/            Root Dalvik daemon (GearVoiceDaemon, GearReader, GearAnnouncer)
mod/            HMG-API mod.json, settings.json, and NEMESIS launch script (bin/open.sh)
tools/          Audio normalization & PCM conversion script (make_clips.py)
scripts/        Windows PowerShell build & verification pipeline (build.ps1)
tests/host/     Host JVM unit tests (GearVoiceHostTest.java — 59 assertions)
preview/        Interactive 1920x720 browser preview with audio playback
```

## Build / 빌드

Requires JDK 11, Android SDK (`android-28` + `build-tools 28.0.3`), `HMG-API` engine tools, and `ffmpeg` (only when regenerating PCM clips):

```powershell
# Optional: regenerate normalized PCM clips from pack1/pack2/pack3 source recordings
python tools/make_clips.py <path-to-voice-packs>

# Build signed HMG-API mod, NEMESIS package, and USB stick ZIP + run host tests
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
```

Signing keys are generated locally under `keys/` (excluded from Git via `.gitignore`).

## License

MIT License — see [LICENSE](LICENSE).
