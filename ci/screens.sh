#!/usr/bin/env bash
# Runs inside the emulator: installs the APK, seeds videos + watch state, takes screenshots.
set -x
PKG=com.example.videoplayer
APK=${1:-apk-dl/app-debug.apk}
VID=ci/out
SHOTS=screenshots
mkdir -p "$SHOTS"

shot() { sleep "${2:-1}"; adb exec-out screencap -p > "$SHOTS/$1.png"; }
sizeof() { adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1; }

adb wait-for-device
adb shell settings put global window_animation_scale 0.0
adb shell settings put global transition_animation_scale 0.0
adb shell settings put global animator_duration_scale 1.0
adb shell settings put secure immersive_mode_confirmations confirmed
adb install -r "$APK"
adb shell pm grant $PKG android.permission.READ_MEDIA_VIDEO
adb shell pm grant $PKG android.permission.READ_EXTERNAL_STORAGE || true

# ---- videos ----
for d in Nature Camera Download; do
  adb shell mkdir -p "/sdcard/Movies/$d"
done
adb push "$VID/Nature/." /sdcard/Movies/Nature/
adb push "$VID/Camera/." /sdcard/Movies/Camera/
adb push "$VID/Download/." /sdcard/Movies/Download/
adb shell content call --uri content://media/ --method scan_volume --arg external_primary || true
sleep 8
adb shell content query --uri content://media/external/video/media --projection _id:_display_name:relative_path | tee "$SHOTS/_media.txt"

idof() { grep -F "_display_name=$1," "$SHOTS/_media.txt" | head -1 | sed 's/.*_id=\([0-9]*\).*/\1/'; }
ID_FOREST=$(idof "Forest Walk.mp4")
ID_OCEAN=$(idof "Ocean Waves.mp4")
ID_CHAP=$(idof "Chapters Demo.mkv")
ID_CAM1=$(idof "VID_20261214_101500.mp4")
BASE="content://media/external/video/media"

# ---- seed watch state (resume bars, last played, played flags) ----
cat > /tmp/player.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <long name="pos:$BASE/$ID_FOREST" value="41000" />
    <long name="dur:$BASE/$ID_FOREST" value="94000" />
    <long name="pos:$BASE/$ID_OCEAN" value="96000" />
    <long name="dur:$BASE/$ID_OCEAN" value="136000" />
    <boolean name="played:$BASE/$ID_FOREST" value="true" />
    <boolean name="played:$BASE/$ID_OCEAN" value="true" />
    <string name="last:id">$BASE/$ID_FOREST</string>
    <string name="last:title">Forest Walk.mp4</string>
</map>
XML
adb shell am force-stop $PKG
adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs && cat > shared_prefs/player.xml'" < /tmp/player.xml

# ---- library ----
adb shell am start -n $PKG/.LibraryActivity --es ci_mode folders
shot 01-library-folders 5
adb shell am force-stop $PKG
adb shell am start -n $PKG/.LibraryActivity --es ci_mode all
shot 02-library-all-videos 5
adb shell am force-stop $PKG
adb shell am start -n $PKG/.LibraryActivity --es ci_bucket Nature
shot 03-library-open-folder 5

# nav blob mid-drag (finger held between tabs)
SZ=$(sizeof); W=${SZ%x*}; H=${SZ#*x}
adb shell am force-stop $PKG
adb shell am start -n $PKG/.LibraryActivity --es ci_mode folders
sleep 5
Y=$((H - H * 9 / 100)); X0=$((W * 15 / 100)); X1=$((W * 36 / 100))
(adb shell input swipe $X0 $Y $X1 $Y 3000 &) ; shot 04-nav-blob-dragging 1.6
sleep 3
adb shell input keyevent KEYCODE_BACK
adb shell am force-stop com.google.android.documentsui
adb shell am force-stop com.android.documentsui

# sheets (portrait)
for sh in sort settings more url subs; do
  adb shell am force-stop $PKG
  adb shell am start -n $PKG/.LibraryActivity --es ci_mode folders --es ci_sheet $sh
  shot "05-sheet-$sh" 5
done

# sheet being dragged down by a finger
adb shell am force-stop $PKG
adb shell am start -n $PKG/.LibraryActivity --es ci_mode folders --es ci_sheet settings
sleep 5
(adb shell input swipe $((W/2)) $((H * 69 / 100)) $((W/2)) $((H * 93 / 100)) 4000 &) ; shot 06-sheet-dragging 2.2
sleep 3

# ---- player ----
play() { # title id extra...
  local t="$1" id="$2"; shift 2
  adb shell am force-stop $PKG
  adb shell am start -n $PKG/.PlayerActivity --esa uris "$BASE/$id" --esa titles "$t" --ei index 0 "$@"
}
play "Forest Walk" "$ID_FOREST"
sleep 14
adb shell input tap $((H / 2)) $((W / 2))
shot 10-player-controls 1.5
play "Chapters Demo" "$ID_CHAP" --es ci_sheet speed
shot 11-player-speed-sheet 24
play "Chapters Demo" "$ID_CHAP" --es ci_sheet style
shot 12-player-subtitle-style 24
play "Chapters Demo" "$ID_CHAP" --es ci_sheet subs
shot 13-player-tracks 24
play "Chapters Demo" "$ID_CHAP" --es ci_sheet chapters
shot 14-player-chapters 24

adb logcat -d -s LiquidGlass:V AndroidRuntime:E '*:S' > "$SHOTS/_logcat.txt" || true
adb logcat -d | grep -i "FATAL\|videoplayer" | tail -60 >> "$SHOTS/_logcat.txt" || true
adb exec-out screencap -p > "$SHOTS/99-last.png"
ls -la "$SHOTS"
