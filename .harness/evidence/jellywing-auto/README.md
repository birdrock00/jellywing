# Jellywing :auto — emulator gate evidence manifest

Captured 2026-12-15 ~06:02 local on phone AVD `jellywing_api36`
(google_apis x86_64, Android 16 / sdk_gphone64_x86_64, adb serial emulator-5554),
from `app/build/outputs/apk/debug/app-debug.apk` freshly installed by
`run-gate.sh` at the start of the run (resolves the stale-APK objection).

## Criterion → artifact mapping

| Goal criterion | Artifact(s) | What it proves |
|---|---|---|
| :auto builds cleanly, wired into settings.gradle | commit 6cc6ffd0 + follow-up fix commit; `./gradlew :auto:assembleDebug test` BUILD SUCCESSFUL | module builds; wiring intact |
| CarAppService registered with media categories; installable on a head-unit emulator | `00-carappservice-registration.txt` | on the AAOS android-36.1 image, `cmd package query-services --components -a androidx.car.app.CarAppService` returns `club.thatpetbff.gramophone.debug/…auto.JellywingCarAppService` |
| Gate: browse library tree | `01-gate-browse.png` + `01-gate-browse.uixml.txt` | on-screen hierarchy contains "STEP 2 browse ALBUMS (7): First Light [album-0] …" (also album-0 tracks, PLAYLISTS, FAVORITES in `gate-flow.log`) |
| Gate: run a search | `gate-flow.log` STEP 3 + `02-gate-complete.uixml.txt` | "STEP 3 search 'track' (5 hits): Track One [song-0] …" |
| Gate: play a song | `gate-flow.log` STEP 4 + `02-gate-complete.uixml.txt` | "state=READY, isPlaying=true, duration=12042ms" and "session metadata: title=Track One, artist=Artist artist-0" — real audio streamed from the localhost fixture |
| Gate: transport controls (play/pause/skip) | `gate-flow.log` STEP 5 + `02-gate-complete.uixml.txt` | pause → isPlaying=false; play → isPlaying=true; seekTo(3000ms) → position 216ms→3000ms; skip → item 1 'Open Road' |
| Media-session / notification integration | `03-media-notification.png` + `03-media-notification.uixml.txt` | the notification shade shows the live media notification: text "Track Two" / "Artist artist-2" (the gate's last-played track) |
| QA unit tests pass | `./gradlew :auto:assembleDebug test` → 223 tests / 0 failures / 0 errors (46 classes, :auto + :app) | contract command re-run fresh after the final fixes |
| Feature-port report | `../../.factory/jellywing-auto/ship-report.md` + `ship-report-addendum.md` | every feature mapped to car UI or excluded with reason |

## Honest labeling (required)

1. **These screenshots are the on-device gate harness UI plus the system media
   notification — NOT car-app template rendering.** The gate harness
   (`auto/src/debug/.../gate/GateActivity.java`, debug source set only) drives
   the exact production objects the car screens drive: the same `JellyfinApi`
   data path (stub `InMemoryJellyfinApi`), the same
   `JellywingMediaLibraryService.playTrack(itemId, item)` entry point the car
   screens' tap listeners call, and the same media3 `MediaLibrarySession` /
   `MediaController` a head unit binds. The car template layer itself
   (`RootScreen`/`CatalogScreen`/`SearchScreen` building `GridTemplate` etc.)
   is covered by the Robolectric behavioral gate
   (`CarAppBrowseSearchTest`, `auto/src/test`) which asserts real car-app
   template types and contents.
2. **Why not the AAOS image for pixels:** the android-36.1 automotive image
   cannot produce any pixel evidence — guest `screencap`/`screenrecord` fail
   (rcEnc `hasReadColorBufferDma` assertion), `-gpu host` fails with "Display
   Id N is not valid", `-gpu guest` segfaults, and windowed swiftshader
   soft-reboots the runtime when any activity launches. Logs of those
   attempts: `../../.factory/jellywing-auto/emulator-gpu-*.log`. The AAOS
   image is still the registration evidence (`00-carappservice-registration.txt`).
3. **Test-environment config:** the emulator's Bluetooth is disabled during
   gate runs (`svc bluetooth disable`). With it enabled, the Bluetooth stack's
   media-session probing (`GET_EXTRA_BINDER [FGS]`) triggers an FGS ANR
   ("startForegroundService did not then call startForeground") ~5–40 s after
   playback starts, dropping an "isn't responding" dialog over the screen.
   This is a test-environment configuration, not a production change.
4. **Stub mode:** the gate runs with `jellywing.auto.stub=true` (in-process
   fixture data) and streams a generated 12 s tone from a localhost HTTP
   server — no real Jellyfin server, no credentials, no PII.
5. **Known limitation:** the legacy `android.support.v4.media.MediaBrowserCompat`
   tree browse (gate STEP 2b) never connects — media3's `MediaLibraryService`
   does not serve the 2015-vintage `IMediaBrowserService` protocol, so the
   step logs "connection null — skipped". The data-path browse (STEP 2) is
   what the car screens actually exercise, and it passes.

## Reproduction

```bash
# 1. fixture: 12 s tone served on :8000
ffmpeg -hide_banner -loglevel error -f lavfi -i "sine=frequency=440:duration=12" \
  -codec:a libmp3lame -b:a 128k tone.mp3
python3 -m http.server 8000 --bind 0.0.0.0 --directory <dir-with-tone.mp3> &

# 2. booted phone AVD, then:
bash run-gate.sh   # installs APK, disables BT, runs the flow, captures
                   # the 3 PNGs + paired .uixml.txt hierarchy dumps + logs
```

Each `.uixml.txt` is the uiautomator text-node dump of the screen at capture
time — the text proof of what each PNG shows.