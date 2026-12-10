## Mobile Dock

Mobile Dock turns an Android phone into a dock for your PC. Put the phone next to your keyboard in landscape. Tap it to open apps, control music, take screenshots, record the screen, or use it as a touchpad and keyboard.

It works on your local network or over USB. There is no account, no cloud service and no telemetry. The phone and the PC talk directly to each other, and all traffic is encrypted.

| Part | Folder | Runs on |
| --- | --- | --- |
| PC host | [host](host/README.md) | Windows 10 and 11, Linux with Hyprland |
| Phone app | [android](android/README.md) | Android 4.1 (API 16) up to Android 16 |

## Screenshots

The phone dock, 720p landscape. These come from the emulator in CI with sample data.

| Home | Now playing |
| --- | --- |
| ![Home with apps, music, volume and a stat](docs/screenshots/phone-apps.png) | ![Now playing with album art](docs/screenshots/phone-playing.png) |
| Controls and volume mixer | Stats |
| ![PC controls and a slider per app](docs/screenshots/phone-controls.png) | ![CPU, GPU, memory, network and disk](docs/screenshots/phone-stats.png) |

In light mode:

| Search | Settings |
| --- | --- |
| ![Search with presets and recent searches](docs/screenshots/phone-search-light.png) | ![Settings as grouped lists](docs/screenshots/phone-settings-light.png) |

After a few idle minutes the dock dims to a quiet clock:

![Night clock](docs/screenshots/phone-night.png)

The PC window while pairing, and its Settings in light mode:

![PC window with the pairing PIN and QR code](docs/screenshots/pc-window.png)

![PC window settings in light mode](docs/screenshots/pc-window-light.png)

![PC window editing Home, with one tile selected](docs/screenshots/pc-home.png)

## What you can do from the phone

- Home: your own deck of tiles, up to 5 pages. Swipe sideways or tap the dots to change page. A tile can open an app with its real icon, press a shortcut such as Ctrl+Z, run a PC action such as Lock, control music, show what is playing with its cover, set the PC or an app's volume, show live CPU, GPU or memory, or jump to another page of the dock. Every tile can be resized: small, wide or large. Now Playing also comes extra large, with previous, play and next, and volume extra wide.
- App shortcuts on Home: a row that follows the app in front of the PC. In Figma it shows Figma shortcuts, in Discord it shows Mute and Deafen, each with its keys under the name. The last tile names the app and opens all its shortcuts. The order comes from the pad in the PC window, so move the ones you want to the top there.
- Edit (top right of Home): tiles wobble. Tap + to add a tile, tap a tile to change its size, move it to another page or remove it, and drag a tile to move it. Done saves Home on the PC, so every paired phone shows the same Home. You can also edit Home in the PC window, on its Home tab. Changes from either side show on the other at once.
- Open Spotify or another music app and the phone switches to Now playing. You see the album art, title, artist and album, a progress bar you can drag, and buttons for play, skip, shuffle and repeat, and a slider and mute button for the PC volume. It reads Windows media controls or MPRIS on Linux, so it needs no Spotify account. When something new starts playing, such as a YouTube video, the phone follows it. When you pause it, it stays, so Play resumes the video and not your music. Tap the app name at the top, next to its arrow, to pick which player to control.
- Search: type once on the phone. "weather tomorrow" searches Google, "yt how to cook rice" searches YouTube, "w Eiffel Tower" opens Wikipedia, "youtube" opens the site, and with Chrome or VS Code in front it searches there. Presets with their own icons decide where text goes, and you edit them on the PC.
- Type on PC: switch the Search page from Search to Type at the top, click into a chat or document on the PC, and write on the phone with your keyboard and autocorrect. Every word appears on the PC at once and is not sent. On Windows it works both ways: text already in the PC box shows on the phone, and what you type or delete on the PC shows on the phone too. A line above the box names the PC box and says whether it syncs both ways. Games, password boxes and Linux stay one way. The box fills the page and keeps every line until you send. The return key on the phone keyboard starts a new line, even in chats where Enter would send. Tap Send, next to the box, to press Enter on the PC. Typed text stays out of Recent searches.
- Shortcuts (in Touch): tiles for the app in front on the PC. Pads for Figma, VS Code, browsers, Discord and Windows are built in. A built-in pad that is new in an update is added once. If you delete it, it stays deleted. The page switches by itself when you switch apps. Edit pads and add your own in the PC window. A tile can press keys, open a web page, start a program, type text and wait, in any order.
- Stats (in PC): live graphs for CPU, GPU, memory, network and disk, plus the busiest apps, like Task Manager. GPU load works for AMD, NVIDIA and Intel on Windows, and for AMD on Linux. CPU and GPU temperatures and fan speeds show on Linux, and on Windows while LibreHardwareMonitor runs with its web server on.
- Send: share a photo to Mobile Dock from any app, or use Capture in the dock. Pictures go to the PC clipboard, so Ctrl+V pastes them into Figma. Other files land in Downloads/Mobile Dock. To send several photos, select them in the gallery and share them to Mobile Dock, or use Files to Downloads in Capture (Android 4.3 and newer). They all go to Downloads/Mobile Dock, one after another.
- Controls (in PC): six tiles lock the PC, turn the screen off, sleep, show the desktop, open Task Manager and open Capture. A slider sets the PC volume, and a mixer has one line per app, so Spotify, Discord and a game each get their own level. The mixer reloads every 5 seconds while you look at it. Shut down sits apart in red and asks first. There is no restart button.
- The phone's volume buttons change the PC volume while the dock is open. Turn it off in Settings.
- Disconnect is at the top of Settings and asks first.
- Idle screen: after a few idle minutes the dock dims to a bedside clock on black. Pick its color and its tiles: a big clock, calendar or song, and up to four side tiles from a checklist: the clock, date, calendar, song and phone battery. A touch brings the dock back.
- Tap vibration: a short buzz when you press a button, so you can use the dock without looking at it.
- Capture (in PC): take a screenshot, snip a region, and start or stop screen recording. Screenshots save in Pictures/Mobile Dock, videos in Videos/Mobile Dock. Copy clipboard text from the phone to the PC or back.
- Wake PC: turn the PC on from the phone with Wake-on-LAN. See [host/README.md](host/README.md) for the PC settings it needs.
- Touch: the touchpad, function keys (F1 to F12, Esc, arrows, Ctrl and Alt shortcuts), the shortcuts for the app in front, and a signature pad. Sign with your finger, tap Send, and paste the signature into a PDF or document with Ctrl+V.
- Its own look: teal for actions and selection, keycaps with a light top edge and a darker side that sink when you press them, and flat cards for tiles that show something. Each page leads with one thing and keeps the rest quiet. One logo, four keycaps with one teal, on the phone, the tray and the exe. A floating icon column on phones and a sidebar with names on tablets, six sections (Home, Search, Playing, Touch, PC and Settings), grouped lists, switches, one keycap tile for apps, shortcuts, controls and keys, gray icon squares with color only where it means something (red for Shut down and while recording), and the Inter typeface in four sizes. Light, dark, or automatic with the phone's setting. The PC window matches it.
- Settings (the gear at the bottom of the icons, or at the top of the tablet sidebar): your PC and its connection, then four groups, each on its own page. Display has light or dark, the accent color, the app icon size and app labels. Idle screen, Buttons and feedback, and Updates hold the rest. When the PC is not connected, the gear shows an orange dot, and Settings says why and what to check.
- Fullscreen (the two arrows icon at the top of the icons or the sidebar): hide them so the open page gets the whole screen. Back brings it back.
- The PC app runs in the background: close its window and the phone stays connected. On Windows, open it again from the tray icon. On Linux, start it again.
- Optional: turn on "Start with the PC". When your PC starts, or when you close and reopen the PC app, the phone turns its screen on, opens the dock and connects. It works best while the phone charges.

Both apps share one look in light or dark, with teal for actions and selection. On the phone you can pick another accent color: Teal, Green, Indigo, Orange, Pink or Blue. The PC window has the same sections where they overlap: Phone, Home, Shortcuts, Search and Settings. It shows the connected phone with a green dot at the top of its sidebar. The Phone tab lists how it connects and since when. Home draws your tiles as keycaps, like the phone.

## Quick start

1. Install the host on your PC. See [host/README.md](host/README.md).
2. Install the APK on your phone. See [android/README.md](android/README.md).
3. Start the host. On Windows, allow it through the firewall on private networks when asked.
4. Open the app on the phone. Your PC shows up in the list if both are on the same Wi-Fi.
5. Click Pair new phone on the PC. Scan the QR code with the phone's camera, or type the 6 digit PIN on the phone.

The phone remembers the PC. Next time it connects on its own.

## Connect over USB

1. Turn on USB debugging on the phone and plug it in.
2. Install Android platform-tools on the PC so the adb command works.
3. Click Use USB on the Phone tab of the host window. On Linux, run `mobile-dock-host --headless --usb`.
4. On the phone's connect page, tap USB cable under Other ways to connect, then Connect over USB.

This uses `adb reverse`, which needs Android 5.0 or newer. On Android 4.x, turn on USB tethering instead and connect by the PC address.

## Where to get the builds

Each release has `MobileDockHost.exe`, the signed APK and notes on what changed. Download both from the Releases page once. After that, they update themselves and show the notes once.

A release happens when [CHANGELOG.md](CHANGELOG.md) gets a new version at the top and that reaches main. Other pushes build and test, but do not update anyone's apps.

## Report a problem

Copy diagnostics, in the PC window's Settings tab or on the phone's Settings, Updates page, copies the version and a short local error log to the clipboard. Paste it into a GitHub issue. Nothing is sent anywhere by itself. The logs never contain pairing keys.

## Automatic updates

- The PC checks this repository's latest release every 6 hours and once at start.
- The Windows .exe downloads the new version, checks its SHA-256, replaces itself and restarts. Your phone reconnects on its own.
- The PC also downloads the new phone app and sends it to the phone over the encrypted link. Old Android versions often cannot reach GitHub over HTTPS, so the PC does it for them.
- The phone shows Update ready. Tap Install and confirm. Android requires that tap for any app outside the Play Store.
- Turn updates off with `"auto_update": false` in the host config.
- Phone updates need a stable signing key in the repository secrets. See [android/README.md](android/README.md).

You can also build everything yourself. Each README explains how.

## Security

- Pairing uses a one-time 6 digit PIN with the SPAKE2 protocol. Someone on your network gets one guess per attempt, and the PIN dies after 5 wrong guesses or 3 minutes.
- After pairing, each phone has its own 256-bit key. Both sides prove they hold it on every connection.
- Every message is encrypted with AES-256 and signed with HMAC-SHA256. Replayed or changed messages close the connection.
- The phone can only open apps the PC found on its own. It never sends a command line.
- Home tiles made on the phone can only press keys or run fixed actions. Tiles that start programs, open web pages or type text are made on the PC, and the PC refuses them from a phone. The phone sees the keys of a shortcut, but never what a tile opens, starts or types.
- You can remove a phone at any time in the host window. Its key stops working at once.
- Updates come only from this repository's GitHub releases over HTTPS. Each file must match the SHA-256 in the release. Android also checks that the APK carries the same signature as the app you have.

Read [SECURITY.md](SECURITY.md) for the full threat model and [docs/PROTOCOL.md](docs/PROTOCOL.md) for the wire format.

## Project layout

```
host/        Python host for Windows and Linux
android/     Android app, plain Java, no libraries
docs/        Protocol, screenshots and licenses
.github/     CI that tests and builds everything
```

## License

MIT. See [LICENSE](LICENSE).

Both apps include the Inter typeface by The Inter Project Authors, under the SIL Open Font License 1.1. Its license is next to the font files.

The phone app's icons are from Phosphor Icons, under the MIT License. See [docs/licenses/phosphor-icons.txt](docs/licenses/phosphor-icons.txt).
