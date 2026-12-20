# Mirror

Mirror is a client-side Fabric mod for Minecraft: Java Edition 26.2. It shows a live, view-only copy of one window
from your desktop (a browser playing a video, a guide, a chat) on the game's HUD, so you can follow it while you play
without alt-tabbing. You type `/mirror`, pick the window, drag the mirror where you want it, size it by a corner and
set its opacity. Window capture works on Windows only.

## Requirements

- Windows 11. Window capture works on Windows only; Windows 10 is not supported (it may work).
- Minecraft: Java Edition 26.2. The mod accepts 26.2 and its hotfixes only (`>=26.2 <26.3`).
- Fabric Loader 0.20.1 or newer, installed with the Fabric installer.
- Fabric API for 26.2 (for example 0.161.2+26.2).
- Java 25. The official Minecraft Launcher provides it for 26.2. With another launcher, make sure it runs the game on
  Java 25 or newer.

## Install

1. Get the Fabric installer from https://fabricmc.net/use/installer/ and run it. On the **Client** tab pick Minecraft
   Version **26.2** and Loader Version **0.20.1**, leave **Create Profile** ticked, and press **Install**.
2. Download Fabric API for 26.2, for example `fabric-api-0.161.2+26.2.jar`, from
   https://modrinth.com/mod/fabric-api/versions or https://github.com/FabricMC/fabric-api/releases.
3. Download `mirror-0.1.0.jar` from this repository's
   [Releases](https://github.com/hocuspocus800/mirror-mod/releases) page.
4. Press Win+R, enter `%APPDATA%\.minecraft` and press Enter. Open the `mods` folder there (create it if it is
   missing) and put both jars in it.
5. In the Minecraft Launcher, choose the **fabric-loader-26.2** installation and press **Play**.

If your launcher installation has its own game directory, use the `mods` folder there. The other files this README
mentions (`config\mirror.json`, `logs\latest.log`, `mirror-selftest.txt`) are then in that game directory too, not
in `%APPDATA%\.minecraft`.

## Use

Join a world (singleplayer or any server), open chat and type `/mirror`. The settings screen opens. The game keeps
running behind it (it is not a pause screen) and the world is not dimmed, so you see the mirror as it will look in game.

**The panel** on the right:

- Header: **Mirror**, the toggle, and the close button. The toggle shows or hides the mirror. While it is off nothing
  is captured; the picked window is remembered.
- **WINDOW**: one row per open window, with the window title and the app name. Click a row and mirroring starts at once.
  The list has the windows Alt+Tab would show, in the order Windows reports them. The game's own window is never
  listed (the Minecraft Launcher can be, as `Minecraft`). It fills when the screen opens; the refresh button next to
  the label lists them again. With more than five windows, scroll with the mouse wheel.
- The status line under the list (see [Status line](#status-line)).
- **OPACITY**: 10 % to 100 % (starts at 100 %), applied while you drag the slider.
- **SIZE**: the mirror's size in pixels. **Reset position and size** puts the mirror back at its default place: top
  left, 24 px from the edges, one third of the screen wide.
- Drag the panel by its header to get it out of the way. It is back in its usual place the next time you open the
  screen. Where the panel and the mirror overlap, the panel is on top and takes the clicks.

**Moving and resizing** (only while the settings screen is open; the footer reads "Drag to move. Drag a corner to
resize."):

- Drag inside the mirror to move it.
- Drag a corner handle to resize. The opposite corner stays put and the aspect ratio is locked to the window's, so the
  picture is never stretched or cropped. A badge shows the size while you drag.
- Snapping: the mirror's edges and centre snap to the screen's centre lines and to lines 24 px in from each screen edge
  when they come within 8 px. A guide line shows while it is snapped. Hold **Shift** to place it freely.
- The mirror always stays fully on screen and is at least 160 px wide. Until you pick a window the frame is 16:9.

**Closing**: **Esc** or the close button. Clicking empty space does nothing. Settings are saved when the screen closes,
when you flip the toggle, and when you quit the game.

**In game**: with the settings closed, the mirror is drawn on the HUD at its saved place and opacity, with no outline
or handles. Chat is drawn on top of it, so chat stays readable. **F1** hides it along with the rest of the HUD. The
mirror only exists in a world: at the title screen capture stops, and it starts again when you join a world.

Pixel values here are for a 1080p game window. The Mirror UI ignores the GUI Scale setting: it is drawn at the game
window's own resolution and grows with the window's height (a 2160 px tall window shows everything twice as large as
a 1080 px one), so it stays sharp.

**`/mirror selftest`** checks in 5 to 20 seconds whether Mirror works on this PC. It prints one PASS, FAIL or SKIP line
per step in chat and writes the full report to `mirror-selftest.txt` in the game folder
(`%APPDATA%\.minecraft\mirror-selftest.txt`). For the capture and cleanup steps it briefly opens a small window of
its own titled "Mirror self-test …" (twice on a scaled display) and captures only that window. Your own mirror pauses
during those two steps (the toggle stays on) and starts again by itself afterwards.

### Status line

| Status | Meaning |
|---|---|
| `Live` `1920 × 1080 · 30 fps` | Mirroring. The window's size in pixels and the measured capture rate. |
| `Paused` `window is minimized` | The window is minimized, or hidden (closed to the tray). The last picture stays. Resumes by itself. |
| `Paused` `capture failed` | Windows did not hand over a picture, for example because the app is not responding. The last picture stays; Mirror keeps retrying. |
| `Window closed` | The window went away. The mirror disappears in game, its row is removed, and the frame shows "Window closed". Pick another window. |
| `Not mirroring` | No window is picked, or the toggle is off. Also shown for the few seconds `/mirror selftest` pauses your mirror. |
| `Not available` | Window capture cannot work on this system. The list shows "Not available on this system". |

## Settings file

`config\mirror.json` in the game folder (`%APPDATA%\.minecraft\config\mirror.json`). The game reads it when it starts
and writes it when the settings screen closes, when the toggle changes and when the game quits. **Edit it only while the
game is closed**, or the game overwrites your change. A broken file or a bad value does not stop the game: Mirror uses
the default (or the nearest allowed value) and logs one warning. A file that is not valid JSON is first copied to
`config\mirror.json.bad`, so your edit is not lost when the game saves over it.

```json
{
  "enabled": true,
  "opacity": 100,
  "mirror": { "x": 0.0125, "y": 0.0222, "width": 0.3333 },
  "selectedApp": "Google Chrome",
  "selectedTitle": "Some video - YouTube - Google Chrome",
  "showTestPattern": false,
  "captureFps": 30
}
```

| Field | Values | What it does |
|---|---|---|
| `enabled` | `true` / `false`, default `true` | The header toggle. Off: nothing is shown or captured. |
| `opacity` | 10 to 100, default 100 | Opacity in percent. |
| `mirror` | `x`, `y`, `width`, each 0 to 1 | Left edge, top edge and width of the mirror as fractions of the game window's width (`x`, `width`) and height (`y`), so the place survives a window resize. The height follows the mirrored window's shape. Leave the whole key out for the default place. |
| `selectedApp`, `selectedTitle` | text; both or neither | App name and full title of the mirrored window. When you join your first world after starting the game, Mirror picks that window again if a window with exactly this app name and title is open at that moment; otherwise it starts at `Not mirroring`. |
| `showTestPattern` | `true` / `false` | `true` lists `Test pattern` (app `Mirror`) first in the window list: a built-in 1920 × 1080 picture at 30 fps with four coloured quadrants, a counter that changes every frame, and small text. Use it to tell a drawing problem from a capture problem: if the test pattern looks right and your window does not, the capture is at fault; if the test pattern looks wrong too, the drawing is. The game writes `false` here on first start (it is `true` only in a development setup). |
| `captureFps` | 1 to 60, default 30 | The most frames per second captured from the window. Fewer frames cost less. |

## Limits

- **Windows only.** On other systems the list shows "Not available on this system" with "Window capture works on
  Windows only." (With `showTestPattern` on, the list shows only `Test pattern` there.)
- **View-only.** Clicks and keys never reach the mirrored window. To use the window, switch to it.
- **One mirror**, of one window. **No audio**: Mirror does not touch sound; the app plays its own sound as usual.
- **Minimized windows pause**, and so do windows hidden to the tray (apps that "close to tray", such as Discord). The
  status reads `Paused`, the last picture stays.
- **How capture works.** Mirror copies the window with Windows' `PrintWindow` on a thread of its own, at up to
  `captureFps` frames per second (30 by default, at most 60), also while the game covers the window. The cost of each
  frame grows with the window's size, so a very large window may be captured at fewer frames per second than set. A
  smaller window is captured faster.
- **Chromium browsers freeze when fully covered.** Chrome, Edge and other Chromium-based browsers, and possibly
  Electron apps such as Discord, stop drawing while their window is completely covered. With the game maximized over
  the browser on the same monitor, the mirror then freezes. Mirror does not modify or inject anything into other apps
  to get around this. Workarounds:
  - leave part of the browser window uncovered;
  - put the browser on a second monitor;
  - start the browser with `--disable-features=CalculateNativeWinOcclusion`. Quit it completely first (every window,
    and its tray icon if it keeps running in the background), then press Win+R and run
    `chrome --disable-features=CalculateNativeWinOcclusion` (for Edge: `msedge --disable-features=CalculateNativeWinOcclusion`).
- **Store (UWP) apps** such as Settings or Calculator show `Application Frame Host` as their app name.
- **Display scaling.** Sizes are physical pixels, so 125 % and 150 % scaling are handled. An app that is not DPI-aware
  is mirrored at the size it draws itself (smaller than on screen, where Windows stretches it), and the status line
  shows that size.
- **What is listed**: windows Alt+Tab would show. Tool windows, dialogs and other windows owned by another window,
  hidden or untitled windows, the desktop, the game's own window and windows on another virtual desktop are not
  listed.
- **Game frame rate.** The mirror at its default size costs little. A large mirror of a large window uploads the full
  picture to the graphics card every captured frame, which costs more; lower `captureFps` if the game slows down.

## Privacy

- **What is captured**: only the window you picked, only while the toggle is on and a world is open.
  `/mirror selftest` lists your windows to find its own test window and captures only that one.
- **Frames stay in memory** in the game. They are never written to disk and never sent anywhere. The mod has no network
  code and no server side: it needs nothing from the server and sends nothing to it, so it works on any server,
  vanilla included.
- Frames are not kept in the game's texture manager, so F3+S (Dump Dynamic Textures) cannot save them.
- **Documented Windows APIs only** (window listing, `PrintWindow`, GDI, DWM). No input injection, no reading other
  processes' memory, nothing injected into other apps.
- **Logs**: window titles are logged only at DEBUG level, so `logs\latest.log` has none. App names do appear there,
  for example "Mirror: mirroring the saved window of Discord again", and in the self-test's lines. The path of the
  self-test report is logged with your home folder as `~`; the game's own lines still contain folder paths.
- **`config\mirror.json`** stores the mirrored window's app name and title, to pick it again at the next start. To clear
  them, delete `selectedApp` and `selectedTitle` while the game is closed.
- **`mirror-selftest.txt`** holds app names, window sizes and timings. No window titles except the test window's, no
  pixels, and your home folder is written as `~`.
- Anything that records the game window records the mirror too: Minecraft screenshots (F2), streaming, screen sharing.
  Hide it first with F1 or the toggle.

## Troubleshooting

| Problem | What to do |
|---|---|
| `/mirror` is an unknown command, or the game does not start | Check that you started the **fabric-loader-26.2** installation, that the Fabric API jar is in `mods`, and that the game is 26.2. The launcher's error or `logs\latest.log` names the missing piece. |
| The list says "Not available on this system" on Windows | The Windows layer failed to load (the line under it, "Window capture works on Windows only.", is the same text other systems show). `logs\latest.log` has a line containing `Mirror: window capture not available`. Run `/mirror selftest` and open an issue at https://github.com/hocuspocus800/mirror-mod/issues with `mirror-selftest.txt` and `logs\latest.log` attached. Both are public once posted: first remove your Windows user name from folder paths and any app names you do not want to share. |
| "No windows found", or a window is missing | Open the app (bring it back from the tray if needed), then press refresh. Only windows Alt+Tab shows on this virtual desktop are listed. |
| The settings screen closes right after it opens | Drawing the UI failed on this Java runtime. `logs\latest.log` has a line containing `Mirror: the settings screen cannot be drawn on this system`. Run `/mirror selftest`; its `2 UI drawing` line says why. Open an issue with the report, as in the row above. |
| The picture is frozen but the status says `Live` | Most likely a Chromium browser that is completely covered. See the workarounds under [Limits](#limits). |
| Only a video inside the window is black | The video is probably copy-protected; Windows leaves protected video out of captures. |
| The picture looks wrong (colours, upside down, cut off, blurry) | Turn on the test pattern (`showTestPattern` in [Settings file](#settings-file)) with the game closed, pick `Test pattern` and compare it with your window. |
| `Paused` `capture failed` does not go away | The app may not be responding. Pick the window again, or restart the app. |
| After a restart it says `Not mirroring` | The window was not open when you joined your first world, or its title changed since it was saved (browsers change the title with the tab). Pick it again. |
| The game's FPS drops with the mirror on | Lower `captureFps` (for example to 15) with the game closed. Make the mirrored window smaller: capture cost follows the window's size, not the mirror's. A mirror shown at half the window's width or less is shrunk before it is uploaded, which costs the game less. |

## Building from source

You need a JDK 25 (for example Eclipse Temurin 25). The Gradle wrapper is included. Gradle runs on a JDK 25 installed
on your computer and finds it by itself (`gradle/gradle-daemon-jvm.properties`); if it does not, set `JAVA_HOME` to
the JDK 25.

```sh
./gradlew build               # compile, run the unit tests, write build/libs/mirror-0.1.0.jar
./gradlew test                # unit tests only (plain JUnit 5, no game)
./gradlew runClient           # start a development client
./gradlew runClientGameTest   # automated client game tests (opens a game window)
./gradlew prodClientGameTest  # the same game tests in a production-like client, with the jar in a mods folder
./gradlew windowsTest         # Windows only: real window capture tests (what the CI job runs)
```

On Windows use `gradlew.bat` instead of `./gradlew`. Running the game tests accepts the Minecraft EULA
(https://aka.ms/MinecraftEULA) for their test client (`eula = true` in `build.gradle`); run them only if you agree to
it. The Windows CI job is `.github/workflows/windows-capture.yml`.

## Credits and licenses

- Mirror's code is under CC0-1.0 (`LICENSE`).
- The Geist and Geist Mono fonts (Regular, Medium, SemiBold; Mono Regular) are by The Geist Project Authors
  (https://github.com/vercel/geist-font), under the SIL Open Font License 1.1. The license file is
  `assets/mirror/fonts/OFL.txt` in the jar (`src/main/resources/assets/mirror/fonts/OFL.txt` here).
- Built with Fabric Loader, Fabric API and Fabric Loom. The Windows calls go through JNA, which ships with Minecraft;
  Mirror does not bundle it.
- Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
