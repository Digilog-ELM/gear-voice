# GearVoice (`hmgapi.gear-voice`)

Universal gear-shift voice announcer for Hyundai / Kia / Genesis **Gen5W AVNT** head units (Android 4.4.2 KitKat, NEMESIS + HMG-API).  
**Author: `Digilog-ELM`**

현대·기아·제네시스 **Gen5W** 헤드유닛(Android 4.4.2, NEMESIS + HMG-API)용 **기어 변속 음성 안내** 패키지입니다. (**제작: `Digilog-ELM`**)

---

## Features / 주요 기능 (v0.4.0)

- **Settled-gear announcement (0.6s debounce)**: Ignores intermediate gears swept on the shift dial (e.g. `P → R → N → D`) and speaks only the final settled gear once. Silent on boot/wake baseline.
- **8 selectable voice packs per gear**: Independently assign any of 8 normalized voice packs (`1. Girl KO (child1)` ~ `8. Robotics`) to each gear (`D`, `R`, `N`, `P`), or apply one pack to all gears at once.
  1. `Girl KO (child1)`
  2. `Girl KO (child2)`
  3. `Girl KO (사투리 / Dialect)`
  4. `Male KO (standard)`
  5. `Female KO (standard)`
  6. `Female ENG`
  7. `Male ENG`
  8. `Robotics`
- **Automatic Korean / English UI**: Automatically follows the Gen5W head-unit language (`persist.sys.language` / `Locale`). Defaults to `1. Girl KO (child1)` on Korean AVNs and `6. Female ENG` on English AVNs.
- **Clean preview UX**: Tapping a gear card (`D/R/N/P`) switches the edit target silently; tapping **`▶ 듣기` / `▶ Play`** or any of the 8 voice pack buttons plays an immediate preview.
- **Per-gear & master toggles + live gear display**: Enable/disable individual gears and view live detected gear and daemon signal source.
- **Launch from App Icon or NEMESIS Manager**: Tapping the app icon or **Launch** in NEMESIS Manager opens the 1920×720 settings screen directly.

## Safety Architecture / 안전 설계

- **Never touches head-unit or Android volumes**: No `AudioManager` volume read/write calls exist anywhere in the codebase. On Gen5W, notification/navi/TTS volumes are linked; keeping them untouched prevents sudden volume spikes.
- **Loudness-normalized PCM audio**: All 32 clips (8 packs × P/R/N/D) are normalized to `-12 LUFS` with `-1.5 dBTP` limiting and `150 ms` leading silence (`22,050 Hz` mono `s16le` PCM). The in-app volume slider strictly attenuates (`0%–100%`, never boosts above `1.0x`).
- **Safe Micom audio mix channel (`MicomMix`)**: Clears any stale stream with `endAudio()` before `startAudio()`, retries once on busy bus, and closes the channel cleanly `700 ms` after playback completes.
- **Off-UI root daemon (`GearVoiceDaemon`)**: Reads vehicle gear signals (`ISystemService.getGearPStatus`, `MicomAudioService` physical `onReverseStatus` log tail to handle AVM/Rear View Keep-On, `com.hkmc.vr.isGearNState`, `tm_hscan_service.getGearPosition`) in a separate root Dalvik process managed by `hmgapid` (`restart: true`), with KitKat `LocalSocket` FD leak prevention (`closeAccepted`).
- **Diagnostic logging**: Records discovered services, raw gear transitions, announced gears, and errors to `/data/local/tmp/gear-voice.log`.

## Requirements / 요구 사항

- Hyundai / Kia / Genesis **Gen5W** head unit (Android 4.4.2 KitKat)
- **NEMESIS** + **HMG-API (`>= 1.0.2`)** installed

> **Important**: If an older gear-voice package (such as `hmgapi.mq4-gear-voice`) is installed, uninstall it first to avoid duplicate announcements.

## Installation & Removal / 설치 및 제거

- **NEMESIS Package Store**: Install `GearVoice` (`hmgapi.gear-voice`) from NEMESIS Manager, then reboot the head unit.
- **USB Install**: Extract `gear-voice-<version>-nemesis.zip` onto the root of a FAT32/exFAT USB stick (`NEMESIS.data` and `packages/hmgapi.gear-voice.zip`), plug into the head unit, confirm install, and reboot.
- **Uninstall**: Remove `GearVoice` from NEMESIS Manager (or run `nemesis uninstall hmgapi.gear-voice`) and reboot.
- See [README_KO.txt](README_KO.txt) for detailed Korean instructions.

## Project Layout / 프로젝트 구조

```text
app/            Android app (MainActivity, UiLang, VoiceService, MicomMix, VoicePrefs, BootReceiver) & 32 PCM clips
svc/            Root Dalvik daemon (GearVoiceDaemon, GearReader, GearAnnouncer, ReverseLogTail)
mod/            HMG-API mod.json, settings.json, and NEMESIS launch script (bin/open.sh)
tools/          Audio normalization & PCM conversion script (make_clips.py)
scripts/        Windows PowerShell build & verification pipeline (build.ps1)
tests/host/     Host JVM unit tests (GearVoiceHostTest.java)
preview/        Interactive 1920x720 browser preview with KR/EN toggle & audio playback
```

## Build / 빌드

Requires JDK 11, Android SDK (`android-28` + `build-tools 28.0.3`), `HMG-API` engine tools, and `ffmpeg` (only when regenerating PCM clips):

```powershell
# Optional: regenerate 32 normalized PCM clips from the 8 source voice pack folders
python tools/make_clips.py <path-to-voice-packs>

# Build signed HMG-API mod, NEMESIS package, and USB stick ZIP + run host tests
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
```

Signing keys are stored locally (excluded from Git via `.gitignore`).

## License

MIT License — Copyright (c) `Digilog-ELM` — see [LICENSE](LICENSE).
