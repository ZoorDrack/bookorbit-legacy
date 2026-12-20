#!/usr/bin/env bash
# Run only on an ephemeral GitHub-hosted Linux runner.
set -euo pipefail
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
fixture="$(mktemp -d)"
assets=app/src/androidTest/assets
mkdir -p "$assets"
cp tests/test-notes.fb2 tests/test-layout.fb2 "$assets/"
openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj '/CN=Legacy CI root' \
  -keyout "$fixture/ca.key" -out "$assets/probe-ca.pem" 2>/dev/null
openssl req -new -newkey rsa:2048 -nodes -subj '/CN=reader.example.org' \
  -keyout "$fixture/server.key" -out "$fixture/request.csr" 2>/dev/null
printf 'subjectAltName=IP:10.0.2.2,DNS:reader.example.org\nextendedKeyUsage=serverAuth\n' > "$fixture/ext"
openssl x509 -req -in "$fixture/request.csr" -CA "$assets/probe-ca.pem" -CAkey "$fixture/ca.key" \
  -CAcreateserial -days 1 -extfile "$fixture/ext" -out "$fixture/server.pem"
python3 tests/kitkat_tls.py "$fixture/server.pem" "$fixture/server.key" &
server_pid=$!
python3 tests/demo_conflict.py
python3 tests/mock_server.py --port 18097 --sync --listening --shelves --expire-login &
mock_pid=$!
trap 'kill "$mock_pid" "$server_pid" || true; adb emu kill || true' EXIT
sdkmanager --include_obsolete 'emulator' 'platform-tools' 'system-images;android-19;default;x86'
export ANDROID_AVD_HOME="$fixture/avd"
mkdir -p "$ANDROID_AVD_HOME"
avdmanager create avd --force --name Legacy19 --device "Nexus 5" --path "$ANDROID_AVD_HOME/Legacy19.avd" --package 'system-images;android-19;default;x86'
if [[ ! -e "$ANDROID_AVD_HOME/Legacy19.ini" ]]; then
  printf 'avd.ini.encoding=UTF-8\npath=%s/Legacy19.avd\ntarget=android-19\n' "$ANDROID_AVD_HOME" > "$ANDROID_AVD_HOME/Legacy19.ini"
fi
test -s "$ANDROID_AVD_HOME/Legacy19.avd/config.ini"
sed -i '/^hw.keyboard[[:space:]]*=/d' "$ANDROID_AVD_HOME/Legacy19.avd/config.ini"
echo 'hw.keyboard=no' >> "$ANDROID_AVD_HOME/Legacy19.avd/config.ini"
emulator -list-avds
sudo setfacl -m "u:$(id -un):rw" /dev/kvm
adb start-server
emulator -avd Legacy19 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect \
  -accel on -memory 1024 > "$fixture/emulator.log" 2>&1 &
emu=$!
gradle --no-daemon :app:assembleDebugAndroidTest
for count in {1..100}; do
  if ! kill -0 "$emu" 2>/dev/null; then tail -80 "$fixture/emulator.log"; exit 1; fi
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
  sleep 2
done
adb shell getprop ro.build.version.release
# First install a disposable lower-version package with the pinned identity.
# Only an in-place update is allowed after this point.
if [[ -n "${LEGACY_DEBUG_STORE:-}" ]]; then
  tools="$ANDROID_HOME/build-tools/35.0.0"
  cat > "$fixture/AndroidManifest.xml" <<'MANIFEST'
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="org.bookorbitlegacy" android:versionCode="1">
    <uses-sdk android:minSdkVersion="19" android:targetSdkVersion="34" />
    <application android:hasCode="false" android:debuggable="true" />
</manifest>
MANIFEST
  "$tools/aapt" package -f -M "$fixture/AndroidManifest.xml" -I "$ANDROID_HOME/platforms/android-35/android.jar" -F "$fixture/base.apk"
  "$tools/apksigner" sign --ks "$LEGACY_DEBUG_STORE" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android "$fixture/base.apk"
  adb install "$fixture/base.apk" | tee "$fixture/install"
  grep -q Success "$fixture/install"
fi
adb install -r app/build/outputs/apk/debug/app-debug.apk | tee "$fixture/update"
grep -q Success "$fixture/update"
if [[ -n "${LEGACY_DEBUG_STORE:-}" ]]; then echo PINNED_UPDATE_OK; fi
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# A slow build can outlast the AVD display timeout before the first reader opens.
# Keep only this disposable emulator awake for focus and session lifecycle tests.
adb shell svc power stayon true
adb shell input keyevent 82
timeout 140 adb shell am instrument -w org.bookorbitlegacy.test/org.bookorbitlegacy.KitKatProbe | tee "$fixture/report"
grep -q KITKAT_TLS_OK "$fixture/report" || { adb logcat -d -s AndroidRuntime:E; exit 1; }
grep -q LISTENING_OK "$fixture/report"

# Separate processes are essential here: restarting the Activity leaves Api.live intact.
for phase in native restore logout signedOut cookie restore logout signedOut legacy restore logout signedOut retry restore logout signedOut; do
  adb shell am force-stop org.bookorbitlegacy
  timeout 40 adb shell am instrument -w -e cold "$phase" org.bookorbitlegacy.test/org.bookorbitlegacy.KitKatProbe | tee "$fixture/cold"
  grep -q "COLD_SESSION_OK $phase" "$fixture/cold" || { adb logcat -d -s AndroidRuntime:E; exit 1; }
done

# Only synthetic data and the empty login form on the disposable emulator are captured.
mkdir -p app/build/reports/reader
preview=app/build/reports/reader/layout-sample.jpg
sed -n 's/^FB2_PREVIEW //p' "$fixture/report" | tr -d '\r\n' | base64 -d > "$preview"
file "$preview" | grep -q JPEG
for key in LOGIN TABLET PROSE INDICATORS SHELVES CATALOG LOCAL HOME DARK STATS; do
  preview="app/build/reports/reader/$key.jpg"
  sed -n "s/^${key}_PREVIEW //p" "$fixture/report" | tr -d '\r\n' | base64 -d > "$preview"
  file "$preview" | grep -q JPEG
done
