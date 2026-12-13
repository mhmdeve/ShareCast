# 🪞 ShareCast

An Android app to **share files over Wi-Fi**, **stream videos**, and
**mirror & control another phone's screen** — no internet, no cables, no
accounts. One app does both jobs: any phone can **create a server** or
**join a server**.

## Features

### Create Server
- Pick any folder on the phone to share (Storage Access Framework — no broad storage permission)
- **Optional password** — leave it off for open sharing, turn it on to protect the server
- Custom server name and port (default `8080`)
- Shows the address (`http://192.168.x.x:8080`) plus a **QR code**, copy/share buttons
- Runs as a foreground service, so sharing keeps working with the screen off
- Advertised on the local network (mDNS), so other phones find it automatically
- The address also works in **any browser** — browse, play and download from a laptop too

### Join Server
- **Nearby servers are discovered automatically** (🔒 marks password-protected ones)
- Or type the address manually (`192.168.1.5:8080`)
- Browse folders, filter the current folder, see file sizes
- **Download any file** (videos included) into `Downloads/ShareCast`

### Video player (streams, no need to download first)
- Play / pause, seek bar you can **slide**, ⏪ / ⏩ 10-second buttons
- **Double-tap left/right** to go back / forward 10s (keep tapping: 20s, 30s…)
- Double-tap centre for play/pause
- **Swipe left/right** to slide-seek, release to jump
- Single tap shows/hides controls (fullscreen)
- Playback speed 0.5x – 2x, download button, **resume where you left off**

Streaming uses HTTP Range requests, so seeking in a large video is instant.

### Screen mirroring & remote control 🪞
- Host: **Create Server → Start screen sharing** (Android asks for consent
  every time), optionally turn on **Allow remote control** and enable the
  **ShareCast control** accessibility permission
- Client: tap **🪞** while browsing — see the host's screen live, tap /
  long-press / swipe to control it, plus Back / Home / Recents buttons
- Also works in the browser UI (Mirror screen button, click to tap)
- Control is off by default and needs *both* the host's switch and the
  accessibility permission; the server password (when set) also applies

## How to test
1. Install the APK (from the GitHub Actions artifact) on two phones.
2. Connect both to the **same Wi-Fi** (or turn on one phone's hotspot and join it).
3. Phone A: **Create Server** → choose a folder with some videos → optionally set a
   password → **Start Server**.
4. Phone B: **Join Server** → tap the discovered server (or type the address shown on A)
   → enter the password if asked → tap a video to play, or ⬇ to download.

> Same phone test: start the server, then open the shown address in the phone's browser,
> or use Join Server with `127.0.0.1:8080`.

## Build

CI builds a debug APK on every push to `main` and uploads it as the
**`sharecast-debug-apk`** and **`sharecast-release-apk`** artifacts (Actions tab → latest run → Artifacts). The release build is minified and signed with the debug key for testing; use a real keystore for Play Store distribution.

Locally you need JDK 17, the Android SDK (platform 35) and Gradle 8.9:

```bash
gradle assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

(The repo intentionally has no Gradle wrapper jar; CI installs Gradle 8.9.)

## Protocol

| Route | Description |
|---|---|
| `GET /` | Browser UI |
| `GET /api/info` | `{"name": "...", "passwordRequired": bool}` |
| `GET /api/list?path=<rel>` | JSON folder listing |
| `GET /api/file?path=<rel>[&download=1]` | File bytes, `Range` supported |
| `GET /api/screen` | MJPEG stream of the host screen (when sharing) |
| `POST /api/control` | Remote control: `tap` / `longpress` / `swipe` / `back` / `home` / `recents` |

Password is sent in the `X-FileShare-Password` header (or `?pw=` for browser links).

## Security note

This is plain HTTP on your local network — perfect for home Wi-Fi and hotspots,
but **don't port-forward it to the internet**. The password stops casual access
from others on the same network; it is not encryption.

## License

Copyright 2026 Muhammad Hamza Mushtaq

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
