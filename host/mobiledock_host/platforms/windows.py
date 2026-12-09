"""Windows backend. Uses only ctypes and built-in Windows tools.

Optional extras:
  ffmpeg on PATH          screen recording
  winrt-Windows.Media.Control   now playing, album art, seek, shuffle and repeat
"""

from __future__ import annotations

import asyncio
import ctypes
import hashlib
import json
import os
import subprocess
import threading
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from ctypes import wintypes
from pathlib import Path

from .base import KEYS, MEDIA_ACTIONS, MODIFIERS, MOUSE_BUTTONS, Platform, PlatformError
from .png import encode_png, write_png

# UI Automation numbers, from UIAutomationClient.h.
UIA_VALUE_PATTERN, UIA_TEXT_PATTERN = 10002, 10014
TEXT_CONTROLS = (50003, 50004, 50030)  # combo box, edit, document
UIA_START, UIA_END, UIA_CHARACTER = 0, 1, 0

CREATE_NO_WINDOW = 0x08000000
LNK_PREFIX = "lnk:"

INPUT_MOUSE, INPUT_KEYBOARD = 0, 1
KEYEVENTF_EXTENDEDKEY, KEYEVENTF_KEYUP, KEYEVENTF_UNICODE = 0x1, 0x2, 0x4
MOUSEEVENTF_MOVE = 0x0001
MOUSEEVENTF_WHEEL, MOUSEEVENTF_HWHEEL = 0x0800, 0x1000
BUTTON_FLAGS = {"left": (0x0002, 0x0004), "right": (0x0008, 0x0010), "middle": (0x0020, 0x0040)}

VK = {
    "enter": 0x0D, "backspace": 0x08, "tab": 0x09, "esc": 0x1B, "space": 0x20,
    "delete": 0x2E, "insert": 0x2D, "up": 0x26, "down": 0x28, "left": 0x25,
    "right": 0x27, "home": 0x24, "end": 0x23, "pgup": 0x21, "pgdn": 0x22,
    "ctrl": 0x11, "alt": 0x12, "shift": 0x10, "meta": 0x5B,
    **{f"f{i}": 0x6F + i for i in range(1, 13)},
    **{c: ord(c.upper()) for c in "abcdefghijklmnopqrstuvwxyz0123456789"},
    "minus": 0xBD, "equal": 0xBB, "bracketleft": 0xDB, "bracketright": 0xDD, "backslash": 0xDC,
    "semicolon": 0xBA, "quote": 0xDE, "comma": 0xBC, "period": 0xBE, "slash": 0xBF, "grave": 0xC0,
}
EXTENDED = {0x2E, 0x2D, 0x26, 0x28, 0x25, 0x27, 0x24, 0x23, 0x21, 0x22, 0x5B}
MEDIA_VK = {"play_pause": 0xB3, "next": 0xB0, "prev": 0xB1, "vol_up": 0xAF, "vol_down": 0xAE, "mute": 0xAD}


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [
        ("dx", wintypes.LONG), ("dy", wintypes.LONG), ("mouseData", wintypes.DWORD),
        ("dwFlags", wintypes.DWORD), ("time", wintypes.DWORD), ("dwExtraInfo", ctypes.c_size_t),
    ]


class KEYBDINPUT(ctypes.Structure):
    _fields_ = [
        ("wVk", wintypes.WORD), ("wScan", wintypes.WORD), ("dwFlags", wintypes.DWORD),
        ("time", wintypes.DWORD), ("dwExtraInfo", ctypes.c_size_t),
    ]


class SIZE(ctypes.Structure):
    _fields_ = [("cx", wintypes.LONG), ("cy", wintypes.LONG)]


class BITMAP(ctypes.Structure):
    _fields_ = [
        ("bmType", wintypes.LONG), ("bmWidth", wintypes.LONG), ("bmHeight", wintypes.LONG),
        ("bmWidthBytes", wintypes.LONG), ("bmPlanes", wintypes.WORD), ("bmBitsPixel", wintypes.WORD),
        ("bmBits", ctypes.c_void_p),
    ]


class GUID(ctypes.Structure):
    _fields_ = [("data", ctypes.c_ubyte * 16)]

    @classmethod
    def from_uuid(cls, text: str) -> "GUID":
        return cls.from_buffer_copy(uuid.UUID(text).bytes_le)


class HARDWAREINPUT(ctypes.Structure):
    _fields_ = [("uMsg", wintypes.DWORD), ("wParamL", wintypes.WORD), ("wParamH", wintypes.WORD)]


class _INPUTUNION(ctypes.Union):
    _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT), ("hi", HARDWAREINPUT)]


class INPUT(ctypes.Structure):
    _fields_ = [("type", wintypes.DWORD), ("u", _INPUTUNION)]


class BITMAPINFOHEADER(ctypes.Structure):
    _fields_ = [
        ("biSize", wintypes.DWORD), ("biWidth", wintypes.LONG), ("biHeight", wintypes.LONG),
        ("biPlanes", wintypes.WORD), ("biBitCount", wintypes.WORD), ("biCompression", wintypes.DWORD),
        ("biSizeImage", wintypes.DWORD), ("biXPelsPerMeter", wintypes.LONG),
        ("biYPelsPerMeter", wintypes.LONG), ("biClrUsed", wintypes.DWORD), ("biClrImportant", wintypes.DWORD),
    ]


def _session_playing(s) -> bool:
    try:
        return int(s.get_playback_info().playback_status) == 4  # GlobalSystemMediaTransportControlsPlaybackStatus.PLAYING
    except Exception:  # noqa: BLE001 - a session can close while we look at it
        return False


def media_sessions(manager) -> list[tuple[str, object]]:
    """Every player as (id, session), Spotify first, then the one Windows shows as current.

    The id is the app id plus a number, so two Chrome tabs with video stay apart.
    """
    seen: dict[str, int] = {}
    pairs = []
    for s in manager.get_sessions():
        app = s.source_app_user_model_id or ""
        pairs.append((f"{app}#{seen.get(app, 0)}", s))
        seen[app] = seen.get(app, 0) + 1
    current = manager.get_current_session()
    current_app = current.source_app_user_model_id if current is not None else None

    def rank(pair) -> int:
        app = (pair[1].source_app_user_model_id or "")
        return 0 if "spotify" in app.lower() else 1 if app == current_app else 2

    return sorted(pairs, key=rank)


def pick_session(manager, choice):
    """The player to control. See PlayerChoice: a player that starts playing takes over, a paused one stays."""
    pairs = media_sessions(manager)
    chosen = choice.pick([(pid, _session_playing(s)) for pid, s in pairs])
    return next((s for pid, s in pairs if pid == chosen), None), pairs


def _audio_init() -> None:
    """Lets comtypes set up COM on the audio thread in its own mode.

    Setting it up here first in another mode makes comtypes fail with "Cannot change thread mode".
    """
    try:
        import comtypes
    except ImportError:
        return  # the mixer then explains that pycaw is missing
    comtypes.CoInitializeEx()  # a no-op when the import above already set up this thread


def _key_input(vk: int = 0, scan: int = 0, flags: int = 0) -> INPUT:
    if vk in EXTENDED:
        flags |= KEYEVENTF_EXTENDEDKEY
    inp = INPUT(type=INPUT_KEYBOARD)
    inp.u.ki = KEYBDINPUT(wVk=vk, wScan=scan, dwFlags=flags)
    return inp


def _mouse_input(dx: int = 0, dy: int = 0, data: int = 0, flags: int = 0) -> INPUT:
    inp = INPUT(type=INPUT_MOUSE)
    inp.u.mi = MOUSEINPUT(dx=dx, dy=dy, mouseData=ctypes.c_uint32(data).value, dwFlags=flags)
    return inp


class WindowsPlatform(Platform):
    name = "windows"

    def __init__(self):
        super().__init__()
        self.user32 = ctypes.WinDLL("user32", use_last_error=True)
        self.gdi32 = ctypes.WinDLL("gdi32", use_last_error=True)
        self.user32.SendInput.argtypes = (wintypes.UINT, ctypes.POINTER(INPUT), ctypes.c_int)
        # Explicit signatures. Without them ctypes passes handles as 32-bit ints on 64-bit Windows.
        u, g, w = self.user32, self.gdi32, wintypes
        u.GetDC.argtypes, u.GetDC.restype = (w.HWND,), w.HDC
        u.ReleaseDC.argtypes = (w.HWND, w.HDC)
        g.CreateCompatibleDC.argtypes, g.CreateCompatibleDC.restype = (w.HDC,), w.HDC
        g.CreateCompatibleBitmap.argtypes = (w.HDC, ctypes.c_int, ctypes.c_int)
        g.CreateCompatibleBitmap.restype = w.HBITMAP
        g.SelectObject.argtypes, g.SelectObject.restype = (w.HDC, w.HGDIOBJ), w.HGDIOBJ
        g.BitBlt.argtypes = (w.HDC, ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_int, w.HDC,
                             ctypes.c_int, ctypes.c_int, w.DWORD)
        g.GetDIBits.argtypes = (w.HDC, w.HBITMAP, w.UINT, w.UINT, ctypes.c_void_p, ctypes.c_void_p, w.UINT)
        g.DeleteObject.argtypes = (w.HGDIOBJ,)
        g.DeleteDC.argtypes = (w.HDC,)
        g.GetObjectW.argtypes = (w.HANDLE, ctypes.c_int, ctypes.c_void_p)
        try:
            ctypes.windll.shcore.SetProcessDpiAwareness(2)
        except (AttributeError, OSError):
            self.user32.SetProcessDPIAware()
        self._apps: list[dict] = []
        self._apps_time = 0.0
        self._apps_error = ""
        self._icons: dict[str, bytes | None] = {}
        self._icon_thread = ThreadPoolExecutor(max_workers=1, thread_name_prefix="icons")
        # The volume mixer uses COM through comtypes, so it gets one thread of its own.
        self._audio_thread = ThreadPoolExecutor(max_workers=1, thread_name_prefix="audio", initializer=_audio_init)

    def _send(self, *inputs: INPUT) -> None:
        arr = (INPUT * len(inputs))(*inputs)
        if self.user32.SendInput(len(inputs), arr, ctypes.sizeof(INPUT)) != len(inputs):
            raise PlatformError("Windows blocked the input. Is an admin window focused?")

    # Apps -----------------------------------------------------------------

    def list_apps(self) -> list[dict]:
        if self._apps and time.time() - self._apps_time < 60:
            return self._apps
        apps = self._start_apps()
        if not apps:
            apps = self._start_menu_links()  # fallback when PowerShell is blocked or broken
        if not apps:
            raise PlatformError("Found no apps in the Start menu. " + (self._apps_error or ""))
        self._apps = sorted(({"id": k, "name": v} for k, v in apps.items()), key=lambda a: a["name"].lower())
        self._apps_time = time.time()
        return self._apps

    def _start_apps(self) -> dict[str, str]:
        """Every Start menu entry, including Store apps, from the built-in Get-StartApps."""
        # PowerShell writes in the legacy console code page unless told otherwise. One accented
        # app name then broke decoding of the whole list, so force UTF-8 on both ends.
        script = ("[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; "
                  "Get-StartApps | Select-Object Name, AppID | ConvertTo-Json -Compress")
        try:
            result = subprocess.run(
                ["powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script],
                stdin=subprocess.DEVNULL, capture_output=True, timeout=45, creationflags=CREATE_NO_WINDOW,
            )
            out = result.stdout.decode("utf-8", errors="replace").lstrip("\ufeff").strip()
            items = json.loads(out or "[]")
        except (OSError, subprocess.TimeoutExpired, ValueError) as exc:
            self._apps_error = f"PowerShell failed: {exc}"
            return {}
        if isinstance(items, dict):
            items = [items]
        if not items and result.stderr:
            self._apps_error = result.stderr.decode("utf-8", errors="replace").strip()[:200]
        return {str(i["AppID"]): str(i["Name"]) for i in items
                if isinstance(i, dict) and i.get("AppID") and i.get("Name")}

    @staticmethod
    def _menu_roots() -> list[Path]:
        roots = []
        for var in ("ProgramData", "APPDATA"):
            base = os.environ.get(var)
            if base:
                roots.append(Path(base) / "Microsoft" / "Windows" / "Start Menu" / "Programs")
        return roots

    def _start_menu_links(self) -> dict[str, str]:
        apps = {}
        for root in self._menu_roots():
            if root.is_dir():
                for link in root.rglob("*.lnk"):
                    if "uninstall" not in link.stem.lower():
                        apps.setdefault(LNK_PREFIX + str(link), link.stem)
        return apps

    def launch(self, app_id: str) -> None:
        # app_id was validated against list_apps() by the server.
        if app_id.startswith(LNK_PREFIX):
            path = Path(app_id[len(LNK_PREFIX):]).resolve()
            if not any(root.resolve() in path.parents for root in self._menu_roots()):
                raise PlatformError("App not found")
            os.startfile(str(path))  # noqa: S606 - a Start menu shortcut found by list_apps
            return
        subprocess.Popen(["explorer.exe", "shell:AppsFolder\\" + app_id], creationflags=CREATE_NO_WINDOW)

    # Media ----------------------------------------------------------------
    # Uses the Windows media session API (the same one the volume flyout uses).
    # It works with Spotify, browsers and most players, with no Spotify account.

    def _media_run(self, fn):
        """Runs fn(session) in a fresh event loop. Returns None when the API or a session is missing."""
        try:
            from winrt.windows.media.control import (  # type: ignore
                GlobalSystemMediaTransportControlsSessionManager as Manager,
            )
        except ImportError:
            return None

        async def go():
            manager = await Manager.request_async()
            session, self._media_pairs = pick_session(manager, self._player)
            return None if session is None else await fn(session)

        try:
            return asyncio.run(asyncio.wait_for(go(), 4))
        except Exception:  # noqa: BLE001 - optional feature, never fatal
            return None

    def media(self, action: str) -> None:
        if action not in MEDIA_ACTIONS:
            raise PlatformError("Unknown media action")
        if action in ("play_pause", "next", "prev"):
            async def control(s):
                method = {"play_pause": s.try_toggle_play_pause_async, "next": s.try_skip_next_async,
                          "prev": s.try_skip_previous_async}[action]
                return await method()

            if self._media_run(control):
                time.sleep(0.3)  # let the player update its state before we report it
                return
        vk = MEDIA_VK[action]
        self._send(_key_input(vk, flags=KEYEVENTF_EXTENDEDKEY),
                   _key_input(vk, flags=KEYEVENTF_EXTENDEDKEY | KEYEVENTF_KEYUP))

    def media_status(self) -> dict:
        async def query(s):
            props = await s.try_get_media_properties_async()
            info = s.get_playback_info()
            playing = int(info.playback_status) == 4
            status = {
                "title": props.title or "", "artist": props.artist or "", "album": props.album_title or "",
                "playing": playing, "app": (s.source_app_user_model_id or "").split("!")[0],
            }
            try:
                tl = s.get_timeline_properties()
                position = tl.position.total_seconds()
                duration = (tl.end_time - tl.start_time).total_seconds()
                if playing and tl.last_updated_time:
                    from datetime import datetime, timezone

                    position += (datetime.now(timezone.utc) - tl.last_updated_time).total_seconds()
                if duration > 0:
                    status["duration"] = duration
                    status["position"] = max(0.0, min(position, duration))
            except Exception:  # noqa: BLE001
                pass
            if info.is_shuffle_active is not None:
                status["shuffle"] = bool(info.is_shuffle_active)
            if info.auto_repeat_mode is not None:
                status["repeat"] = {0: "none", 1: "track", 2: "list"}.get(int(info.auto_repeat_mode), "none")
            if props.thumbnail is not None:
                status["art_id"] = hashlib.sha1(
                    f"{status['title']}|{status['artist']}|{status['album']}".encode()).hexdigest()[:16]
            status["player"] = self._player.chosen
            status["players"] = []
            for pid, other in self._media_pairs:
                try:
                    other_title = (await other.try_get_media_properties_async()).title or ""
                except Exception:  # noqa: BLE001 - a session can close while we look at it
                    other_title = ""
                status["players"].append({"id": pid, "app": (other.source_app_user_model_id or "").split("!")[0],
                                          "title": other_title, "playing": _session_playing(other)})
            return status

        return self._media_run(query) or {}

    def media_pick(self, player_id: str) -> None:
        async def ids(_s):
            return [pid for pid, _ in self._media_pairs]

        self._player.choose(player_id, self._media_run(ids) or [])

    def media_art(self) -> bytes | None:
        async def art(s):
            from winrt.windows.storage.streams import Buffer, DataReader, InputStreamOptions  # type: ignore

            props = await s.try_get_media_properties_async()
            if props.thumbnail is None:
                return None
            stream = await props.thumbnail.open_read_async()
            size = int(stream.size)
            if not 0 < size <= 2_000_000:
                return None
            result = await stream.read_async(Buffer(size), size, InputStreamOptions.READ_AHEAD)
            try:
                return bytes(memoryview(result))
            except TypeError:
                data = bytearray(result.length)
                DataReader.from_buffer(result).read_bytes(data)
                return bytes(data)

        return self._media_run(art)

    def media_jump(self, delta: float) -> None:
        """Moves the playing video or song by delta seconds. Works with the player's window in the background."""
        async def jump(s):
            from datetime import datetime, timezone

            tl = s.get_timeline_properties()
            position = tl.position.total_seconds()
            # Windows updates the position only now and then. Add the time played since, so +5 is from now.
            if int(s.get_playback_info().playback_status) == 4 and tl.last_updated_time:
                position += (datetime.now(timezone.utc) - tl.last_updated_time).total_seconds()
            end = (tl.end_time - tl.start_time).total_seconds()
            target = max(0.0, position + delta)
            if end > 0:
                target = min(target, max(0.0, end - 1))
            return await s.try_change_playback_position_async(int(target * 10_000_000))

        if not self._media_run(jump):
            raise PlatformError("This player does not allow jumping. Try Chrome or Edge.")

    def media_seek(self, seconds: float) -> None:
        async def seek(s):
            return await s.try_change_playback_position_async(int(seconds * 10_000_000))

        if not self._media_run(seek):
            raise PlatformError("This player does not allow seeking")

    def media_shuffle(self) -> None:
        async def shuffle(s):
            current = s.get_playback_info().is_shuffle_active
            return await s.try_change_shuffle_active_async(not bool(current))

        if not self._media_run(shuffle):
            raise PlatformError("This player does not allow shuffle")

    def media_repeat(self) -> None:
        async def repeat(s):
            from winrt.windows.media import MediaPlaybackAutoRepeatMode as Mode  # type: ignore

            current = int(s.get_playback_info().auto_repeat_mode or 0)
            nxt = {0: 2, 2: 1, 1: 0}[current]  # off, repeat all, repeat one
            return await s.try_change_auto_repeat_mode_async(Mode(nxt))

        if not self._media_run(repeat):
            raise PlatformError("This player does not allow repeat")

    # Foreground app and clipboard ------------------------------------------

    def system(self, action: str) -> None:
        if action == "lock":
            if not self.user32.LockWorkStation():
                raise PlatformError("Windows did not lock")
        elif action == "sleep":
            # SetSuspendState(hibernate=False, force=False, wakeupEventsDisabled=False)
            if not ctypes.WinDLL("powrprof").SetSuspendState(False, False, False):
                raise PlatformError("Windows refused to sleep")
        elif action == "display_off":
            # Posted, not sent, so a hung window cannot block us. HWND_BROADCAST, WM_SYSCOMMAND, SC_MONITORPOWER.
            self.user32.PostMessageW(wintypes.HWND(0xFFFF), 0x0112, 0xF170, 2)
        elif action == "desktop":
            self.key("d", ["meta"])
        elif action == "task_manager":
            self.key("esc", ["ctrl", "shift"])
        elif action == "shutdown":
            # A full shutdown, so Wake-on-LAN can turn the PC back on. With /t 0 Windows does not force
            # apps closed, so an app with unsaved work can still ask first.
            result = subprocess.run(["shutdown", "/s", "/t", "0"], capture_output=True,
                                    creationflags=subprocess.CREATE_NO_WINDOW)
            if result.returncode != 0:
                raise PlatformError("Windows refused to shut down")
        else:
            raise PlatformError("Unknown control")

    def foreground(self) -> dict:
        u, wt = self.user32, wintypes
        if not getattr(self, "_fg_ready", False):
            u.GetForegroundWindow.restype = wt.HWND
            u.GetWindowThreadProcessId.argtypes = (wt.HWND, ctypes.POINTER(wt.DWORD))
            u.GetWindowTextW.argtypes = (wt.HWND, wt.LPWSTR, ctypes.c_int)
            self._fg_ready = True
        hwnd = u.GetForegroundWindow()
        if not hwnd:
            return {}
        pid = wt.DWORD()
        u.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
        title = ctypes.create_unicode_buffer(256)
        u.GetWindowTextW(hwnd, title, 256)
        try:
            import psutil

            app = psutil.Process(pid.value).name()
        except Exception:  # noqa: BLE001 - protected processes hide their name
            app = ""
        return {"app": app, "title": title.value}

    def set_clipboard_image(self, png: bytes) -> None:
        """Puts the picture on the clipboard as a bitmap and as PNG, so Figma, Office and browsers can paste it."""
        import io

        from PIL import Image

        try:
            img = Image.open(io.BytesIO(png))
            img.load()
        except Exception as exc:  # noqa: BLE001
            raise PlatformError("That file is not a picture") from exc
        bmp = io.BytesIO()
        flat = img.convert("RGBA")
        white = Image.new("RGBA", flat.size, (255, 255, 255, 255))
        # Apps that only read the bitmap would show transparent parts, like a signature's paper, as black.
        Image.alpha_composite(white, flat).convert("RGB").save(bmp, "BMP")
        dib = bmp.getvalue()[14:]  # CF_DIB is a BMP without its file header
        png_out = io.BytesIO()
        img.save(png_out, "PNG")

        k32, u = self._clipboard_api()

        def put(fmt: int, data: bytes) -> None:
            handle = k32.GlobalAlloc(0x0002, len(data))  # GMEM_MOVEABLE
            ptr = k32.GlobalLock(handle)
            ctypes.memmove(ptr, data, len(data))
            k32.GlobalUnlock(handle)
            if not u.SetClipboardData(fmt, handle):
                k32.GlobalFree(handle)

        self._open_clipboard()
        try:
            u.EmptyClipboard()
            put(8, dib)  # CF_DIB
            put(u.RegisterClipboardFormatW("PNG"), png_out.getvalue())
        finally:
            u.CloseClipboard()

    def _clipboard_api(self):
        k32, u, wt = ctypes.WinDLL("kernel32"), self.user32, wintypes
        k32.GlobalAlloc.argtypes, k32.GlobalAlloc.restype = (wt.UINT, ctypes.c_size_t), wt.HGLOBAL
        k32.GlobalLock.argtypes, k32.GlobalLock.restype = (wt.HGLOBAL,), ctypes.c_void_p
        k32.GlobalUnlock.argtypes = (wt.HGLOBAL,)
        k32.GlobalFree.argtypes = (wt.HGLOBAL,)
        u.OpenClipboard.argtypes = (wt.HWND,)
        u.SetClipboardData.argtypes, u.SetClipboardData.restype = (wt.UINT, wt.HANDLE), wt.HANDLE
        u.GetClipboardData.argtypes, u.GetClipboardData.restype = (wt.UINT,), wt.HANDLE
        u.RegisterClipboardFormatW.argtypes, u.RegisterClipboardFormatW.restype = (wt.LPCWSTR,), wt.UINT
        return k32, u

    def _open_clipboard(self) -> None:
        for _ in range(10):  # another app may hold the clipboard for a moment
            if self.user32.OpenClipboard(None):
                return
            time.sleep(0.05)
        raise PlatformError("The clipboard is busy. Try again.")

    def set_clipboard_text(self, text: str) -> None:
        k32, u = self._clipboard_api()
        data = text.encode("utf-16-le") + b"\0\0"
        self._open_clipboard()
        try:
            u.EmptyClipboard()
            handle = k32.GlobalAlloc(0x0002, len(data))
            ptr = k32.GlobalLock(handle)
            ctypes.memmove(ptr, data, len(data))
            k32.GlobalUnlock(handle)
            if not u.SetClipboardData(13, handle):  # CF_UNICODETEXT
                k32.GlobalFree(handle)
                raise PlatformError("Could not set the clipboard")
        finally:
            u.CloseClipboard()

    def get_clipboard_text(self) -> str:
        k32, u = self._clipboard_api()
        self._open_clipboard()
        try:
            handle = u.GetClipboardData(13)  # CF_UNICODETEXT
            if not handle:
                return ""
            ptr = k32.GlobalLock(handle)
            try:
                return ctypes.wstring_at(ptr) if ptr else ""
            finally:
                k32.GlobalUnlock(handle)
        finally:
            u.CloseClipboard()

    def browser_path(self, browser: str) -> str | None:
        """The browser's .exe from Windows' list of installed apps (App Paths)."""
        import winreg

        exe = {"chrome": "chrome.exe", "edge": "msedge.exe", "firefox": "firefox.exe"}.get(browser)
        if not exe:
            return None
        for root in (winreg.HKEY_CURRENT_USER, winreg.HKEY_LOCAL_MACHINE):
            try:
                with winreg.OpenKey(root, rf"Software\Microsoft\Windows\CurrentVersion\App Paths\{exe}") as key:
                    path = winreg.QueryValue(key, None)
                    if path and os.path.exists(path.strip('"')):
                        return path.strip('"')
            except OSError:
                continue
        return None

    def run_target(self, target: str) -> None:
        """A path, folder or file opens like a double-click. Anything else runs as a command line."""
        path = target.strip().strip('"')
        try:
            if os.path.exists(path) or path.lower().startswith("shell:"):
                os.startfile(path)  # noqa: S606 - written by the PC owner in the pad editor
            else:
                subprocess.Popen(target.strip(), creationflags=0x00000008)  # DETACHED_PROCESS
        except OSError as exc:
            raise PlatformError(f"Could not start {target[:60]}") from exc

    # Volume mixer ---------------------------------------------------------

    def mixer(self) -> list[dict]:
        return self._audio_thread.submit(self._mixer_list).result(timeout=10)

    def mixer_set(self, session_id: str, volume: int | None = None, muted: bool | None = None) -> None:
        self._audio_thread.submit(self._mixer_set, session_id, volume, muted).result(timeout=10)

    @staticmethod
    def _sessions() -> dict[str, list]:
        """Audio sessions grouped by app, so the many Chrome or Discord processes become one slider."""
        try:
            from pycaw.pycaw import AudioUtilities
        except ImportError as exc:
            raise PlatformError("The volume mixer needs the pycaw package") from exc
        try:
            sessions = AudioUtilities.GetAllSessions()
        except Exception as exc:  # noqa: BLE001 - COMError when Windows has no sound output at all
            raise PlatformError("No sound output found on the PC") from exc
        groups: dict[str, list] = {}
        for s in sessions:
            if s.Process is None:
                key, name = "system", "System sounds"
            else:
                try:
                    exe = s.Process.name()
                except Exception:  # noqa: BLE001 - the process may have just ended
                    continue
                key, name = exe.lower(), Path(exe).stem
            groups.setdefault(key, [name, []])[1].append(s)
        return groups

    def _mixer_list(self) -> list[dict]:
        out = []
        for key, (name, sessions) in self._sessions().items():
            vol = sessions[0].SimpleAudioVolume
            out.append({"id": key, "name": name, "volume": round(vol.GetMasterVolume() * 100),
                        "muted": bool(vol.GetMute())})
        return sorted(out, key=lambda a: (a["id"] == "system", a["name"].lower()))

    def _mixer_set(self, session_id: str, volume: int | None, muted: bool | None) -> None:
        group = self._sessions().get(session_id)
        if not group:
            raise PlatformError("That app is no longer playing sound")
        for s in group[1]:
            vol = s.SimpleAudioVolume
            if volume is not None:
                vol.SetMasterVolume(volume / 100, None)
            if muted is not None:
                vol.SetMute(int(muted), None)

    def volume(self) -> dict:
        return self._audio_thread.submit(self._volume_get).result(timeout=10)

    def volume_set(self, volume: int | None = None, muted: bool | None = None) -> None:
        self._audio_thread.submit(self._volume_set, volume, muted).result(timeout=10)

    @staticmethod
    def _endpoint():
        """The default speakers' volume control, the same one as the taskbar volume."""
        try:
            from ctypes import POINTER, cast

            from comtypes import CLSCTX_ALL
            from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume
        except ImportError as exc:
            raise PlatformError("The PC volume needs the pycaw package") from exc
        try:
            device = AudioUtilities.GetSpeakers()
            endpoint = getattr(device, "EndpointVolume", None)  # newer pycaw wraps the device
            if endpoint is None:
                endpoint = cast(device.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None),
                                POINTER(IAudioEndpointVolume))
            return endpoint
        except Exception as exc:  # noqa: BLE001 - COMError when Windows has no sound output at all
            raise PlatformError("No sound output found on the PC") from exc

    def _volume_get(self) -> dict:
        ep = self._endpoint()
        return {"volume": round(ep.GetMasterVolumeLevelScalar() * 100), "muted": bool(ep.GetMute())}

    def _volume_set(self, volume: int | None, muted: bool | None) -> None:
        ep = self._endpoint()
        if volume is not None:
            ep.SetMasterVolumeLevelScalar(volume / 100, None)
        if muted is not None:
            ep.SetMute(int(muted), None)

    # Icons ----------------------------------------------------------------

    def app_icon(self, app_id: str) -> bytes | None:
        """Renders the Start menu icon through the shell, the same way Explorer does.

        Works for desktop and Store apps. Returns a 64x64 PNG or None.
        """
        if app_id in self._icons:
            return self._icons[app_id]
        # The shell needs a single-threaded COM apartment, while the media API needs the
        # multithreaded one. Icons run on their own thread so the two never share a thread.
        png = self._icon_thread.submit(self._render_icon, app_id).result(timeout=15)
        self._icons[app_id] = png
        return png

    def _render_icon(self, app_id: str) -> bytes | None:
        png = None
        try:
            if not getattr(self, "_icon_com_ready", False):
                ctypes.WinDLL("ole32").CoInitializeEx(None, 2)  # COINIT_APARTMENTTHREADED
                self._icon_com_ready = True
            shell32 = ctypes.WinDLL("shell32")
            shell32.SHCreateItemFromParsingName.argtypes = (
                wintypes.LPCWSTR, ctypes.c_void_p, ctypes.POINTER(GUID), ctypes.POINTER(ctypes.c_void_p))
            shell32.SHCreateItemFromParsingName.restype = ctypes.HRESULT
            item = ctypes.c_void_p()
            iid = GUID.from_uuid("bcc18b79-ba16-442f-80c4-8a59c30c463b")  # IShellItemImageFactory
            target = app_id[len(LNK_PREFIX):] if app_id.startswith(LNK_PREFIX) else "shell:AppsFolder\\" + app_id
            shell32.SHCreateItemFromParsingName(target, None, ctypes.byref(iid),
                                                ctypes.byref(item))
            vtable = ctypes.cast(item, ctypes.POINTER(ctypes.POINTER(ctypes.c_void_p))).contents
            get_image = ctypes.WINFUNCTYPE(ctypes.HRESULT, ctypes.c_void_p, SIZE, ctypes.c_int,
                                           ctypes.POINTER(wintypes.HBITMAP))(vtable[3])
            release = ctypes.WINFUNCTYPE(ctypes.c_ulong, ctypes.c_void_p)(vtable[2])
            hbm = wintypes.HBITMAP()
            try:
                get_image(item, SIZE(64, 64), 0x1 | 0x4, ctypes.byref(hbm))  # BIGGERSIZEOK | ICONONLY
            finally:
                release(item)
            try:
                png = self._hbitmap_png(hbm)
            finally:
                self.gdi32.DeleteObject(hbm)
        except (OSError, ValueError):
            png = None
        return png

    def _hbitmap_png(self, hbm) -> bytes | None:
        bm = BITMAP()
        if not self.gdi32.GetObjectW(hbm, ctypes.sizeof(BITMAP), ctypes.byref(bm)):
            return None
        width, height = bm.bmWidth, abs(bm.bmHeight)
        if not (0 < width <= 256 and 0 < height <= 256):
            return None
        info = BITMAPINFOHEADER(biSize=ctypes.sizeof(BITMAPINFOHEADER), biWidth=width, biHeight=-height,
                                biPlanes=1, biBitCount=32)
        buf = ctypes.create_string_buffer(width * height * 4)
        dc = self.user32.GetDC(None)
        try:
            if not self.gdi32.GetDIBits(dc, hbm, 0, height, buf, ctypes.byref(info), 0):
                return None
        finally:
            self.user32.ReleaseDC(None, dc)
        raw = buf.raw
        rgba = bytearray(len(raw))
        rgba[0::4], rgba[1::4], rgba[2::4], rgba[3::4] = raw[2::4], raw[1::4], raw[0::4], raw[3::4]
        if not any(rgba[3::4]):
            rgba[3::4] = b"\xff" * (width * height)  # bitmap had no alpha channel
        return encode_png(width, height, bytes(rgba), alpha=True)

    # Capture --------------------------------------------------------------

    def screenshot(self, path: Path) -> None:
        sm = self.user32.GetSystemMetrics
        left, top, width, height = sm(76), sm(77), sm(78), sm(79)
        screen = self.user32.GetDC(None)
        mem = self.gdi32.CreateCompatibleDC(screen)
        bmp = self.gdi32.CreateCompatibleBitmap(screen, width, height)
        old = self.gdi32.SelectObject(mem, bmp)
        try:
            if not self.gdi32.BitBlt(mem, 0, 0, width, height, screen, left, top, 0x00CC0020 | 0x40000000):
                raise PlatformError("Screen capture failed")
            info = BITMAPINFOHEADER(biSize=ctypes.sizeof(BITMAPINFOHEADER), biWidth=width,
                                    biHeight=-height, biPlanes=1, biBitCount=32)
            buf = ctypes.create_string_buffer(width * height * 4)
            self.gdi32.GetDIBits(mem, bmp, 0, height, buf, ctypes.byref(info), 0)
        finally:
            self.gdi32.SelectObject(mem, old)
            self.gdi32.DeleteObject(bmp)
            self.gdi32.DeleteDC(mem)
            self.user32.ReleaseDC(None, screen)
        raw = buf.raw
        rgb = bytearray(width * height * 3)
        rgb[0::3], rgb[1::3], rgb[2::3] = raw[2::4], raw[1::4], raw[0::4]
        write_png(path, width, height, bytes(rgb))

    def recording_command(self, path: Path) -> list[str]:
        return ["ffmpeg", "-loglevel", "error", "-f", "gdigrab", "-framerate", "30", "-i", "desktop",
                "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", str(path)]

    def start_recording(self, path: Path) -> None:
        try:
            super().start_recording(path)
        except PlatformError as exc:
            if "not installed" in str(exc):
                raise PlatformError("Install ffmpeg to record: winget install ffmpeg") from exc
            raise

    def signal_recorder_stop(self, proc: subprocess.Popen) -> None:
        try:
            proc.communicate(b"q", timeout=15)
        except (subprocess.TimeoutExpired, OSError):
            proc.terminate()

    # The focused text box, read through UI Automation like a screen reader ----

    def _uia(self):
        """One UI Automation client per thread, since COM objects belong to the thread that made them."""
        local = self.__dict__.setdefault("_uia_local", threading.local())
        if getattr(local, "client", None) is None:
            import comtypes
            import comtypes.client

            try:
                comtypes.CoInitializeEx()
            except OSError:
                pass  # COM is already set up on this thread
            mod = comtypes.client.GetModule("UIAutomationCore.dll")
            local.mod = mod
            local.client = comtypes.client.CreateObject(mod.CUIAutomation, interface=mod.IUIAutomation)
        return local.mod, local.client

    def _text_pattern(self, mod, el):
        found = el.GetCurrentPattern(UIA_TEXT_PATTERN)
        return found.QueryInterface(mod.IUIAutomationTextPattern) if found else None

    def _suggestion(self, pattern, doc) -> str:
        """The part a browser filled in and selected after what you typed, or "" when there is none."""
        from ..typesync import MAX_TEXT

        sel = pattern.GetSelection()
        if not sel or sel.Length != 1:
            return ""
        r = sel.GetElement(0)
        # Selected up to the end of the box, but not from its start, which would be Select all.
        if r.CompareEndpoints(UIA_END, doc, UIA_END) != 0 or r.CompareEndpoints(UIA_START, doc, UIA_START) == 0:
            return ""
        return r.GetText(MAX_TEXT * 2) or ""

    def read_field(self) -> dict | None:
        from ..typesync import MAX_TEXT, normalize, pick_text

        mod, ua = self._uia()
        el = ua.GetFocusedElement()
        if not el or el.CurrentControlType not in TEXT_CONTROLS:
            return None
        # The app's name only. The box's own name is often its gray hint, which reads badly on the phone.
        app = (self.foreground().get("app") or "")
        if app.lower().endswith(".exe"):
            app = app[:-4]
        label = app[:1].upper() + app[1:]
        if el.CurrentIsPassword:
            return {"text": None, "name": label, "password": True, "can_select": False}
        value = el.GetCurrentPattern(UIA_VALUE_PATTERN)
        if not value:
            return None
        value = value.QueryInterface(mod.IUIAutomationValuePattern)
        if value.CurrentIsReadOnly:
            return None  # a web page or a read-only box: not a place to type
        doc = suggestion = None
        pattern = self._text_pattern(mod, el)
        if pattern:
            whole = pattern.DocumentRange
            doc = normalize(whole.GetText(MAX_TEXT * 2) or "")
            suggestion = normalize(self._suggestion(pattern, whole))
        hints = tuple(x.strip() for x in (el.CurrentName or "", el.CurrentHelpText or "") if x.strip())
        text, can_select = pick_text(normalize(value.CurrentValue or ""), doc, hints, suggestion or "")
        return {"text": text, "name": label, "password": False, "can_select": can_select}

    def replace_text(self, start: int, end: int, text: str) -> bool:
        from ..typesync import MAX_TEXT, normalize, raw_index

        mod, ua = self._uia()
        el = ua.GetFocusedElement()
        pattern = self._text_pattern(mod, el) if el else None
        if not pattern:
            return False
        doc = pattern.DocumentRange
        raw = doc.GetText(MAX_TEXT * 2) or ""
        a, b = raw_index(raw, start), raw_index(raw, end)
        # A filled-in address after the typed text goes with an edit at the end, as typing over it does.
        tail = self._suggestion(pattern, doc)
        if tail and raw.endswith(tail) and end == len(normalize(raw[: len(raw) - len(tail)])):
            b = len(raw)
        r = doc.Clone()
        r.MoveEndpointByRange(UIA_END, r, UIA_START)  # an empty range at the start of the box
        r.MoveEndpointByUnit(UIA_END, UIA_CHARACTER, b)
        r.MoveEndpointByUnit(UIA_START, UIA_CHARACTER, a)
        r.Select()
        if text:
            self.type_lines(text)  # typing replaces the selection
        elif b > a:
            self.key("backspace", [])
        return True

    # Input ----------------------------------------------------------------

    def type_text(self, text: str) -> None:
        events = []
        for ch in text:
            if ch == "\n":
                events += [_key_input(VK["enter"]), _key_input(VK["enter"], flags=KEYEVENTF_KEYUP)]
                continue
            data = ch.encode("utf-16-le")
            for i in range(0, len(data), 2):
                unit = int.from_bytes(data[i : i + 2], "little")
                events += [_key_input(scan=unit, flags=KEYEVENTF_UNICODE),
                           _key_input(scan=unit, flags=KEYEVENTF_UNICODE | KEYEVENTF_KEYUP)]
        if events:
            self._send(*events)

    def key(self, key: str, mods: list[str]) -> None:
        if key not in KEYS or any(m not in MODIFIERS for m in mods):
            raise PlatformError("Unknown key")
        down = [_key_input(VK[m]) for m in mods] + [_key_input(VK[key])]
        up = [_key_input(VK[key], flags=KEYEVENTF_KEYUP)] + [
            _key_input(VK[m], flags=KEYEVENTF_KEYUP) for m in reversed(mods)
        ]
        self._send(*down, *up)

    def mouse_move(self, dx: int, dy: int) -> None:
        self._send(_mouse_input(dx, dy, flags=MOUSEEVENTF_MOVE))

    def mouse_button(self, button: str, action: str) -> None:
        if button not in MOUSE_BUTTONS:
            raise PlatformError("Unknown button")
        down, up = BUTTON_FLAGS[button]
        if action == "down":
            self._send(_mouse_input(flags=down))
        elif action == "up":
            self._send(_mouse_input(flags=up))
        else:
            self._send(_mouse_input(flags=down), _mouse_input(flags=up))

    def scroll(self, dx: int, dy: int) -> None:
        events = []
        if dy:
            events.append(_mouse_input(data=dy * 40, flags=MOUSEEVENTF_WHEEL))
        if dx:
            events.append(_mouse_input(data=dx * 40, flags=MOUSEEVENTF_HWHEEL))
        if events:
            self._send(*events)
