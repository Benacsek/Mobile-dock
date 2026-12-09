"""Two-way Type: the phone's Type box and the text box in focus on the PC stay the same.

While a phone has Type open, one thread reads the focused text box 5 times a second and sends its text when it
changes. The phone sends its edits as "replace these characters with this text", based on the text it last saw.
If the PC text changed in the meantime, the edit is refused and the phone gets the PC text instead: the PC wins.

Password boxes are never read, and the text is never saved or logged.
"""

from __future__ import annotations

import logging
import queue
import threading
from concurrent.futures import Future
from typing import Callable

log = logging.getLogger(__name__)

POLL = 0.2
MAX_TEXT = 2000

# How the phone can work with the focused box.
BOTH = "both"  # the phone shows the PC text and edits it in place
ONE = "one"  # the phone types, but cannot read the box back
HIDDEN = "hidden"  # a password box: typing works, its text is never read
NONE = "none"  # no text box has focus on the PC


def state_of(field: dict | None) -> dict:
    """Turns what the platform read into what the phone sees."""
    if field is None:
        return {"sync": NONE, "text": "", "field": ""}
    name = str(field.get("name", ""))[:60]
    if field.get("password"):
        return {"sync": HIDDEN, "text": "", "field": name}
    text = field.get("text")
    if text is None or not field.get("can_select") or len(text) > MAX_TEXT:
        return {"sync": ONE, "text": "", "field": name}
    return {"sync": BOTH, "text": text, "field": name}


def normalize(raw: str) -> str:
    """Line breaks as the phone has them: Windows boxes may use \\r\\n or \\r."""
    return raw.replace("\r\n", "\n").replace("\r", "\n")


def raw_index(raw: str, index: int) -> int:
    """Where character index of the normalized text sits in the raw text, where \\r\\n is two characters."""
    seen = i = 0
    while i < len(raw) and seen < index:
        i += 2 if raw.startswith("\r\n", i) else 1
        seen += 1
    return i


def valid_edit(base: str, start: int, end: int, text: str) -> bool:
    return 0 <= start <= end <= len(base) and len(text) <= MAX_TEXT


class TypeSync:
    def __init__(self, platform, send: Callable[[object, dict], None]):
        self.platform = platform
        self._send = send
        self._watchers: list = []
        self._lock = threading.Lock()
        self._jobs: queue.Queue = queue.Queue()
        self._thread: threading.Thread | None = None
        self._last: dict | None = None

    # Called from sessions ---------------------------------------------------

    def watch(self, session, on: bool) -> dict:
        """Starts or stops sending the focused box to a phone. Returns the box as it is now."""
        with self._lock:
            if on and session not in self._watchers:
                self._watchers.append(session)
            if not on and session in self._watchers:
                self._watchers.remove(session)
        if not on:
            return {}
        return self._call(self._fresh)

    def forget(self, session) -> None:
        """A phone disconnected."""
        with self._lock:
            if session in self._watchers:
                self._watchers.remove(session)

    def state(self) -> dict:
        return self._call(self._fresh)

    def edit(self, start: int, end: int, text: str, base: str) -> dict:
        """Replaces base[start:end] with text in the focused box, if the box still holds base."""
        return self._call(lambda: self._edit(start, end, text, base))

    # The sync thread ------------------------------------------------------

    def _call(self, fn):
        if self._thread is None:
            with self._lock:
                if self._thread is None:
                    self._thread = threading.Thread(target=self._run, daemon=True, name="typesync")
                    self._thread.start()
        done: Future = Future()
        self._jobs.put((fn, done))
        return done.result(timeout=5)

    def _run(self) -> None:
        while True:
            try:
                fn, done = self._jobs.get(timeout=POLL)
            except queue.Empty:
                with self._lock:
                    watching = bool(self._watchers)
                if watching:
                    self._poll()
                continue
            try:
                done.set_result(fn())
            except Exception as exc:  # noqa: BLE001 - the caller gets the error, the thread lives on
                done.set_exception(exc)

    def _read(self) -> dict:
        try:
            return state_of(self.platform.read_field())
        except Exception:  # noqa: BLE001 - an app that breaks UI Automation must not stop the sync
            log.debug("reading the focused box failed", exc_info=True)
            return state_of(None)

    def _fresh(self) -> dict:
        self._last = self._read()
        return dict(self._last)

    def _poll(self) -> None:
        now = self._read()
        if now == self._last:
            return
        self._last = now
        with self._lock:
            watchers = list(self._watchers)
        for s in watchers:
            try:
                self._send(s, {"t": "event", "e": "type", **now})
            except OSError:
                self.forget(s)

    def _edit(self, start: int, end: int, text: str, base: str) -> dict:
        now = self._read()
        if now["sync"] != BOTH or now["text"] != base or not valid_edit(base, start, end, text):
            self._last = now
            return {"applied": False, **now}
        if not self.platform.replace_text(start, end, text):
            self._last = now
            return {"applied": False, **now}
        # The keys are queued, so the box may not show them yet. Expect the result. If the app changes it,
        # such as an emoji picker, the next read sends the real text.
        self._last = {**now, "text": base[:start] + text + base[end:]}
        return {"applied": True, **self._last}
