import queue
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

tk = pytest.importorskip("tkinter")


@pytest.fixture(autouse=True)
def free_windows_on_this_thread():
    """Frees each test's window objects here, on the main thread.

    Left for later, Python may free a Tk variable on another thread, such as the audio thread. Tk then
    waits for the main thread, which may be waiting for that thread: both stop. The app never hits this,
    because its main thread always runs the window loop.
    """
    import gc

    yield
    gc.collect()


def test_window_builds(tmp_path, monkeypatch):
    """Builds the real window. Catches theme or layout errors that only Tk reports."""
    from test_server import FakePlatform
    from mobiledock_host.config import Config
    from mobiledock_host.server import DockServer

    try:
        root = tk.Tk()
        root.destroy()
    except tk.TclError as exc:
        pytest.skip(f"no display: {exc}")
    from mobiledock_host.gui import App

    config = Config(tmp_path / "config.json")
    config.data.update(port=0, discovery=False)
    server = DockServer(config, FakePlatform())

    class FakeUpdater:
        status = "Up to date"

    tray = FakeTray()
    app = App(server, queue.Queue(), updater=FakeUpdater(), tray=tray)
    app.start_pairing()
    assert all(box.cget("text").isdigit() for box in app.pin_boxes)
    app.show_connection([{"id": "x", "name": "Test phone", "since": 0, "via": "USB"}])
    assert "Test phone" in app.pill_text.cget("text")
    app.show_connection([])
    for i in range(len(app.TABS)):
        app.show_tab(i)
    app.edit_pads(1)
    win = app.edit_search()
    app.root.update()
    state = win.edit_state
    state["new"]()
    state["set_icon"]({"kind": "file"}, _png())
    state["save"]()
    assert app.server.search_presets()[-1]["icon"] == {"kind": "file"}
    assert app.server.config.data["search_icons"][app.server.search_presets()[-1]["id"]]
    _check_home(app)
    app.refresh_search()
    assert app.search_rows.winfo_children()
    app.copy_diagnostics()
    assert "Mobile Dock host" in app.root.clipboard_get()
    app.whats_new()  # first run only remembers the version
    app.root.geometry("560x420")  # smallest size: pages must still build and scroll
    app.root.update()
    app.add_apps()
    app.edit_pads()
    import time

    for _ in range(50):  # let the app list thread finish and hand its result to the Tk thread
        app.poll_events()
        app.root.update()
        time.sleep(0.05)
    # Appearance rebuilds the whole window in light, then dark, then back to automatic.
    from mobiledock_host import gui

    app.set_theme(1)
    assert gui.BG == "#F2F2F7" and not gui.DARK and app.server.config.data["theme"] == 1
    assert app.tab == len(app.TABS) - 1  # still on Settings
    app.set_theme(2)
    assert gui.BG == "#1C1C1E" and gui.DARK
    app.set_theme(0)
    app.root.update()
    _check_background(app, tray, monkeypatch)


def _check_home(app):
    """Edits Home from the window. The server keeps each change, so the phone gets it."""
    import types

    def tiles(page=0):
        return app.server.get_deck()["pages"][page]["tiles"]

    app.show_tab(app.TABS.index("Home"))
    app.root.update()
    start = len(tiles())
    win = app.add_tile()
    win.pick("Shortcut")
    win.add()  # no name or keys: it says why and adds nothing
    assert len(tiles()) == start and win.winfo_exists()
    win.pick("PC action")
    win.add()
    assert tiles()[-1] == {"type": "action", "action": "lock", "size": "1x1"} and not win.winfo_exists()
    assert app.add_home_tiles([{"type": "keys", "label": "Bad", "keys": "Ctrl+Nope"}])  # the reason it failed
    assert len(tiles()) == start + 1
    win = app.add_tile()
    win.pick("App shortcuts")
    win.add()
    assert tiles()[-1]["type"] == "context"
    win = app.add_tile()
    win.pick("Volume")
    win.destroy()

    app.root.update()
    app._click_home(types.SimpleNamespace(x=5, y=5))  # the first tile, Now Playing
    assert app.home_sel == 0
    app.resize_home_tile()
    assert tiles()[0]["size"] == "2x1"  # 3x2 wraps around to the smallest size
    app.move_home_tile(1)
    assert tiles()[1]["media"] == "now" and app.home_sel == 1
    pages = len(app.server.get_deck()["pages"])
    app.home_tile_to_next_page()
    assert app.home_page == 1 and tiles(1)[-1]["media"] == "now"
    app.remove_home_tile()
    assert all(t.get("media") != "now" for p in range(pages) for t in tiles(p))
    app.add_home_page()
    assert len(app.server.get_deck()["pages"]) == pages + 1 and app.home_page == pages
    app.remove_home_page(ask=False)
    assert len(app.server.get_deck()["pages"]) == pages

    # A phone changes Home: the window redraws when the event arrives.
    app.pick_home_page(0)
    deck = app.server.get_deck()
    deck["pages"][0]["tiles"].append({"type": "stat", "stat": "cpu"})
    app.server.set_deck(deck)
    app.events.put(("deck", ""))
    app.poll_events()
    assert app.home_tiles()[-1]["stat"] == "cpu"


class FakeTray:
    added = True

    def __init__(self):
        self.said = []

    def notify(self, title, text):
        self.said.append((title, text))


def _check_background(app, tray, monkeypatch):
    """Closing hides the window and the server keeps running. Show, PIN, notes, minimize and quit.

    It reuses the window of test_window_builds: the Windows runner often fails to start Tk a second time
    in one test run. The app itself only ever starts one.
    """
    import types

    from mobiledock_host import __version__

    app.server.config.data["seen_version"] = "0.0.1"
    app.server.start()
    try:
        app.show()
        app.root.update()
        app.close_window()
        app.root.update()
        assert app.hidden and app.root.state() == "withdrawn"
        assert not app.server._stop.is_set()  # still serving the phone
        assert tray.said and "still running" in tray.said[0][0]
        app.close_window()
        assert len(tray.said) == 1  # the notice shows once
        app.events.put(("info", "USB ready"))
        app.poll_events()
        assert tray.said[-1] == ("Mobile Dock", "USB ready")  # no popup while hidden

        ran = []
        app.later(lambda: 1 / 0)
        app.later(lambda: ran.append(1))
        app.poll_events()
        assert ran  # a failed call does not stop the loop the tray relies on

        # Release notes wait until the window opens.
        monkeypatch.setitem(sys.modules, "mobiledock_host._notes", types.SimpleNamespace(NOTES="New things"))
        shown = []
        monkeypatch.setattr("mobiledock_host.gui.messagebox.showinfo", lambda *a, **k: shown.append(a))
        app.whats_new()
        assert not shown and app.notes_waiting and __version__ in tray.said[-1][0]
        app.show()
        app.root.update()
        assert not app.hidden and app.root.state() == "normal"
        assert shown and shown[0][1] == "New things"

        app.pair_and_show()
        assert app.server.pairing.current()

        # With no tray icon on Windows there would be no way back, so the window only minimizes.
        app.tray = None
        monkeypatch.setattr(sys, "platform", "win32")
        app.close_window()
        monkeypatch.undo()
        assert not app.hidden

        # With Keep running off, the X quits.
        app.flip_keep_running()
        assert app.server.config.data["close_to_tray"] is False
        app.close_window()
        with pytest.raises(tk.TclError):
            app.root.winfo_exists()
    finally:
        app.server.stop()
        try:
            app.root.destroy()
        except tk.TclError:
            pass


def _png():
    import io

    from PIL import Image

    out = io.BytesIO()
    Image.new("RGBA", (64, 64), (0, 128, 255, 255)).save(out, "PNG")
    return out.getvalue()
