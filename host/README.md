## Mobile Dock host

This is the PC side. One Python program runs on Windows and on Linux with Hyprland. It shows a small window with the pairing PIN and your paired phones.

## Windows

### Install

Option A. Download `MobileDockHost.exe` from the latest GitHub release. Put it in a folder you own, such as `Documents\MobileDock`, and run it. No installer is needed. It updates itself from then on.

Option B. Run from source with Python 3.10 or newer:

```bash
pip install "./host[windows-media]"
```

```bash
mobile-dock-host
```

The `windows-media` extra powers Now playing on the phone: album art, progress, seek, shuffle and repeat. The .exe includes it. Media keys work without it.

Now playing controls the player that last started playing. A paused player stays selected, so the PC app no longer falls back to Spotify when you pause a video. The phone can list every open player and pick one. On Linux this uses `playerctl`.

### First run

1. Windows Firewall asks about network access. Allow it on private networks only.
2. On the Phone page, click Pair new phone. A 6 digit PIN appears with a 3 minute countdown.
3. On the Home page, click Add tile to choose what the phone shows on Home. You can also add tiles from the phone, with Edit on Home.
4. Scan the QR code next to the PIN with the phone's camera, then tap Pair. Or tap the PC in the phone app and type the PIN. Older phones' cameras may not read QR codes. The PIN always works.
5. On the Settings page, turn Start with Windows on if you want the dock ready after every login. It starts in the tray, with no window.

### Running in the background

- Closing the window keeps Mobile Dock running. Your phone stays connected.
- On Windows, the Mobile Dock icon sits in the tray next to the clock. Click it to open the window. Right-click it for Show pairing PIN and Quit. Windows 11 may hide new icons under the ^ arrow. Drag the icon to the taskbar to keep it in view.
- Starting Mobile Dock again opens the window of the copy that already runs. It never starts a second copy.
- On Linux, start `mobile-dock-host` again to open the window.
- To stop it, use Quit in the tray menu or Quit Mobile Dock on the Settings page. To make the X button quit, turn Keep running in the background off on the Settings page.

### Window tips

- Ctrl+1 to Ctrl+5 switch between the Phone, Home, Shortcuts, Search and Settings pages in the sidebar.
- Settings, Appearance: Automatic follows the Windows light or dark setting. Light and Dark apply at once.
- On the Home page, click a tile to select it. Left and Right move it, Size changes its size, Next page moves it to the next page, and Remove takes it off. Click it again to let go.
- Add tile has the same kinds as the phone: App, Shortcut, App shortcuts, PC action, Media, Volume, Stat and Page. In Add apps, double-click an app to add it to Home.
- Home shows rows of up to 5 tiles, as on a phone in landscape. Other phones fit more or fewer by their width, so a row may wrap differently there. Every change goes to the phone at once, and phone edits show here at once.
- The Shortcuts page shows each pad's first buttons as keycaps.
- Copy address puts this PC's address on the clipboard, for Connect by address on the phone.
- On a small screen, pages scroll and the pairing buttons and QR code move under the PIN.

### Shortcut pads

On the Shortcuts page, click Edit shortcut pads. Each pad has a name, the programs it belongs to (for example `Figma.exe`) and its tiles. Write a shortcut like `Ctrl+Shift+G` in the Action field. Separate steps with commas, like `Win+Left, Enter`. The Windows pad is used when no other pad matches. The order of the tiles matters: the first ones show in the App shortcuts row on the phone's Home. Built-in pads are Figma, VS Code, Browser, Discord and Windows. A built-in pad that is new in an update is added once, and stays deleted if you delete it.

Shortcuts with punctuation, such as `Ctrl+backslash`, use the key's position on a US keyboard. On another keyboard layout, pick the shortcut your app shows in its own menus.

A tile can do more than press keys. Put ` | ` between steps:

| Step | Example | What it does |
| --- | --- | --- |
| Keys | `Ctrl+Shift+P` | Presses the shortcut |
| open | `open https://mail.google.com` | Opens the page in your browser |
| run | `run C:\Program Files\Obsidian\Obsidian.exe` | Starts a program, file or folder |
| type | `type Thanks, talk soon` | Types the text |
| wait | `wait 1` | Waits up to 5 seconds |

For example, `open https://figma.com | wait 3 | Ctrl+N` opens Figma in the browser and starts a new file. The phone can only press tiles you wrote here. It cannot send its own programs or pages.

### Search presets

On the Search page, click a preset or Edit search presets. Each preset has:

| Field | Example | What it does |
| --- | --- | --- |
| Name | YouTube | The chip on the phone |
| Keyword | `yt` | Typing `yt how to cook rice` uses this preset |
| Apps | `chrome.exe` | Auto picks this preset when that app is in front |
| Action | `open https://www.youtube.com/results?search_query={q}` | `{q}` is the typed text. Web addresses get it safely encoded |
| Browser | default, chrome, edge or firefox | Where web searches open |
| Icon | From the site, an app's icon, your picture or a line icon | Shown on the phone |

Actions use the same steps as shortcut tiles, except `run`, so typed text can never start a program. In-app searches, like `Ctrl+L | type {q} | Enter`, go to the window in front. Web searches open in the browser even when it is in the background.

Site icons are downloaded once from the site itself over https, at most 512 KB, and kept in the config. Set `"search_fetch_icons": false` in the config to never fetch them.

### PC volume and mixer

The phone sets the PC volume from Controls and Now playing. Controls also has one slider per app that plays sound. On Windows this uses the same audio sessions as the Windows volume mixer. On Linux it uses `pactl` from PipeWire or PulseAudio.

### Temperatures and fans

- Linux: read from the kernel sensors through psutil. Install `lm_sensors` if nothing shows.
- Windows: Windows has no built-in way to read them. Run [LibreHardwareMonitor](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor) on the PC, and the Stats page shows CPU and GPU temperatures and fan speeds. It needs to run as administrator to see most sensors.
- In LibreHardwareMonitor, turn on Options, Remote Web Server, Run. Mobile Dock reads it at `http://127.0.0.1:8085/data.json`, so keep the port at 8085.
- The web server listens on your whole network by default. Under Options, Remote Web Server, Interface / Port, pick 127.0.0.1 so only this PC can reach it.
- LibreHardwareMonitor 0.9.4 and older, and OpenHardwareMonitor, also work without the web server. Mobile Dock reads them through WMI. Version 0.9.5 removed WMI.

### Two-way Type

While Type is open on the phone, the host reads the text box that has focus on the PC 5 times a second, the same way screen readers do, through Windows UI Automation. The phone box then shows the PC text, and edits on either side show on the other. A phone edit selects just the changed letters in the PC box and types over them.

- Works in boxes that share their text, such as Chrome and Edge, Notepad, the Windows search box and most web chat boxes. Games and apps that draw their own text boxes stay one way: the phone types, but the PC text does not come back.
- An empty box's gray hint, such as "What do you want to play?", is not sent. Neither is the rest of an address that the browser fills in for you: the phone shows only what you typed. Firefox's address bar stays one way, since it does not share its text reliably.
- Password boxes are never read. The text is never saved or written to a log, and reading stops when you leave Type.
- On Linux, Type stays one way for now.

### Wake-on-LAN

The phone's Wake PC button sends a "magic packet" that can turn the PC on. The PC must allow it:

1. In the BIOS or UEFI, turn on Wake on LAN. It may be called "Power on by PCI-E" or "Resume by LAN".
2. In Windows, open Device Manager, then your network card's Properties. Under Power Management, tick "Allow this device to wake the computer" and "Only allow a magic packet to wake the computer".
3. In the same window, under Advanced, set "Wake on Magic Packet" to Enabled.
4. Turn off Fast Startup in Control Panel, Power Options, "Choose what the power buttons do". Fast Startup often blocks wake from shutdown.

Wake-on-LAN works over a network cable. Most Wi-Fi cards cannot wake a PC that is off. The phone learns the PC's address the first time it connects.

### Optional tools

- Screen recording needs ffmpeg. Install it with `winget install ffmpeg`.
- USB mode needs adb from Android platform-tools.

### Notes

- Apps come from the Start menu, including Store apps.
- Windows blocks input into apps that run as administrator unless the host also runs as administrator. This is a Windows rule.

## Linux with Hyprland

### Install

```bash
pipx install ./host
```

Install the tools the host calls. On Arch Linux:

```bash
sudo pacman -S python-evdev wtype playerctl grim wf-recorder libnotify tk wl-clipboard libpulse
```

The PC volume slider and the volume mixer need `pactl`, from the libpulse package. The phone's volume buttons use `wpctl` from PipeWire, or `pactl`.

### Allow the virtual touchpad and keyboard

The host creates a virtual input device through `/dev/uinput`. Give your desktop session access:

```bash
sudo cp host/linux/99-mobile-dock-uinput.rules /etc/udev/rules.d/
```

```bash
sudo udevadm control --reload && sudo udevadm trigger
```

The rule uses the `uaccess` tag. Only the user at the active seat gets access. You do not need to join the input group, which would let programs read every keyboard.

### Start with Hyprland

Add the lines from `host/linux/hyprland.conf` to `~/.config/hypr/hyprland.conf`:

```
exec-once = mobile-dock-host --headless
bind = SUPER SHIFT, P, exec, mobile-dock-host --pair
```

Press Super+Shift+P to get a pairing PIN as a notification. Starting from Hyprland matters. It gives the host your Wayland session, so apps open with your window rules.

Prefer a window? Run `mobile-dock-host` without flags. It uses Tk through XWayland.

### What each tool does

| Tool | Feature |
| --- | --- |
| python-evdev | Touchpad, clicks, scroll, special keys |
| wtype | Typing text in any keyboard layout |
| playerctl | Play, pause, next, song title |
| pactl | PC volume slider and volume mixer |
| wpctl or pactl | Phone volume buttons |
| grim | Screenshots |
| wf-recorder or wl-screenrec | Screen recording of the focused monitor |
| notify-send | PIN and pairing notifications |
| wl-clipboard | Pictures sent from the phone to the clipboard |
| hyprctl | Shortcuts page follows the focused window |

Type on the phone works one way on Linux: the phone types, but text changed on the PC does not come back.

Without wtype, typing falls back to the US layout and ASCII only.

## Back up your setup

On the Settings page, Export setup saves your Home and shortcut pads to a .json file. Import setup puts them back, for example after you reinstall Windows. Pairing keys are never in the file, so phones pair again with a new PIN.

Warnings and errors go to `mobile-dock.log` next to the config file. Copy diagnostics puts its last lines on the clipboard for a bug report.

## Updates

The host checks the latest GitHub release of this repository at start and every 6 hours. Check for updates on the Settings page runs it now.

- The Windows .exe replaces itself and restarts. Keep it in a folder you can write to, not Program Files.
- Source installs on Windows or Linux do not replace themselves. Update them with `git pull` and `pipx install --force ./host`.
- On every system, the host downloads new phone versions and serves them to the phone.
- Set `"auto_update": false` in the config to stop all checks. Set `"update_repo"` to use a fork.

### Private repository

GitHub hides releases of a private repository from anyone who isn't signed in. The host then needs a token:

1. On GitHub, open Settings, Developer settings, Personal access tokens, Fine-grained tokens, and click Generate new token.
2. Under Repository access, pick Only select repositories and choose Mobile-dock.
3. Under Permissions, set Contents to Read-only. Leave everything else at No access.
4. Copy the token. On the Settings page, under Backup and help, click Private repository token and paste it.

The token is saved in the host config file. It can only read this one repository. On Linux you can set `MDOCK_GITHUB_TOKEN` instead.

## Command line

```
mobile-dock-host [--headless] [--pair] [--usb] [--background] [--port N] [--verbose]
```

- `--headless` runs without a window.
- `--background` starts with the window hidden. Start with Windows and updates use it. The old `--minimized` still works.
- `--pair` shows a PIN. If a host already runs, it asks that host to show one.
- `--usb` runs `adb reverse` for USB mode.

## Where files go

| What | Windows | Linux |
| --- | --- | --- |
| Settings and pairing keys | `%APPDATA%\MobileDock\config.json` | `~/.config/mobile-dock/config.json` |
| Screenshots | `Pictures\Mobile Dock` | `~/Pictures/Mobile Dock` |
| Recordings | `Videos\Mobile Dock` | `~/Videos/Mobile Dock` |
| Files from the phone | `Downloads\Mobile Dock` | `~/Downloads/Mobile Dock` |

On Windows, pairing keys and the GitHub token in this file are encrypted with DPAPI, so they only open under your Windows account. On Linux the file is mode 600 and its folder is mode 700.

You can change `bind`, `port`, `discovery`, `screenshots_dir`, `recordings_dir` and `downloads_dir` in the file. Set `bind` to `127.0.0.1` to allow USB only. The host refuses connections from internet addresses. Set `allow_public_networks` to true only if you really need that.

## Network ports

- TCP 47800 for the encrypted connection.
- UDP 47801 for discovery. It only answers with the PC name and port. Set `discovery` to false to turn it off.

## Tests

```bash
pip install -e "./host[dev]"
```

```bash
python -m pytest host/tests
```

`test_interop.py` runs the Android app's Java protocol code against this host. It needs a JDK and the org.json jar in `MDOCK_JSON_JAR`. CI runs it on every push.
