#!/usr/bin/env bash
# End-to-end tests of the app's network/media code on the JVM (no watch needed):
#   - RtspClient against a GStreamer test camera: H.264, H.265, AAC (two packings), G.711, Digest/Basic login
#   - HaLiveStream against a fake Home Assistant: login, camera/stream, LL-HLS fMP4 parts, pacing
# Decoding is checked with ffmpeg. Needs tools/setup-build-env.sh. Usage: test/run-tests.sh
set -uo pipefail
cd "$(dirname "$0")"
SRC=../app/src/main/java/com/omerbitas/rtspwatch
OUT=out
rm -rf "$OUT" && mkdir -p "$OUT/classes"
PIDS=()
cleanup() { for p in "${PIDS[@]}"; do kill "$p" 2>/dev/null; done; }
trap cleanup EXIT
FAILS=0
pass() { echo "PASS  $1"; }
fail() { echo "FAIL  $1 ($2)"; FAILS=$((FAILS + 1)); }

# Python interpreters: one with GStreamer bindings, one with aiohttp.
pick() { for py in python3.12 python3.13 python3.11 /usr/bin/python3 python3; do
    command -v "$py" >/dev/null && "$py" -c "$1" 2>/dev/null && { echo "$py"; return; }; done; }
PY_GST=$(pick "import gi; gi.require_version('GstRtspServer', '1.0')")
PY_WEB=$(pick "import aiohttp")
[ -n "$PY_GST" ] && [ -n "$PY_WEB" ] || { echo "Missing GStreamer or aiohttp Python packages: run tools/setup-build-env.sh"; exit 1; }

# Compile the app classes that run on a plain JVM, with stand-ins for two Android classes.
JSON=/usr/share/java/com.android.json.jar   # Android's own org.json (Ubuntu package libandroid-json-java)
[ -f "$JSON" ] || { echo "Missing $JSON: run tools/setup-build-env.sh"; exit 1; }
javac -nowarn -encoding UTF-8 -cp "$JSON" -d "$OUT/classes" stubs/android/net/Uri.java stubs/android/util/Base64.java \
    $SRC/RtspClient.java $SRC/AacConfig.java $SRC/Fmp4.java $SRC/HaLiveStream.java RtspHarness.java HaLiveHarness.java \
    2>&1 | grep -v -e "^Note:" -e JAVA_TOOL -e _JAVA_OPTIONS
CP="$OUT/classes:$JSON"
run() { java -cp "$CP" "$@" 2>&1 | grep -v -e JAVA_TOOL -e _JAVA_OPTIONS; }
errors() { ffmpeg -v error "$@" -f null - 2>&1 | wc -l; }
tone() { ffmpeg -v error -y "$@" "$OUT/tone.wav" && "$PY_WEB" check_tone.py "$OUT/tone.wav"; }

# ---- Direct RTSP ---------------------------------------------------------------------------
"$PY_GST" rtsp_server.py 8554 > "$OUT/rtsp-open.log" 2>&1 & PIDS+=($!)
"$PY_GST" rtsp_server.py 8555 digest > "$OUT/rtsp-digest.log" 2>&1 & PIDS+=($!)
"$PY_GST" rtsp_server.py 8556 basic > "$OUT/rtsp-basic.log" 2>&1 & PIDS+=($!)
sleep 4

video_ok() { # name, harness output, out prefix, codec
    local frames; frames=$(sed -n 's/.*DONE video=\([0-9]*\).*/\1/p' <<< "$2")
    if [ "${frames:-0}" -ge 40 ] && [ "$(errors -f "$4" -i "$3.video")" -eq 0 ]; then pass "$1 ($frames frames)"
    else fail "$1" "$(tail -1 <<< "$2")"; fi
}
for case in h264:h264 h265:hevc; do
    path=${case%%:*}; codec=${case#*:}
    o=$(run RtspHarness rtsp://127.0.0.1:8554/$path "$OUT/$path" 4000); video_ok "RTSP $path video" "$o" "$OUT/$path" "$codec"
done
for path in av_gen av_latm av_pcmu; do
    o=$(run RtspHarness rtsp://127.0.0.1:8554/$path "$OUT/$path" 5000)
    if [ $path = av_pcmu ]; then t=$(tone -f mulaw -ar 8000 -ac 1 -i "$OUT/$path.audio"); else t=$(tone -f aac -i "$OUT/$path.audio"); fi
    freq=${t#* }
    if [ "${freq:-0}" -ge 430 ] && [ "${freq:-0}" -le 450 ]; then pass "RTSP $path audio (440 Hz tone, measured $freq)"
    else fail "RTSP $path audio" "measured '${t}' / $(tail -1 <<< "$o")"; fi
done
o=$(run RtspHarness 'rtsp://admin:p%40ss%20word@127.0.0.1:8555/h264' "$OUT/digest" 4000); video_ok "RTSP Digest login" "$o" "$OUT/digest" h264
o=$(run RtspHarness 'rtsp://admin:p%40ss%20word@127.0.0.1:8556/h264' "$OUT/basic" 4000); video_ok "RTSP Basic login" "$o" "$OUT/basic" h264
o=$(run RtspHarness rtsp://127.0.0.1:8555/h264 "$OUT/nologin" 3000)
grep -q "needs a login" <<< "$o" && pass "RTSP missing login reported" || fail "RTSP missing login" "$o"
o=$(run RtspHarness 'rtsp://admin:wrong@127.0.0.1:8555/h264' "$OUT/badlogin" 3000)
grep -q "Authentication failed" <<< "$o" && pass "RTSP wrong password reported" || fail "RTSP wrong password" "$o"

# ---- Away from home: Home Assistant live stream ---------------------------------------------
ffmpeg -v error -y -f lavfi -i testsrc=size=640x360:rate=15 -f lavfi -i sine=frequency=440:sample_rate=16000 -t 60 \
    -c:v libx264 -profile:v high -g 30 -keyint_min 30 -sc_threshold 0 -pix_fmt yuv420p -c:a aac -ac 1 -ar 16000 \
    -movflags empty_moov+default_base_moof+frag_custom+negative_cts_offsets -frag_duration 1000000 -f mp4 "$OUT/ha-source.mp4"
"$PY_WEB" fake_ha.py "$OUT/ha-source.mp4" 8124 > "$OUT/fake-ha.log" 2>&1 & PIDS+=($!)
sleep 3
o=$(run HaLiveHarness http://127.0.0.1:8124 goodtoken camera.192_168_1_175 12000 "$OUT/ha")
fps=$(sed -n 's/.*fps=\([0-9]*\).*/\1/p' <<< "$o"); gap=$(sed -n 's/.*maxgap=\([0-9]*\).*/\1/p' <<< "$o")
if [ "${fps:-0}" -ge 14 ] && [ "${fps:-0}" -le 16 ] && [ "${gap:-9999}" -le 300 ] && [ "$(errors -i "$OUT/ha.video")" -eq 0 ]; then
    pass "HA live video (${fps} fps, max gap ${gap} ms, decodes cleanly)"; else fail "HA live video" "$(tail -1 <<< "$o")"; fi
t=$(tone -f aac -i "$OUT/ha.audio"); freq=${t#* }
[ "${freq:-0}" -ge 430 ] && [ "${freq:-0}" -le 450 ] && pass "HA live audio (measured $freq Hz)" || fail "HA live audio" "measured '$t'"
o=$(run HaLiveHarness http://127.0.0.1:8124 badtoken camera.192_168_1_175 4000 "$OUT/ha-badtoken")
grep -q "rejected the access token" <<< "$o" && pass "HA bad token reported" || fail "HA bad token" "$o"
o=$(run HaLiveHarness http://127.0.0.1:8124 goodtoken camera.nope 4000 "$OUT/ha-badcam")
grep -q "Camera not found" <<< "$o" && pass "HA wrong camera reported" || fail "HA wrong camera" "$o"

echo
[ "$FAILS" -eq 0 ] && echo "All tests passed." || echo "$FAILS test(s) failed."
exit "$FAILS"
