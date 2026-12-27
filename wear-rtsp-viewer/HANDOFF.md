# RTSP Watch: project handoff

A standalone Wear OS app (Samsung Galaxy Watch Ultra, Wear OS 5) that shows a home security camera:
direct RTSP on home Wi‑Fi (video + sound), Home Assistant's live stream away from home, and a
snapshot tile. Java, no third-party libraries, built without Gradle.

- Code: `wear-rtsp-viewer/` on branch `ccr-2b6dc302-9ctyoi` of `omerbitas/home-assistant.io`
  (it sits in a docs-site fork only because that was the session's repository; it is self-contained
  and can be moved to its own repository as-is).
- User guide: [`README.md`](README.md). This file is for whoever continues the work.

## 1. Status

| Feature | State |
|---|---|
| Direct RTSP video (H.264/H.265), TCP interleaved | Works on the watch |
| Camera sound (AAC, G.711), starts muted | Works on the watch |
| Snapshot tile (refreshes while on screen) | Works on the watch |
| Battery limits (tile, 5‑min auto‑pause, stop after 3 failures) | Delivered; no complaint since |
| App icon opens the live view directly | Delivered, **not yet confirmed** by the user |
| **Away mode via Home Assistant live stream (HLS)** | Delivered, passes bench tests, **not yet confirmed on the watch** |
| Away snapshots fallback; tile away from home | Delivered, not yet confirmed |

The two newest builds (away mode through Home Assistant's live stream, icon opens live view) were
sent to the user but not yet reported on. **First thing to do: ask how away mode behaves.** The
screen shows the real error if it fails (see §8).

## 2. The user's setup

- Watch: Galaxy Watch Ultra, LTE, **no rotating bezel**. Phone: Android (Samsung).
- Camera: Eufy, `rtsp://<user>:<pass>@192.168.1.175/live0`. It sends H.264 1920×1088 at 15 fps plus AAC mono 16 kHz.
  RTP marker bits are unreliable, and sequence numbers are shared with audio (see §7).
- Home Assistant with Nabu Casa remote access. Since late November 2026 the camera is
  `camera.bedroom_carmel_camera` ("Carmel Camera", area Kids Room, Eufy Indoor Cam Pan&Tilt 4K) from
  the **`eufy_home_security`** custom integration (supported_features 2 = stream). Before that it was
  a Generic camera `camera.192_168_1_175` (stream URL only), which no longer exists. Renaming it broke
  away mode with "Camera not found" / HTTP 404, so `HA_CAMERA` must match the current entity ID
  (`{{ states.camera | map(attribute='entity_id') | list }}` in Developer Tools → Template).
- Installs APKs with **Wear Installer 2** on the phone over Wi‑Fi debugging. Phone hotspot did not work for this.
- Wants: fewest taps, short plain explanations, no surprises, and to be told what was not tested.

## 3. Secrets (never commit)

The personal APK has the camera URL, Nabu Casa URL and a Home Assistant long-lived token baked in
as string resources. None of these are in git; they're passed to `build.sh` as environment variables
(§5). The user has them: camera login in the Eufy app, token in Home Assistant under
Profile → Security. If you need them, ask the user. The token can be revoked there at any time.
The APK file itself contains them: don't publish personal builds. `release/RtspWatch.apk` is the
generic build with nothing baked in.

## 3a. Settings entered on the watch (since 27 Dec 2026)

The "Camera setup" launcher entry (and the stream list) has a Home Assistant section: URL, access
token, camera entity. They're kept in SharedPreferences `home_assistant` and win over the
build-time strings, so a generic APK works for the user with nothing baked in. The camera URL is
added in the same screen. adb extras `ha_url`, `ha_token`, `ha_camera` (with `add_url`) set them
from a computer. The 27 Dec build is signed with a new debug key, so the old app must be
uninstalled first.

## 4. Files

```
wear-rtsp-viewer/
  HANDOFF.md                this file
  README.md                 user guide (install, adding streams, features)
  build.sh                  Gradle-free build: aapt2 → javac → dx → zipalign → apksigner
  build.gradle.kts, settings.gradle.kts, gradle.properties, app/build.gradle.kts
                            standard Gradle/AGP project (never built: see §5)
  release/RtspWatch.apk     generic APK (no camera or token inside)
  tools/setup-build-env.sh  installs build + test dependencies, downloads android.jar
  test/
    run-tests.sh            end-to-end tests on the JVM (13 checks, all passing)
    rtsp_server.py          GStreamer RTSP test camera (H.264/H.265/AAC/G.711, Digest/Basic)
    fake_ha.py              fake Home Assistant: WebSocket auth + camera/stream + LL-HLS fMP4
    RtspHarness.java, HaLiveHarness.java   run the app classes on a plain JVM
    stubs/android/...       JVM stand-ins for android.net.Uri and android.util.Base64
    check_tone.py           checks decoded audio is the 440 Hz test tone
  app/src/main/
    AndroidManifest.xml     activities, tile service, permissions, standalone Wear app
    res/                    layouts, strings (incl. empty build-time config slots), icons, tile preview
    java/com/omerbitas/rtspwatch/
      LiveActivity.java       launcher + tile entry: opens the first saved stream in a fresh task
      MainActivity.java       stream list; only shown when nothing is saved (+ adb "add_url" extra)
      StreamStore.java        saved streams (SharedPreferences, JSON); seeds the build-time URL
      PlayerActivity.java     live view: network choice, direct vs Home Assistant, gestures,
                              diagnostics overlay, auto-pause, retry/stop logic
      RtspClient.java         RTSP client: DESCRIBE/SETUP/PLAY over TCP interleaved, Basic/Digest,
                              H.264/H.265 depacketising, AAC (RFC 3640 + LATM) and G.711 tracks,
                              keep-alive, TEARDOWN on stop
      VideoDecoder.java       MediaCodec (hardware) to SurfaceView, lowest latency, key-frame resync
      H264Sps.java            reads picture size from the SPS (sizes the decoder's input buffers)
      AudioPlayer.java        AAC via MediaCodec, G.711 in software, to a non-blocking AudioTrack
      AacConfig.java          builds the AAC AudioSpecificConfig (incl. from LATM StreamMuxConfig)
      HaLiveStream.java       Home Assistant away mode: WebSocket login → camera/stream → HLS
                              playlist polling → fMP4 parts → paced samples
      Fmp4.java               minimal fragmented-MP4 demuxer (avcC/hvcC/esds, moof/traf/trun)
      HomeAssistant.java      config from resources; camera_proxy snapshots; snapshot "stream"
      CameraTileService.java  tile, implemented directly on the tile binder protocol
      Snapshot.java           one decoded frame as RGB565 (RTSP grab, or from a Bitmap); feed mode
```

## 5. Build

There's no Android SDK and no Gradle: Google's download hosts (dl.google.com, maven.google.com)
were blocked where this was built. Everything comes from Debian packages plus one `android.jar`.

```sh
sudo tools/setup-build-env.sh                 # apt packages + ~/android-sdk/platforms/android-34/android.jar
export ANDROID_JAR=$HOME/android-sdk/platforms/android-34/android.jar
./build.sh                                    # → build/manual/RtspWatch.apk (generic)

# Personal build (what the user installs):
DEFAULT_STREAM_URL='rtsp://USER:PASS@192.168.1.175/live0' \
HA_URL='https://XXXX.ui.nabu.casa' HA_TOKEN='…' HA_CAMERA='camera.bedroom_carmel_camera' \
KEYSTORE=/path/to/rtspwatch-signing.keystore \
./build.sh
```

- Tool versions used for every APK so far (Ubuntu 24.04 packages): aapt2 2.19-debian (`aapt`
  1:14~beta1-2build3), apksigner 0.9 (`apksigner` 31.0.2-1ubuntu1), dx 1.16 (`dalvik-exchange`
  10.0.0+r36-4), zipalign (`zipalign` 1:10.0.0+r36-1ubuntu2), OpenJDK javac 21.0.12.1 for the installed
  APKs (21.0.13.1 on the latest rebuild), API 34 `android.jar` from the Sable android-platforms mirror.
- **Java 8 bytecode only**: no lambdas or method references in app code. The old `dx` dexer can't handle
  `invokedynamic` (the test harnesses may use lambdas; they never go into the APK).
- **Signing**: `build.sh` uses `$KEYSTORE`, or creates `build/manual/debug.keystore` (password and key
  password `android`, alias `androiddebugkey`). The original key was lost in a machine reset, so the
  29 Nov 2026 build was the first signed with **`rtspwatch-signing.keystore`**, which the user keeps.
  Always build with `KEYSTORE=` pointing to it, or the watch refuses the update ("App not installed")
  and the user must uninstall first.
- The Gradle files are standard AGP 8.5, Java-only, with no dependencies. They should work in Android
  Studio but have never been built. The manifest has no `package` attribute (Gradle uses `namespace`);
  `build.sh` injects it.

## 6. Install on the watch

The user does this with **Wear Installer 2**:
1. Developer options: Settings → About watch → Software information → tap Software version ×7.
2. Turn on ADB debugging and Wireless debugging. Phone and watch must be on the same Wi‑Fi.
3. Enter the watch's IP:port in Wear Installer 2, allow on the watch, install the APK from Downloads.

From a computer: `adb pair`, `adb connect`, `adb install` (see README).

## 7. How it works

**Launch.** Icon and tile both start `LiveActivity`, which opens `PlayerActivity` with the first
saved stream (NEW_TASK | CLEAR_TASK); back goes to the watch face.

**Choosing a connection** (`PlayerActivity`):
1. Request a Wi‑Fi network (`requestNetwork` TRANSPORT_WIFI). Wear OS otherwise routes through the
   phone's Bluetooth link, which can't reach the LAN. If Wi‑Fi comes up, bind the process to it.
   Wait 6 s when Home Assistant is configured, else 10 s, then fall back to the default network (LTE).
   Meanwhile `LanProbe` sends one RTSP OPTIONS to the camera's LAN address over the current
   network (1.5 s timeout). If the camera answers, the watch is home: wait 6 s more for Wi‑Fi, then
   go direct over whatever network there is. Home vs away never depends on the SSID or Wi‑Fi state.
2. If Home Assistant is configured and there's no Wi‑Fi and the camera didn't answer, or a direct
   attempt already failed, use **away mode**. Otherwise connect directly over RTSP.
   If Wi‑Fi comes up later (while on Home Assistant), probe the camera over Wi‑Fi and switch to
   direct if it answers.
3. Away mode tries Home Assistant's **live stream** twice, then falls back to **snapshots**.
4. After 3 failures in a row with no picture, stop and show "Can't reach the camera… Tap to try
   again" plus the last error (battery). After 5 minutes without a touch, pause.

**Direct RTSP** (`RtspClient`): RTP interleaved on the RTSP TCP connection (no UDP, NAT-safe),
channels taken from the SETUP reply (any even channel that isn't audio counts as video). Frames
are split on **timestamp change only**, because the Eufy sets the RTP marker bit mid-frame. There's
**no sequence-gap dropping**: TCP doesn't lose packets, and the Eufy shares one sequence counter
across tracks. TEARDOWN is sent on stop (on its own thread) because the camera allows only a few sessions.

**Away mode** (`HaLiveStream` + `Fmp4`), the same path the Home Assistant app uses:
1. Open the WebSocket `/api/websocket`: `auth_required` → `{"type":"auth","access_token":…}` →
   `auth_ok` → `{"id":1,"type":"camera/stream","entity_id":…,"format":"hls"}` → `result.url`
   (`/api/hls/<token>/master_playlist.m3u8`). HLS URLs carry their own token, so no auth header.
2. GET the master playlist (Home Assistant answers once the stream runs), then poll `playlist.m3u8`
   every 300 ms. LL-HLS parts are `segment/N.P.m4s`; start at the newest part marked
   `INDEPENDENT=YES` and fetch each new part. Without parts, use whole segments.
3. `Fmp4` reads `init.mp4` (SPS/PPS, AAC config) and each part (moof/trun to samples, NAL length
   prefixes converted to start codes). Samples are sorted by **decode time** and paced by it, since
   parts arrive in bursts. If playback falls 1.5 s behind, it re-anchors. Samples go to the same
   `VideoDecoder` / `AudioPlayer` as direct mode.
4. Snapshot fallback: `/api/camera_proxy/<entity>?width=…` in a loop. For a stream-only Generic camera,
   Home Assistant takes stills from the stream, so they update only every keyframe or so.

**Why not MJPEG:** `/api/camera_proxy_stream` calls the camera's `async_camera_image`. A Generic
camera without a still URL returns nothing there, so the stream ends at once. That was the cause of
the "Home Assistant stream ended" bug. Source: `homeassistant/components/camera/entity.py`
(`async_get_still_stream`) and `generic/camera.py`.

**Tile** (`CameraTileService`): AndroidX Tiles couldn't be downloaded, so the service speaks the
binder protocol itself. That means the AIDL interfaces `androidx.wear.tiles.TileProvider` /
`TileCallback` / `ResourcesCallback` / `TileUpdateRequesterService` (transaction codes from the AIDL
`= N` ids), with the layout hand-encoded as protobuf (`androidx.wear.tiles.proto.Tile`, schema 1.0)
and the image sent inline as RGB565.
- **While visible** (enter/leave events): one connection kept open, a frame every 2 s, at most 60 s.
  Direct on Wi‑Fi, else Home Assistant snapshots.
- **Not visible:** at most one refresh every 10 min, only when the system asks, and never switching Wi‑Fi on.
- **While the live view is open,** the tile leaves the camera alone.

## 8. Testing

```sh
test/run-tests.sh      # ~1 min; needs tools/setup-build-env.sh. Expect "All tests passed." (13 checks)
```

The JSON library is Ubuntu's `libandroid-json-java` (Android's own `org.json`); Maven Central wasn't
reachable from the build machine. It covers `RtspClient` (H.264, H.265, AAC ×2, G.711, Digest, Basic, login errors) and `HaLiveStream`
+ `Fmp4` (login, wrong token, wrong camera, 15 fps pacing, clean video/audio decode), with ffmpeg as
the decode reference. The fake Home Assistant follows Home Assistant's source (`stream/hls.py`,
`stream/core.py`, `camera/__init__.py`), not a real install.

**Not covered** (Android-only, no emulator available): MediaCodec / AudioTrack on the watch, the UI,
the tile renderer, Wear OS networking, real Nabu Casa. Those were tested only by the user, with photos.
On the watch:
- **Long-press the live view** to show diagnostics: stage, codec, packets, frames in/out/dropped,
  resolution vs decoder maximum, fps, audio.
- **Errors** are shown on screen.

| On-screen error | Meaning |
|---|---|
| "Home Assistant rejected the access token" | Token revoked or mistyped |
| "Home Assistant: Camera not found (camera.x)" / "camera … not found (HTTP 404)" | `HA_CAMERA` doesn't match an entity (e.g. it was renamed) |
| "Home Assistant stream stopped (HTTP 404)" | Home Assistant stopped the stream (idle 30 s, or the camera went offline) |
| `UnknownHostException` / `ConnectException` | Watch has no internet |
| "failed to connect to /192.168.1.175" | Not on the home network: expected away from home without Home Assistant |

## 9. Known risks and limitations

- **Away mode is untested on real hardware.** If it fails, the snapshot fallback should still show
  pictures. The likeliest problem spots are Nabu Casa handling of the WebSocket, and HLS part timing
  on a slow LTE link.
- Away latency is about 2–5 s (Home Assistant parts are 1 s, and playback starts at the newest
  keyframe part). The snapshot fallback is slow, with no sound.
- Home Assistant's LL-HLS blocking reload (`_HLS_msn` / `_HLS_part`) isn't used; plain polling is
  simpler and was enough in tests.
- `rtsps://` isn't routed through the Wi‑Fi network's socket factory in the tile.
- If the HA stream restarts (`#EXT-X-DISCONTINUITY-SEQUENCE` changes), init is reloaded and the
  tracks re-announced; that path isn't covered by the tests.
- The stream list can only be edited when it's empty (icon goes straight to live). To change the camera,
  rebuild with a new `DEFAULT_STREAM_URL` and reinstall (clear app data, or uninstall first), or use
  the adb `add_url` extra.
- Tile enter/leave events are assumed to be delivered by Samsung's tile host. Without them, the tile
  only refreshes when the system asks for it.
- The official Home Assistant Wear OS app (installed on the watch) also has a camera snapshot tile.

## 10. History (what went wrong and why)

All commits are on the branch above; each message explains its change.
1. Only 1 frame decoded: sequence-gap check dropped almost every frame (shared counter). Removed.
2. Frozen picture, slow start: marker bit mid-frame (split on timestamp only), dropped decoder inputs
   (wait instead, resync at key frame), decoder sized from the SPS.
3. Endless retry after the tile was added: abandoned RTSP sessions exhausted the camera. Fixed with
   TEARDOWN, one persistent tile connection, and the tile paused while the live view is open.
4. 18.5 % battery in a day: tile refreshed every 30 s all day with Wi‑Fi forced on. Now limited, plus auto-pause.
5. Away mode: first used HA's MJPEG endpoint, which can't work for this camera type (see §7). The
   real error was also hidden behind a generic message. Replaced with HLS; errors are now shown.
6. Lesson from the user: research the external system's documented behaviour (Home Assistant source,
   Wear OS limits) **before** building, and say up front what can't be tested.

## 11. Next steps

1. Get the user's feedback on the 29 Nov build (new camera ID; first build with the kept signing key,
   so it needed one uninstall). It's still unconfirmed whether the `eufy_home_security` integration
   serves `camera/stream` HLS; if not, the snapshot fallback should show pictures.
2. Always sign with the user's `rtspwatch-signing.keystore` (§5).
3. If away mode fails, read the on-screen error first. If it's slow or choppy, consider LL-HLS
   blocking reload or a lower-resolution camera stream.
4. Optional: move the project into its own repository; set up a persistent, backed-up signing key.
