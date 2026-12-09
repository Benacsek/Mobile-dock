import sys
import time
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from mobiledock_host.platforms.base import Platform  # noqa: E402
from mobiledock_host.typesync import (  # noqa: E402
    BOTH, HIDDEN, MAX_TEXT, NONE, ONE, TypeSync, normalize, pick_text, raw_index, state_of,
)


class Box:
    """A fake text box on the PC: it applies replacements the way selecting and typing would."""

    def __init__(self, text="", can_select=True, password=False):
        self.text, self.can_select, self.password = text, can_select, password
        self.replaced = []

    def read_field(self):
        return {"text": self.text, "name": "Chat, Message", "password": self.password,
                "can_select": self.can_select}

    def replace_text(self, start, end, text):
        self.replaced.append((start, end, text))
        self.text = self.text[:start] + text + self.text[end:]
        return True


class Phone:
    def __init__(self):
        self.got = []

    def send(self, obj):
        self.got.append(obj)


def sync_for(box):
    return TypeSync(box, lambda session, obj: session.send(obj))


def test_state_rules():
    assert state_of(None)["sync"] == NONE
    hidden = state_of({"text": "secret", "name": "Login", "password": True, "can_select": True})
    assert hidden == {"sync": HIDDEN, "text": "", "field": "Login"}  # a password never leaves the PC
    assert state_of({"text": None, "name": "", "password": False, "can_select": False})["sync"] == ONE
    assert state_of({"text": "x" * (MAX_TEXT + 1), "name": "", "password": False, "can_select": True})["sync"] == ONE
    assert state_of({"text": "hi", "name": "Chat", "password": False, "can_select": True}) == {
        "sync": BOTH, "text": "hi", "field": "Chat"}


def test_edit_replaces_in_place():
    box = Box("Hello world")
    r = sync_for(box).edit(6, 11, "there", "Hello world")
    assert r["applied"] and r["text"] == "Hello there"
    assert box.replaced == [(6, 11, "there")]


def test_pc_wins_when_it_changed_first():
    box = Box("Hello")
    r = sync_for(box).edit(5, 5, "!", "Hell")  # the phone did not see the last letter
    assert not r["applied"] and r["text"] == "Hello"
    assert box.replaced == []


def test_bad_ranges_and_password_boxes_refused():
    s = sync_for(Box("abc"))
    assert not s.edit(2, 9, "x", "abc")["applied"]
    assert not s.edit(2, 1, "x", "abc")["applied"]
    secret = Box("pw", password=True)
    r = sync_for(secret).edit(0, 0, "x", "")
    assert not r["applied"] and r["text"] == "" and secret.replaced == []


def test_watchers_get_changes_once():
    box, phone, other = Box("a"), Phone(), Phone()
    s = sync_for(box)
    assert s.watch(phone, True)["text"] == "a"
    box.text = "ab"  # edited on the PC
    time.sleep(0.6)
    events = [e for e in phone.got if e.get("e") == "type"]
    assert [e["text"] for e in events] == ["ab"]
    assert other.got == []
    s.watch(phone, False)
    box.text = "abc"
    time.sleep(0.5)
    assert len([e for e in phone.got if e.get("e") == "type"]) == 1


def test_own_edit_is_not_echoed():
    box, phone = Box(""), Phone()
    s = sync_for(box)
    s.watch(phone, True)
    s.edit(0, 0, "hi", "")
    time.sleep(0.5)
    assert [e for e in phone.got if e.get("e") == "type"] == []


def test_gray_hint_of_an_empty_box_is_not_text():
    # Spotify's empty search box reads as its hint through the text pattern. Its value is empty.
    hint = "What do you want to play?"
    assert pick_text("", hint, (hint,), "") == ("", True)
    assert pick_text("lofi", "lofi", (hint,), "") == ("lofi", True)


def test_filled_in_address_is_left_out():
    # Typed "yo", the browser added "utube.com" and selected it.
    assert pick_text("youtube.com", "youtube.com", (), "utube.com") == ("yo", True)


def test_firefox_object_characters_make_it_one_way():
    assert pick_text("", "\ufffc", ("Search",), "") == ("", False)
    assert pick_text("\ufffcx", "\ufffcx", (), "") == (None, False)


def test_chat_box_with_text_but_no_value():
    assert pick_text("", "hello", ("Message #general",), "") == ("hello", True)
    assert pick_text("", "Message #general", ("Message #general",), "") == ("", True)


def test_line_breaks():
    assert normalize("a\r\nb\rc") == "a\nb\nc"
    raw = "ab\r\ncd"
    assert raw_index(raw, 0) == 0
    assert raw_index(raw, 3) == 4  # "c" comes after the two-character line break
    assert raw_index(raw, 5) == 6


def test_type_lines_uses_shift_enter():
    calls = []

    class Keys(Platform):
        def type_text(self, text):
            calls.append(("text", text))

        def key(self, key, mods):
            calls.append(("key", key, mods))

    Keys.__abstractmethods__ = frozenset()
    Keys.type_lines(Keys.__new__(Keys), "hi\nyou")
    assert calls == [("text", "hi"), ("key", "enter", ["shift"]), ("text", "you")]


@pytest.mark.skipif(sys.platform != "win32", reason="Windows only")
def test_windows_ui_automation_loads():
    from mobiledock_host.platforms import get_platform

    pf = get_platform()
    mod, client = pf._uia()
    assert client is not None
    try:
        pf.read_field()  # no desktop on the test machine, but it must not crash on missing pieces
    except Exception as exc:  # noqa: BLE001
        assert "COMError" in type(exc).__name__ or isinstance(exc, OSError)
