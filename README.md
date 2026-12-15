# Vdplay

Android video player (Media3 / ExoPlayer). Every push to `main` builds an APK
with GitHub Actions and commits it to `apk/VideoPlayer-debug.apk`.

## Features

**Library**
- Browse by folder or all videos, thumbnails, resume progress bars
- Search, sort (newest, name, size, duration)
- Open files from the file picker, play network links (http/https, HLS, DASH)
- Opens videos from other apps (file managers, browsers)

**Player**
- Title bar, back button, HW/SW decoder switch
- Playlist, audio track picker, subtitle picker (plus load .srt/.vtt/.ass files)
- Previous / play-pause / next
- Seek bar with chapter gaps and a chapter menu (reads MKV chapters)
- Playback speed, screen rotation lock, control lock
- Aspect modes (fit, crop, stretch), picture-in-picture
- Audio-only mode, repeat (off/all/one), shuffle
- Gestures: swipe left side for brightness, right side for volume, swipe sideways to seek,
  double-tap sides for 10s skip, double-tap centre to pause, long-press for 2x speed,
  pinch to zoom
- Remembers where you stopped in each video

## Not yet included
- FFmpeg software audio decoder (AC3/E-AC3/DTS audio may be silent on some phones)
- Background playback service with a notification
