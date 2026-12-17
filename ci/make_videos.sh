#!/usr/bin/env bash
# Generates a few colourful test videos (one MKV with chapters + a soft subtitle track).
set -euo pipefail
OUT=${1:-ci/out}
rm -rf "$OUT"; mkdir -p "$OUT/Nature" "$OUT/Camera" "$OUT/Download"

mk() { # name source seconds dest
  ffmpeg -loglevel error -y -f lavfi -i "$2" -f lavfi -i "sine=frequency=330:sample_rate=44100" \
    -t "$3" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 30 -c:a aac -b:a 64k -shortest "$4"
}

mk a "gradients=size=1280x720:rate=30:speed=0.02" 94  "$OUT/Nature/Forest Walk.mp4"
mk b "gradients=size=1280x720:rate=30:speed=0.04:c0=0x1d976c:c1=0x93f9b9:c2=0x0575e6:c3=0x021b79:nb_colors=4" 136 "$OUT/Nature/Ocean Waves.mp4"
mk c "testsrc2=size=1280x720:rate=30"              48  "$OUT/Camera/VID_20261214_101500.mp4"
mk d "gradients=size=1280x720:rate=30:speed=0.05:c0=0x7b2ff7:c1=0xf107a3:c2=0x00c9ff:c3=0xfc5c7d:nb_colors=4" 71 "$OUT/Camera/VID_20261215_184200.mp4"
mk e "cellauto=size=1280x720:rate=30:rule=110"     83  "$OUT/Download/Short Film.mp4"

cat > "$OUT/subs.srt" <<'SRT'
1
00:00:01,000 --> 00:00:59,000
Liquid glass subtitle preview line

2
00:01:00,000 --> 00:02:00,000
Second subtitle line
SRT

cat > "$OUT/meta.txt" <<'META'
;FFMETADATA1
[CHAPTER]
TIMEBASE=1/1000
START=0
END=30000
title=Opening
[CHAPTER]
TIMEBASE=1/1000
START=30000
END=75000
title=Scene 17
[CHAPTER]
TIMEBASE=1/1000
START=75000
END=120000
title=Credits
META

ffmpeg -loglevel error -y \
  -f lavfi -i "gradients=size=1280x720:rate=30:speed=0.03:c0=0x0f2027:c1=0x2c5364:c2=0x203a43:c3=0x6dd5ed:nb_colors=4" \
  -f lavfi -i "sine=frequency=220:sample_rate=44100" -i "$OUT/subs.srt" -i "$OUT/meta.txt" \
  -t 120 -map 0:v -map 1:a -map 2:s -map_metadata 3 \
  -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 30 -c:a aac -b:a 64k -c:s srt \
  "$OUT/Nature/Chapters Demo.mkv"
rm -f "$OUT/subs.srt" "$OUT/meta.txt"
find "$OUT" -type f | sort
