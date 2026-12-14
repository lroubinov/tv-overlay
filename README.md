# TV Overlay – ads & info on top of any Android TV app

An Android TV app for businesses. It runs on Android **7.0 or newer**: Xiaomi Mi Box, Chromecast with Google TV,
Nvidia Shield, and smart TVs with plain Android such as Neon (Android 7 models).
It shows images, MP4 videos, YouTube and a scrolling ticker **on top of** whatever is playing, such as VLC, STINGTV or YouTube.
The remote keeps controlling the app underneath, and its sound keeps playing (overlay videos are muted by default).

The app UI and the web control panel are available in **Hebrew and English**.

## Features
- **Multiple windows at once.** Each window has its own playlist, position, size, opacity, frame and schedule.
  - Layouts: corner (16:9), side bar, top/bottom banner, full screen, or **free position**.
  - In the panel you **drag windows** on the screen preview and resize them from the corner handle.
- **Playlist content:** images, videos, **YouTube** (a video or a whole playlist) and web pages.
- **Play order:** in order or shuffle.
- **Transitions** between images and pages: fade, slide or none (per window).
- **Schedule:** always on, or on/off (e.g. 30 s every 5 min). Options for when to disappear:
  exactly on time, on time but finish the running video, or after one round of the playlist.
- **Look:**
  - Frame around each window (width and colour).
  - Black, coloured or **transparent background**, so PNG logos keep their transparency.
  - Image fit: contain or cover.
- **Ticker:**
  - Several messages that run continuously as one strip, with a divider sign between them (•, ◆, ★, | or your own), at the top or bottom of the screen.
  - Adjustable bar height, font size, speed, colours and opacity.
  - **Separator line** between the bar and the picture.
  - System fonts, or upload your own TTF/OTF (e.g. Heebo).
  - Hebrew enters from the left, Latin text from the right.
- **Urgent messages from your phone:** a big pop-up above everything, with a chime and optional read-aloud (text-to-speech).
  - Saved one-tap messages.
  - Quick queue-call page at `http://<TV-box-IP>:8080/call`: type a number and a room, then tap *Call number*. Add it to your phone's home screen.
- **Password for the control panel** (and the `/call` page):
  - Only a salted hash is stored on the box.
  - Wrong passwords are slowed down.
  - It can be reset from the TV screen if forgotten.
  - Without a password, anyone on the same Wi-Fi can control the screen, so set one if guests use your network.
- **Backup & restore:** download a settings backup (ZIP) or a full backup including media and fonts.
  Restore it on the same or another box to copy the whole setup. The box keeps its own folder choice and permissions.
  The update token and the password are never included.
- **Storage:** TV box internal storage, a USB drive or SD card, or **any folder you pick** with the built-in folder browser.
- **No PC needed for permissions.** The app uses the box's own ADB (127.0.0.1:5555) to grant itself:
  - display over other apps
  - storage access
  - installing updates
- **Self-update from GitHub Releases.** It checks every 6 hours or on demand, and installs silently through local ADB, or with a confirm prompt.
- Starts on boot, and again right after an update.

> **About "side by side":** Android TV doesn't let one app shrink another (VLC / STINGTV).
> Windows sit on top of the picture and cover part of it.
> **Performance:** a Mi Box handles about 2 video/YouTube windows at once comfortably. Use images for the rest.

## Control panel
From a phone or PC on the same network, open `http://<TV-box-IP>:8080`. The address is shown on the app's TV screen.

## Where files are stored
- Default: `Android/data/com.lior.tvoverlay/files/media` on the box's internal storage. It is removed if the app is uninstalled.
- A plugged-in USB drive appears as an option: `<USB>/Android/data/com.lior.tvoverlay/files/media`.
- **Choose folder…** lets you pick or create any folder, for example `/storage/emulated/0/Ads`, which survives an uninstall.
  This needs the storage permission. The "Grant permission" button turns it on.
- Settings, fonts and the update token are kept in the app's private storage.

---

## Getting the APK
Every push to `main` builds the app in GitHub Actions and publishes `TvOverlay.apk` on the **Releases** page (tag `build-N`).
To build it yourself, open the folder in Android Studio and choose *Build → Build APK(s)*.

## Installing on a Mi Box
1. Copy `TvOverlay.apk` to the box, using the Send Files to TV app, a USB drive, or `adb install`.
2. On the box: **Settings → Device Preferences → About** → click **Build** 7 times. This enables developer options.
3. **Settings → Device Preferences → Developer options** → turn on **USB debugging**.
4. Open TV Overlay → **"Grant permission (no PC)"**.
   When *Allow USB debugging?* appears, tick *Always allow* and press OK.
5. If that fails (on boxes without ADB on port 5555), grant the permission once from a PC:
   ```
   adb connect 192.168.1.50
   adb shell appops set com.lior.tvoverlay SYSTEM_ALERT_WINDOW allow
   ```
6. Open the address shown on screen from your phone, set things up, then start VLC / STINGTV.

## Updating from GitHub
In the panel, open **Update the app from GitHub**:
- **Repository:** `lroubinov/tv-overlay`
- **Token:** needed while the repo is private. Create a *fine-grained* token at GitHub → Settings → Developer settings,
  with access to this repo only and *Contents: Read-only*. The token is stored only on the TV box and never sent back to the panel.
- **Check & update now**, or leave automatic checks on (every 6 hours).

Updates only install over a build signed with the same key.
CI uses a fixed key from the `KEYSTORE_B64` / `KS_PASS` repository secrets. Without them, each build gets a random debug key,
and you would have to uninstall before installing a new build.

## Supported formats
- Images: JPG, PNG (with transparency), WEBP, BMP. GIFs are shown as still images.
- Video: MP4 (H.264 recommended), MKV, WEBM, MOV.
- Links: YouTube videos, shorts and playlists; any web page (shown for the "each image / page" time).

## Code layout
| File | What it does |
|---|---|
| `OverlayService.java` | Foreground service: runs all windows, the ticker and the web server |
| `QuietVideoView.java` | Video player (TextureView + MediaPlayer) that never takes audio focus, on any Android version |
| `ZonePlayer.java` | One window: playlist, order, schedule, frame, video/image/YouTube/web. It never takes audio focus, so VLC keeps playing |
| `TickerPlayer.java` | Ticker: rotating messages, fonts, separator line |
| `AnnouncePlayer.java` | Urgent pop-up messages: chime, text-to-speech |
| `assets/call.html` | Phone page for queue calls and urgent messages |
| `WebServer.java` | Tiny dependency-free HTTP server and API |
| `assets/panel.html` | Control panel (Hebrew / English) |
| `assets/yt.html` | YouTube IFrame player that reports when a video or playlist ends |
| `AdbSelfGrant.java` | Local ADB (dadb): permissions and silent update install |
| `Updater.java` | Checks GitHub Releases, downloads and installs |
| `Auth.java` | Panel password (salted hash) and session tokens |
| `Backup.java` | Backup / restore ZIP |
| `MainActivity.java` | TV status screen |
| `BootReceiver.java` | Starts on boot and after an update |

### API (for automation, e.g. from a NAS)
When a password is set, send the token from `/api/login` as an `X-Token` header (or `?t=`).
```
POST /api/login                        {"password":"…"} → {"token":"…"}
POST /api/password                     {"current":"…","new":"…"}  (empty "new" removes it)
GET  /api/backup[?media=1]             ZIP download
PUT  /api/restore                      upload a backup ZIP
GET  /api/state                        state, settings, file list
POST /api/config                       settings JSON
PUT  /api/upload?name=a.mp4            upload a file (raw body); .ttf/.otf go to fonts
POST /api/delete?name=a.mp4
POST /api/show[?zone=ID]   |  POST /api/hide[?zone=ID]
POST /api/announce                     {"text":"Number 23 – room 2","seconds":15,"sound":true,"speak":false}
POST /api/announce/hide
POST /api/grant                        grant permissions via local ADB
GET  /api/browse?path=…    |  POST /api/mkdir?path=…&name=…
POST /api/update/settings              {"repo":"owner/repo","token":"…","auto":true}
POST /api/update/check[?force=1]
```
