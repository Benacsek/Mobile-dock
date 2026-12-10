import os
import socket
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from mobiledock_host import protocol as p  # noqa: E402
from mobiledock_host.config import Config  # noqa: E402
from mobiledock_host.platforms.base import Platform, PlatformError  # noqa: E402
from mobiledock_host.server import DockServer  # noqa: E402


class FakePlatform(Platform):
    name = "fake"

    def __init__(self):
        super().__init__()
        self.calls = []

    def list_apps(self):
        return [{"id": "firefox.desktop", "name": "Firefox"}, {"id": "code.desktop", "name": "Code"}]

    def launch(self, app_id):
        self.calls.append(("launch", app_id))

    def media(self, action):
        self.calls.append(("media", action))

    def mouse_move(self, dx, dy):
        self.calls.append(("move", dx, dy))

    def type_text(self, text):
        self.calls.append(("text", text))


@pytest.fixture
def server(tmp_path):
    config = Config(tmp_path / "config.json")
    config.data["port"] = 0
    config.data["discovery"] = False
    srv = DockServer(config, FakePlatform())
    srv.start()
    yield srv
    srv.stop()


def connect(server):
    sock = socket.create_connection(("127.0.0.1", server.port), timeout=5)
    return sock


def pair(server, pin):
    sock = connect(server)
    spake = p.Spake2(pin, "client")
    p.send_frame(sock, p.encode_json({"v": 1, "t": "pair", "name": "Test phone", "X": format(spake.public, "x")}))
    reply = p.decode_json(p.recv_frame(sock))
    if reply["t"] != "pair_r":
        return sock, reply
    keys = spake.finish(int(reply["Y"], 16))
    p.send_frame(sock, p.encode_json({"t": "pair_c", "c": keys.client_confirm.hex()}))
    reply = p.decode_json(p.recv_frame(sock))
    if reply["t"] != "pair_ok":
        return sock, reply
    assert bytes.fromhex(reply["c"]) == keys.server_confirm
    channel = p.SecureChannel(sock, keys.session, "client")
    return channel, channel.recv()


def reconnect(server, device_id, secret):
    sock = connect(server)
    nc = os.urandom(32)
    p.send_frame(sock, p.encode_json({"v": 1, "t": "hello", "nc": nc.hex()}))
    challenge = p.decode_json(p.recv_frame(sock))
    client_mac, server_mac, session = p.reconnect_keys(secret, device_id, nc, bytes.fromhex(challenge["ns"]))
    p.send_frame(sock, p.encode_json({"t": "auth", "device_id": device_id, "mac": client_mac.hex()}))
    reply = p.decode_json(p.recv_frame(sock))
    if reply["t"] != "auth_ok":
        return None, reply
    assert bytes.fromhex(reply["mac"]) == server_mac
    return p.SecureChannel(sock, session, "client"), reply


def call(channel, cmd, req_id=1, **kw):
    channel.send({"id": req_id, "t": cmd, **kw})
    return channel.recv()


def test_spake2_agrees_and_rejects_wrong_pin():
    a, b = p.Spake2("123456", "client"), p.Spake2("123456", "server")
    ka, kb = a.finish(b.public), b.finish(a.public)
    assert ka.session == kb.session and ka.client_confirm == kb.client_confirm
    c = p.Spake2("654321", "server")
    assert a.finish(c.public).client_confirm != c.finish(a.public).client_confirm


def test_invalid_elements_rejected():
    s = p.Spake2("1", "server")
    for bad in (0, 1, p.P - 1, p.P, p.P + 5):
        with pytest.raises(p.ProtocolError):
            s.finish(bad)


def test_pairing_requires_active_pin(server):
    _, reply = pair(server, "000000")
    assert reply["code"] == "not_pairing"


def test_wrong_pin_then_pin_dies(server):
    pin = server.pairing.start()
    wrong = f"{(int(pin) + 1) % 1_000_000:06d}"
    for _ in range(5):
        _, reply = pair(server, wrong)
        assert reply["code"] in ("bad_pin", "not_pairing")
    assert server.pairing.current() is None


def test_full_flow(server):
    pin = server.pairing.start()
    channel, paired = pair(server, pin)
    assert paired["t"] == "paired" and len(bytes.fromhex(paired["secret"])) == 32
    assert server.pairing.current() is None  # PIN is single use

    resp = call(channel, "apps.pin", app="firefox.desktop")
    assert resp["ok"] and resp["apps"][0]["name"] == "Firefox"
    assert not call(channel, "apps.pin", 2, app="rm -rf /")["ok"]
    assert call(channel, "apps.launch", 3, app="firefox.desktop")["ok"]
    assert not call(channel, "apps.launch", 4, app="/bin/sh")["ok"]
    channel.send({"t": "mouse.move", "dx": 99999, "dy": -3})
    assert call(channel, "ping", 5)["ok"]
    assert ("move", 2000, -3) in server.platform.calls
    channel.sock.close()

    channel2, _ = reconnect(server, paired["device_id"], bytes.fromhex(paired["secret"]))
    assert call(channel2, "apps.pinned")["apps"][0]["id"] == "firefox.desktop"
    channel2.sock.close()

    _, reply = reconnect(server, paired["device_id"], os.urandom(32))
    assert reply["code"] == "auth_failed"

    server.revoke(paired["device_id"])
    _, reply = reconnect(server, paired["device_id"], bytes.fromhex(paired["secret"]))
    assert reply["code"] == "auth_failed"


def test_tampered_frame_rejected(server):
    pin = server.pairing.start()
    channel, _ = pair(server, pin)
    # A skipped or replayed sequence number must kill the session.
    channel._tx_seq = 5
    channel.send({"id": 1, "t": "ping"})
    channel.sock.settimeout(3)
    with pytest.raises((ConnectionError, OSError)):
        channel.recv()


def test_pin_change_notifies_other_phones(server):
    a, _ = pair(server, server.pairing.start())
    b, _ = pair(server, server.pairing.start())
    assert call(a, "apps.pin", app="code.desktop")["ok"]
    b.sock.settimeout(3)
    assert b.recv() == {"t": "event", "e": "apps"}


def test_pads_parse_and_run(server):
    from mobiledock_host import pads

    assert pads.parse("Ctrl+Shift+G") == [{"key": "g", "mods": ["ctrl", "shift"]}]
    assert pads.parse("Win+Left, Enter")[1] == {"key": "enter", "mods": []}
    assert pads.parse("Ctrl+grave")[0]["key"] == "grave"
    for bad in ("Hyper+X", "Ctrl+Nope", ""):
        with pytest.raises(ValueError):
            pads.parse(bad)
    assert pads.match(pads.defaults(), "Figma.exe") == "figma"
    assert pads.match(pads.defaults(), "notepad.exe") == "windows"

    keys = []
    server.platform.key = lambda k, m: keys.append((k, tuple(m)))
    channel, _ = pair(server, server.pairing.start())
    listed = call(channel, "pads.list")
    figma = next(p for p in listed["pads"] if p["id"] == "figma")
    index = [t["label"] for t in figma["tiles"]].index("Group")
    assert call(channel, "pad.run", 2, pad="figma", index=index)["ok"]
    assert keys == [("g", ("ctrl",))]
    assert not call(channel, "pad.run", 3, pad="figma", index=999)["ok"]


def test_file_upload_to_downloads(server, tmp_path):
    import base64
    import hashlib

    server.config.data["downloads_dir"] = str(tmp_path / "dl")
    channel, _ = pair(server, server.pairing.start())
    data = b"hello from the phone" * 1000
    assert call(channel, "file.begin", 1, name="../../evil/notes.txt", size=len(data), mode="downloads")["ok"]
    assert call(channel, "file.chunk", 2, data=base64.b64encode(data[:7000]).decode())["got"] == 7000
    call(channel, "file.chunk", 3, data=base64.b64encode(data[7000:]).decode())
    done = call(channel, "file.end", 4, sha256=hashlib.sha256(data).hexdigest())
    assert done["ok"] and Path(done["where"]).name == "notes.txt"
    assert Path(done["where"]).parent == tmp_path / "dl" and Path(done["where"]).read_bytes() == data

    assert call(channel, "file.begin", 5, name="x.bin", size=10, mode="downloads")["ok"]
    assert not call(channel, "file.chunk", 6, data=base64.b64encode(b"0" * 11).decode())["ok"]  # oversize
    assert not call(channel, "file.begin", 7, name="big", size=10**10, mode="downloads")["ok"]


def test_safe_names():
    from mobiledock_host.server import safe_name

    assert safe_name("C:\\Windows\\system32\\x.dll") == "x.dll"
    assert safe_name("CON.txt") == "file-from-phone"
    assert safe_name("..") == "file-from-phone"
    assert safe_name('a<b>:"c".png') == "abc.png"


def test_perf_and_boot_id(server):
    channel, paired = pair(server, server.pairing.start())
    assert paired["boot"] == server.boot
    first = call(channel, "perf")
    assert first["ok"]


def test_only_local_networks():
    from mobiledock_host.server import is_local

    for ip in ("192.168.1.5", "10.0.0.2", "172.16.4.4", "127.0.0.1", "169.254.1.1", "100.100.1.1", "::1",
               "fe80::1", "::ffff:192.168.1.9"):
        assert is_local(ip), ip
    for ip in ("8.8.8.8", "1.1.1.1", "2001:4860:4860::8888", "nonsense"):
        assert not is_local(ip), ip


def test_discovery_rate_limit(server):
    assert all(server._reply_ok("192.168.1.50") for _ in range(5))
    assert not server._reply_ok("192.168.1.50")


def test_system_controls_and_update_status(server):
    called = []
    server.platform.system = lambda action: called.append(action)
    channel, paired = pair(server, server.pairing.start())
    assert "version" in paired
    assert call(channel, "system", 1, action="lock")["ok"]
    assert call(channel, "system", 2, action="shutdown")["ok"]
    assert not call(channel, "system", 4, action="restart")["ok"]
    assert called == ["lock", "shutdown"]
    status = call(channel, "update.status", 3)
    assert status["ok"] and "pc_version" in status


def test_tile_actions_parse_and_run(server):
    from mobiledock_host import pads

    steps = pads.parse_action("open https://figma.com | wait 9 | type Hi there | Ctrl+K, Enter")
    assert [s["do"] for s in steps] == ["open", "wait", "type", "keys"]
    assert steps[1]["seconds"] == 5.0  # waits are capped
    assert steps[3]["keys"][1] == {"key": "enter", "mods": []}
    for bad in ("open javascript:alert(1)", "open file:///etc/passwd", "run", "wait soon", "Hyper+X"):
        with pytest.raises(ValueError):
            pads.parse_action(bad)

    done = []
    server.platform.open_url = lambda url: done.append(("open", url))
    server.platform.run_target = lambda t: done.append(("run", t))
    server.platform.type_text = lambda t: done.append(("type", t))
    server.platform.key = lambda k, m: done.append(("key", k, tuple(m)))
    server.config.data["pads"] = pads.validate([{"id": "mine", "name": "Mine", "apps": [], "tiles": [
        {"label": "Mail", "keys": "open https://mail.example.com | run notepad.exe | type Hello | Ctrl+K"}]}])
    channel, _ = pair(server, server.pairing.start())
    assert call(channel, "pad.run", 1, pad="mine", index=0)["ok"]
    assert done == [("open", "https://mail.example.com"), ("run", "notepad.exe"), ("type", "Hello"),
                    ("key", "k", ("ctrl",))]


def test_mixer_clipboard_and_host_info(server):
    server.platform.mixer = lambda: [{"id": "spotify.exe", "name": "Spotify", "volume": 40, "muted": False}]
    calls = []
    server.platform.mixer_set = lambda i, v, m: calls.append((i, v, m))
    clip = {}
    server.platform.set_clipboard_text = lambda t: clip.update(text=t)
    server.platform.get_clipboard_text = lambda: clip.get("text", "")
    server.platform.mac_address = lambda ip: "aa:bb:cc:dd:ee:ff"
    channel, _ = pair(server, server.pairing.start())
    assert call(channel, "mixer.list", 1)["apps"][0]["name"] == "Spotify"
    assert call(channel, "mixer.set", 2, id="spotify.exe", volume=250)["ok"]
    assert calls == [("spotify.exe", 100, None)]  # volume is clamped
    assert call(channel, "clipboard.set_text", 3, text="from the phone")["ok"]
    assert call(channel, "clipboard.get_text", 4)["text"] == "from the phone"
    assert not call(channel, "clipboard.set_text", 5, text="x" * 100_001)["ok"]
    assert call(channel, "host.info", 6)["mac"] == "aa:bb:cc:dd:ee:ff"


def test_pc_volume(server):
    level = {"volume": 30, "muted": False}
    server.platform.volume = lambda: dict(level)
    server.platform.volume_set = lambda v, m: level.update({k: x for k, x in (("volume", v), ("muted", m))
                                                            if x is not None})
    channel, _ = pair(server, server.pairing.start())
    assert call(channel, "volume.get", 1)["volume"] == 30
    assert call(channel, "volume.set", 2, volume=-5)["ok"]
    assert level == {"volume": 0, "muted": False}  # clamped, mute untouched
    assert call(channel, "volume.set", 3, volume=180, muted=True)["ok"]
    assert level == {"volume": 100, "muted": True}


def test_pactl_volume_parse():
    from mobiledock_host.platforms.linux import parse_pactl_volume

    assert parse_pactl_volume("Volume: front-left: 32768 /  50% / -18.06 dB,   front-right: 32768 /  50%") == 50
    assert parse_pactl_volume("Volume: mono: 98304 / 150% / 10.57 dB") == 100
    assert parse_pactl_volume("") == 0


def test_sensors_parse_libre_hardware_monitor(monkeypatch):
    import json
    import subprocess

    from mobiledock_host import perf

    items = [{"Name": "Core (Tctl/Tdie)", "SensorType": "Temperature", "Value": 61.4, "Parent": "/amdcpu/0"},
             {"Name": "GPU Core", "SensorType": "Temperature", "Value": 55.0, "Parent": "/gpu-amd/0"},
             {"Name": "Fan #1", "SensorType": "Fan", "Value": 1180.0, "Parent": "/lpc/nct6798d/0"},
             {"Name": "Fan #2", "SensorType": "Fan", "Value": 0.0, "Parent": "/lpc/nct6798d/0"}]
    monkeypatch.setattr(perf.sys, "platform", "win32")
    monkeypatch.setattr(perf, "_read_lhm_web", lambda: [])  # 0.9.4 and older: no web server, WMI only
    monkeypatch.setattr(subprocess, "run", lambda *a, **k: subprocess.CompletedProcess(a, 0, json.dumps(items), ""))
    assert perf.read_sensors() == {"cpu_temp": 61.4, "gpu_temp": 55.0, "fans": [{"name": "Fan #1", "rpm": 1180}]}
    monkeypatch.setattr(subprocess, "run", lambda *a, **k: subprocess.CompletedProcess(a, 0, "", ""))
    assert "sensors_hint" in perf.read_sensors()


def test_sensors_from_libre_hardware_monitor_web_server(monkeypatch):
    import http.server
    import json
    import threading

    from mobiledock_host import perf

    def sensor(text, kind, sensor_id, **values):
        return {"Text": text, "Type": kind, "SensorId": sensor_id, "Children": [], **values}

    # The shape of data.json: computer, hardware, sensor type, sensors. Each LHM version writes values differently.
    data = {"Text": "Sensor", "Children": [{"Text": "PC", "Children": [
        {"Text": "AMD Ryzen 7", "HardwareId": "/amdcpu/0", "Children": [{"Text": "Temperatures", "Children": [
            sensor("Core (Tctl/Tdie)", "Temperature", "/amdcpu/0/temperature/2", RawValue="61,4 °C")]}]},
        {"Text": "NVIDIA GeForce", "HardwareId": "/gpu-nvidia/0", "Children": [{"Text": "Temperatures", "Children": [
            sensor("GPU Core", "Temperature", "/gpu-nvidia/0/temperature/0", RawValue=55.0, Value="131.0 °F")]}]},
        {"Text": "Motherboard", "HardwareId": "/motherboard", "Children": [{"Text": "Nuvoton", "Children": [
            {"Text": "Fans", "Children": [
                sensor("Fan #1", "Fan", "/lpc/nct6798d/0/fan/0", Value="1180 RPM"),
                sensor("Fan #2", "Fan", "/lpc/nct6798d/0/fan/1", RawValue=0.0),
                sensor("Fan #3", "Fan", "/lpc/nct6798d/0/fan/2", RawValue=None, Value="-")]}]}]}]}]}
    body = json.dumps(data).encode()

    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            self.send_response(200 if self.path == "/data.json" else 404)
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, *args):
            pass

    httpd = http.server.HTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    try:
        monkeypatch.setattr(perf, "LHM_WEB", f"http://127.0.0.1:{httpd.server_port}/data.json")
        items = perf._read_lhm_web()
    finally:
        httpd.shutdown()
    # Faking Windows for the whole process breaks Python's HTTPS setup, so the fetch above runs first.
    monkeypatch.setattr(perf.sys, "platform", "win32")
    monkeypatch.setattr(perf, "_read_lhm_web", lambda: items)
    monkeypatch.setattr(perf, "_read_lhm_wmi", lambda: [])
    assert perf.read_sensors() == {"cpu_temp": 61.4, "gpu_temp": 55.0, "fans": [{"name": "Fan #1", "rpm": 1180}]}
    assert perf.lhm_web_items({"Children": [sensor("CPU Package", "Temperature", "/intelcpu/0/temperature/0",
                                                   Value="140.0 °F")]})[0]["Value"] == 60.0
    assert perf.lhm_web_items(["not", "a", "tree"]) == []


def test_setup_export_and_import(server):
    from mobiledock_host import pads

    server.set_pinned([{"id": "firefox.desktop", "name": "Firefox"}])
    data = server.export_setup()
    assert "devices" not in str(data) and "secret" not in str(data)  # nothing secret leaves
    server.set_pinned([])
    assert "1 pinned apps" in server.import_setup(data)
    assert server.config.pinned()[0]["id"] == "firefox.desktop"
    for bad in ({}, {"mobile_dock_setup": 2}, "nope",
                {"mobile_dock_setup": 1, "pads": [{"id": "x", "name": "X", "tiles": [{"label": "A", "keys": "Hyper+Q"}]}]}):
        with pytest.raises(ValueError):
            server.import_setup(bad)
    assert server.config.pinned()[0]["id"] == "firefox.desktop"  # a bad file changes nothing
    assert len(server.config.data["pads"]) == len(pads.defaults())


def test_media_jump(server):
    jumps = []
    server.platform.media_jump = lambda delta: jumps.append(delta)
    server.platform.media_status = lambda: {"title": "Video", "position": 65.0, "playing": True}
    channel, _ = pair(server, server.pairing.start())
    reply = call(channel, "media.jump", 1, seconds=5)
    assert reply["ok"] and reply["position"] == 65.0  # the phone gets the new position back at once
    assert call(channel, "media.jump", 2, seconds=-5)["ok"]
    assert call(channel, "media.jump", 3, seconds=9999)["ok"]
    assert jumps == [5.0, -5.0, 60.0]  # clamped


def test_windows_picks_the_playing_player():
    from mobiledock_host.platforms import windows
    from mobiledock_host.platforms.base import PlayerChoice

    class Info:
        def __init__(self, status):
            self.playback_status = status

    class Session:
        def __init__(self, app, status):
            self.source_app_user_model_id, self.status = app, status

        def get_playback_info(self):
            return Info(self.status)

    class Manager:
        def __init__(self, *sessions):
            self.sessions = sessions

        def get_sessions(self):
            return self.sessions

        def get_current_session(self):
            return self.sessions[-1] if self.sessions else None

    def pick(manager, choice=None):
        return windows.pick_session(manager, choice or PlayerChoice())[0]

    spotify_paused, chrome_playing = Session("Spotify.exe", 5), Session("Chrome", 4)
    assert pick(Manager(spotify_paused, chrome_playing)) is chrome_playing  # the YouTube case
    spotify_playing = Session("Spotify.exe", 4)
    assert pick(Manager(chrome_playing, spotify_playing)) is spotify_playing  # both start: music
    assert pick(Manager(Session("Chrome", 5), spotify_paused)) is spotify_paused  # none play
    assert pick(Manager()) is None

    # The movie is paused: it stays, and Play does not start the paused music.
    choice = PlayerChoice()
    movie, music = Session("Chrome", 4), Session("Spotify.exe", 5)
    manager = Manager(music, movie)
    assert pick(manager, choice) is movie
    movie.status = 5
    assert pick(manager, choice) is movie
    # Two tabs from the same app get their own ids.
    ids = [pid for pid, _ in windows.media_sessions(Manager(Session("Chrome", 5), Session("Chrome", 5)))]
    assert ids == ["Chrome#0", "Chrome#1"]


def test_player_choice_follows_new_video_and_keeps_paused_one():
    from mobiledock_host.platforms.base import PlayerChoice

    choice = PlayerChoice()
    assert choice.pick([]) is None
    assert choice.pick([("spotify", False), ("movie", True)]) == "movie"
    assert choice.pick([("spotify", False), ("movie", False)]) == "movie"  # paused: the movie stays
    assert choice.pick([("spotify", True), ("movie", False)]) == "spotify"  # music starts: it takes over
    assert choice.pick([("spotify", True), ("movie", False), ("video", True)]) == "video"  # a new video wins
    choice.choose("movie", ["spotify", "movie", "video"])  # picked on the phone
    assert choice.pick([("spotify", True), ("movie", False), ("video", True)]) == "movie"  # the pick stays
    assert choice.pick([("spotify", True), ("movie", False), ("video", False)]) == "movie"
    assert choice.pick([("spotify", True), ("movie", False), ("video", True)]) == "video"  # until one starts
    assert choice.pick([("spotify", False)]) == "spotify"  # the chosen player closed
    with pytest.raises(PlatformError):
        choice.choose("gone", ["spotify"])


def test_media_pick(server):
    picked = []
    server.platform.media_pick = lambda player: picked.append(player)
    server.platform.media_status = lambda: {"title": "Movie", "player": "Chrome#0",
                                            "players": [{"id": "Chrome#0", "app": "Chrome", "title": "Movie",
                                                         "playing": False}]}
    channel, _ = pair(server, server.pairing.start())
    reply = call(channel, "media.pick", 1, player="Chrome#0")
    assert reply["ok"] and reply["player"] == "Chrome#0" and picked == ["Chrome#0"]
    assert call(channel, "media.pick", 2, player="")["ok"] is False
    assert call(channel, "media.pick", 3, player="x" * 301)["ok"] is False


def test_linux_lists_players_spotify_first(monkeypatch):
    import subprocess

    from mobiledock_host.platforms import linux

    out = "chromium.instance42\tPaused\tMovie\nspotify\tPlaying\tSong\nbroken line\n"
    monkeypatch.setattr(subprocess, "run", lambda *a, **k: subprocess.CompletedProcess(a, 0, stdout=out))
    assert linux.media_players() == [
        {"id": "spotify", "app": "spotify", "title": "Song", "playing": True},
        {"id": "chromium.instance42", "app": "chromium", "title": "Movie", "playing": False},
    ]


def test_deck_starts_from_pinned_apps(server):
    channel, _ = pair(server, server.pairing.start())
    assert call(channel, "apps.pin", 1, app="code.desktop")["ok"]
    deck = call(channel, "deck.get", 2)["deck"]
    tiles = deck["pages"][0]["tiles"]
    assert tiles[0] == {"type": "media", "media": "now", "size": "3x2"}
    assert {"type": "app", "app": "code.desktop", "name": "Code", "size": "1x1"} in tiles
    # Page 1 stays calm: Now Playing has its own buttons, and the app shortcuts wait on page 2.
    assert {t["type"] for t in tiles} == {"media", "app"}
    second = deck["pages"][1]["tiles"]
    assert any(t["type"] == "volume" for t in second)
    assert {"type": "context", "size": "row"} in second


def test_deck_from_phone_runs_only_keys():
    from mobiledock_host import deck

    ok = deck.validate({"pages": [{"tiles": [
        {"type": "keys", "label": "Group", "keys": "Ctrl+G", "size": "2x1"},
        {"type": "action", "action": "lock"},
        {"type": "media", "media": "now", "size": "9x9", "extra": "dropped"},
    ]}]})
    assert ok["pages"][0]["tiles"][0] == {"type": "keys", "label": "Group", "keys": "Ctrl+G", "size": "2x1"}
    assert ok["pages"][0]["tiles"][1]["size"] == "1x1"
    assert ok["pages"][0]["tiles"][2] == {"type": "media", "media": "now", "size": "2x1"}
    # Programs, web pages and typed text stay in the pads, which only the PC owner writes.
    for keys in ("run calc.exe", "open https://example.com", "type hello", "Ctrl+C | run calc.exe"):
        with pytest.raises(ValueError):
            deck.validate({"pages": [{"tiles": [{"type": "keys", "label": "X", "keys": keys}]}]})
    for bad in ({"type": "action", "action": "shutdown"}, {"type": "run", "target": "calc"},
                {"type": "link", "page": "nowhere"}, {"type": "app", "app": ""}, "tile"):
        with pytest.raises(ValueError):
            deck.validate({"pages": [{"tiles": [bad]}]})
    with pytest.raises(ValueError):
        deck.validate({"pages": [{"tiles": []}] * 6})
    with pytest.raises(ValueError):
        deck.validate({"pages": []})


def test_deck_set_syncs_pins_and_tells_other_phones(server):
    a, _ = pair(server, server.pairing.start())
    b, _ = pair(server, server.pairing.start())
    new = {"pages": [{"tiles": [{"type": "app", "app": "firefox.desktop", "name": "Firefox"},
                                {"type": "keys", "label": "Copy", "keys": "Ctrl+C"}]}]}
    saved = call(a, "deck.set", 1, deck=new)["deck"]
    assert saved["pages"][0]["tiles"][1]["keys"] == "Ctrl+C"
    assert server.config.pinned() == [{"id": "firefox.desktop", "name": "Firefox"}]
    b.sock.settimeout(3)
    assert b.recv() == {"t": "event", "e": "apps"}
    assert b.recv() == {"t": "event", "e": "deck"}
    reply = call(a, "deck.set", 2, deck={"pages": [{"tiles": [{"type": "keys", "label": "X", "keys": "run calc"}]}]})
    assert not reply["ok"]
    assert call(a, "deck.get", 3)["deck"] == saved  # a refused deck changes nothing


def test_deck_follows_pins_from_the_pc(server):
    server.get_deck()
    server.set_pinned([{"id": "code.desktop", "name": "Code"}])
    apps = [t["app"] for p in server.get_deck()["pages"] for t in p["tiles"] if t["type"] == "app"]
    assert apps == ["code.desktop"]
    server.set_pinned([])
    assert not [t for p in server.get_deck()["pages"] for t in p["tiles"] if t["type"] == "app"]


def test_keys_press_parses_on_the_pc(server):
    keys = []
    server.platform.key = lambda k, m: keys.append((k, tuple(m)))
    channel, _ = pair(server, server.pairing.start())
    assert call(channel, "keys.press", 1, keys="Ctrl+Shift+Z")["ok"]
    assert keys == [("z", ("ctrl", "shift"))]
    assert not call(channel, "keys.press", 2, keys="run calc.exe")["ok"]


def test_pads_list_shows_keys_only_for_key_tiles(server):
    server.set_pads([{"id": "mine", "name": "Mine", "apps": [], "tiles": [
        {"label": "Group", "keys": "Ctrl+G"},
        {"label": "Mail", "keys": "open https://mail.example.com | wait 2 | Ctrl+K"},
        {"label": "Sign", "keys": "type Best wishes"},
        {"label": "Tool", "keys": "run C:\\Tools\\secret.exe"},
    ]}])
    channel, _ = pair(server, server.pairing.start())
    tiles = call(channel, "pads.list", 1)["pads"][0]["tiles"]
    assert tiles[0] == {"label": "Group", "keys": "Ctrl+G"}
    # What other tiles open, run or type never reaches the phone.
    assert [t["keys"] for t in tiles[1:]] == ["", "", ""]


def test_new_builtin_pads_are_offered_once():
    from mobiledock_host import pads

    # A new install gets every built-in pad.
    fresh, offered = pads.offer_new(None, None)
    assert "discord" in [p["id"] for p in fresh] and "discord" in offered
    # An older PC gets Discord once, before Windows, and keeps its own edits.
    mine = [{"id": "figma", "name": "My Figma", "apps": ["figma.exe"], "tiles": []},
            {"id": "windows", "name": "Windows", "apps": [], "tiles": []}]
    added, offered = pads.offer_new(mine, None)
    assert [p["id"] for p in added] == ["figma", "discord", "windows"]
    assert added[0]["name"] == "My Figma"
    # A pad the owner deleted stays deleted.
    kept = [p for p in added if p["id"] != "discord"]
    again, _ = pads.offer_new(kept, offered)
    assert [p["id"] for p in again] == ["figma", "windows"]


def test_pc_offers_new_pads_on_start(tmp_path):
    config = Config(tmp_path / "config.json")
    config.data["pads"] = [{"id": "windows", "name": "Windows", "apps": [], "tiles": []}]
    config.save()
    DockServer(config, FakePlatform())
    again = Config(tmp_path / "config.json")
    assert [p["id"] for p in again.data["pads"]] == ["discord", "windows"]
    assert "discord" in again.data["pads_offered"]


def test_context_tile_holds_nothing_from_the_phone():
    from mobiledock_host import deck

    clean = deck.validate({"pages": [{"tiles": [{"type": "context", "size": "2x1", "keys": "run calc.exe"}]}]})
    assert clean["pages"][0]["tiles"] == [{"type": "context", "size": "row"}]


def test_deck_changes_tell_the_window(tmp_path):
    """The PC window redraws Home when a phone changes it, or when the pins change."""
    config = Config(tmp_path / "config.json")
    said = []
    srv = DockServer(config, FakePlatform(), notify=lambda kind, text: said.append(kind))
    deck = srv.get_deck()
    srv.set_deck(deck)
    assert said.count("deck") == 1
    srv.set_pinned([{"id": "x", "name": "X"}])
    assert said.count("deck") == 2
