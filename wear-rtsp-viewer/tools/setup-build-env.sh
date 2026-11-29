#!/usr/bin/env bash
# Installs everything build.sh and test/run-tests.sh need on Debian/Ubuntu, without the Android SDK
# or Gradle (Google's download servers were not reachable where this project was built).
#   sudo tools/setup-build-env.sh            # then: export ANDROID_JAR=$HOME/android-sdk/platforms/android-34/android.jar
set -euo pipefail

apt-get update -qq
# Build: Android packaging tools from Debian, plus a JDK (17+).
DEBIAN_FRONTEND=noninteractive apt-get install -y -qq \
    aapt apksigner dalvik-exchange zipalign zip openjdk-21-jdk-headless >/dev/null
# Tests: ffmpeg (test media + decode checks), GStreamer RTSP server (test camera), aiohttp (fake Home Assistant),
# Android's org.json (HaLiveStream uses it; on the watch it is part of the platform).
DEBIAN_FRONTEND=noninteractive apt-get install -y -qq \
    ffmpeg gstreamer1.0-rtsp gir1.2-gst-rtsp-server-1.0 python3-gi python3-gst-1.0 \
    gstreamer1.0-plugins-good gstreamer1.0-plugins-bad gstreamer1.0-plugins-ugly gstreamer1.0-libav \
    python3-aiohttp libandroid-json-java >/dev/null

# API 34 android.jar (the only part of the SDK the build needs), from the Sable android-platforms mirror.
JAR_DIR="${SUDO_USER:+$(getent passwd "$SUDO_USER" | cut -d: -f6)}"
JAR_DIR="${JAR_DIR:-$HOME}/android-sdk/platforms/android-34"
mkdir -p "$JAR_DIR"
if [ ! -s "$JAR_DIR/android.jar" ]; then
    curl -sSfL -o "$JAR_DIR/android.jar" \
        https://raw.githubusercontent.com/Sable/android-platforms/master/android-34/android.jar
fi
echo "Done. export ANDROID_JAR=$JAR_DIR/android.jar"
