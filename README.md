# Video Player (base)

Minimal Android video player. Pick a video from the device with the "Open"
button (or open one from a file manager) and play it with the standard
play/pause/seek controls. No third-party dependencies, so no extra permissions.

- minSdk 24, targetSdk 34, plain Java, `VideoView` + `MediaController`

## Get the APK

**Option A: GitHub (no local setup)**
1. Create a new GitHub repo and upload the contents of this folder (keep the `.github` folder).
2. Open the repo's **Actions** tab, choose **Build APK**, and click **Run workflow**
   (it also runs on every push to `main`).
3. When it finishes, download `video-player-debug-apk` from the run's Artifacts,
   unzip it, and install `app-debug.apk` on your phone (allow installs from unknown sources).

**Option B: Android Studio**
Open this folder, wait for the Gradle sync, then Build > Build APK(s).
The file is at `app/build/outputs/apk/debug/app-debug.apk`.
