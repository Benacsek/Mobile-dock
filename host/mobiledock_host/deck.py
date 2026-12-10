"""The Home deck: the phone's first page, a grid of tiles the owner arranges.

The deck lives on the PC, next to the pinned apps and the shortcut pads, so it survives a new phone.
The phone can change it, so every tile is checked here first. A tile from the phone can only press
keys or do one of the fixed actions below. Programs, web pages and typed text stay in the shortcut
pads, which only the PC owner can write.

A deck is {"pages": [{"tiles": [tile, ...]}, ...]}. Every tile has a type and a size: "1x1", "2x1"
(two columns wide), "2x2" or "row" (the whole width). The phone packs the tiles of a page in order, left to right.
"""

from __future__ import annotations

from . import pads

MAX_PAGES = 5
MAX_TILES = 40  # per page

ACTIONS = ("lock", "sleep", "display_off", "desktop", "task_manager", "screenshot", "snip")
MEDIA = ("play_pause", "next", "prev", "mute", "now")
STATS = ("cpu", "gpu", "ram")
LINKS = ("touchpad", "functions", "sign", "type", "search", "playing", "shortcuts", "controls", "capture", "stats")

# The names the phone shows for tiles, as in HomePanel.java. A rename changes both places.
TYPE_NAMES = ("App", "Shortcut", "App shortcuts", "PC action", "Media", "Volume", "Stat", "Page")
NAMES = {
    "action": dict(zip(ACTIONS, ("Lock", "Sleep", "Screen off", "Show desktop", "Task Manager", "Screenshot",
                                 "Snip"))),
    "media": dict(zip(MEDIA, ("Play and pause", "Next", "Previous", "Mute", "Now Playing"))),
    "stat": dict(zip(STATS, ("CPU", "GPU", "Memory"))),
    "link": dict(zip(LINKS, ("Touchpad", "Functions", "Sign", "Type", "Search", "Playing", "Shortcuts",
                             "Controls", "Capture", "Stats"))),
}
FIELDS = {"action": "action", "media": "media", "stat": "stat", "link": "page"}


def describe(tile: dict) -> str:
    """A tile's name, as the phone shows it."""
    kind = tile.get("type")
    if kind == "app":
        return tile.get("name") or "App"
    if kind == "keys":
        return tile.get("label", "")
    if kind in FIELDS:
        return NAMES[kind].get(tile.get(FIELDS[kind]), "Tile")
    if kind == "volume":
        return "PC volume" if tile.get("target", "pc") == "pc" else f"{tile.get('name', '')} volume"
    if kind == "context":
        return "App shortcuts"
    return "Tile"


def _text(tile: dict, key: str, limit: int) -> str:
    return str(tile.get(key, "")).strip()[:limit]


def sizes(tile: dict) -> tuple[str, ...]:
    """The sizes a tile may have, as sizes() in HomePanel.java on the phone. Change both together."""
    kind = tile.get("type")
    if kind == "media" and tile.get("media") == "now":
        return ("2x1", "2x2", "3x2")
    if kind == "volume":
        return ("2x1", "3x1")
    if kind == "context":
        return ("row",)
    return ("1x1", "2x1", "2x2")


def clean_tile(tile: dict) -> dict:
    """One tile, with only the fields its type uses. Raises ValueError with a readable reason."""
    if not isinstance(tile, dict):
        raise ValueError("A tile must be an object")
    kind = str(tile.get("type", ""))
    out: dict = {"type": kind}
    if kind == "app":
        out["app"] = _text(tile, "app", 400)
        out["name"] = _text(tile, "name", 64)
        if not out["app"]:
            raise ValueError("An app tile needs an app")
    elif kind == "keys":
        out["label"] = _text(tile, "label", 24)
        out["keys"] = _text(tile, "keys", 200)
        if not out["label"]:
            raise ValueError("A shortcut tile needs a name")
        pads.parse(out["keys"])  # key presses only: never run, open or type
    elif kind == "action":
        out["action"] = str(tile.get("action", ""))
        if out["action"] not in ACTIONS:
            raise ValueError("Unknown PC action")
    elif kind == "media":
        out["media"] = str(tile.get("media", ""))
        if out["media"] not in MEDIA:
            raise ValueError("Unknown media button")
    elif kind == "volume":
        out["target"] = _text(tile, "target", 200) or "pc"
        out["name"] = _text(tile, "name", 64)
    elif kind == "stat":
        out["stat"] = str(tile.get("stat", ""))
        if out["stat"] not in STATS:
            raise ValueError("Unknown stat")
    elif kind == "link":
        out["page"] = str(tile.get("page", ""))
        if out["page"] not in LINKS:
            raise ValueError("Unknown page")
    elif kind == "context":
        pass  # shows the PC's own pads: it holds nothing a phone could change
    else:
        raise ValueError("Unknown tile type")
    allowed = sizes(out)
    size = str(tile.get("size", allowed[0]))
    out["size"] = size if size in allowed else allowed[0]
    return out


def validate(deck: dict) -> dict:
    """Checks a deck from the phone. Raises ValueError with a readable reason."""
    if not isinstance(deck, dict) or not isinstance(deck.get("pages"), list):
        raise ValueError("A deck needs pages")
    pages = deck["pages"]
    if not 1 <= len(pages) <= MAX_PAGES:
        raise ValueError(f"A deck has 1 to {MAX_PAGES} pages")
    clean = []
    for page in pages:
        tiles = page.get("tiles", []) if isinstance(page, dict) else None
        if not isinstance(tiles, list) or len(tiles) > MAX_TILES:
            raise ValueError(f"A page has at most {MAX_TILES} tiles")
        clean.append({"tiles": [clean_tile(t) for t in tiles]})
    return {"pages": clean}


def default(pinned: list[dict]) -> dict:
    """The first deck. Page 1: Now Playing, the first pinned apps, media buttons and the shortcuts
    for the app in front. Page 2: volume, CPU, Lock and Screen off, then the other pinned apps,
    so nothing pinned is lost."""
    first = [{"type": "media", "media": "now", "size": "3x2"}]
    first += [_app(a) for a in pinned[:3]]
    first += [
        {"type": "media", "media": "play_pause", "size": "1x1"},
        {"type": "media", "media": "next", "size": "1x1"},
        {"type": "media", "media": "mute", "size": "1x1"},
        {"type": "context", "size": "row"},
    ]
    pages = [{"tiles": first}]
    second = [
        {"type": "volume", "target": "pc", "name": "", "size": "2x1"},
        {"type": "stat", "stat": "cpu", "size": "1x1"},
        {"type": "action", "action": "lock", "size": "1x1"},
        {"type": "action", "action": "display_off", "size": "1x1"},
    ]
    rest = [_app(a) for a in pinned[3:]]
    pages.append({"tiles": second + rest[:MAX_TILES - len(second)]})
    rest = rest[MAX_TILES - len(second):]
    while rest and len(pages) < MAX_PAGES:
        pages.append({"tiles": rest[:MAX_TILES]})
        rest = rest[MAX_TILES:]
    return {"pages": pages}


ROW = 99  # a width that means the whole row, as Rules.ROW on the phone
SPANS = {"1x1": (1, 1), "2x1": (2, 1), "2x2": (2, 2), "3x1": (3, 1), "3x2": (3, 2), "row": (ROW, 1)}


def span(tile: dict) -> tuple[int, int]:
    """A tile's width and height in cells."""
    return SPANS.get(tile.get("size", "1x1"), (1, 1))


def pack(widths: list[int], heights: list[int], columns: int) -> list[tuple[int, int]]:
    """Where each tile goes on a grid of the given columns: (column, row) per tile, in order.

    The same rule as Rules.packDeck on the phone, so the PC preview matches the phone. Each tile takes
    the first free place from the top left where it fits. docs/deck-pack-cases.txt checks both copies.
    """
    cols = max(1, columns)
    used: list[list[bool]] = []
    at = []
    for w, h in zip(widths, heights):
        w, h = max(1, min(w, cols)), max(1, h)
        cell = 0
        while True:
            r, c = divmod(cell, cols)
            cell += 1
            if c + w > cols or any(used[y][x] for y in range(r, min(r + h, len(used))) for x in range(c, c + w)):
                continue
            while len(used) < r + h:
                used.append([False] * cols)
            for y in range(r, r + h):
                for x in range(c, c + w):
                    used[y][x] = True
            at.append((c, r))
            break
    return at


def _app(app: dict) -> dict:
    return {"type": "app", "app": str(app["id"]), "name": str(app.get("name", "")), "size": "1x1"}


def pinned_from(deck: dict) -> list[dict]:
    """The pinned apps a deck holds, in deck order. Older phones still show these on their Apps page."""
    seen, out = set(), []
    for page in deck["pages"]:
        for t in page["tiles"]:
            if t["type"] == "app" and t["app"] not in seen:
                seen.add(t["app"])
                out.append({"id": t["app"], "name": t["name"]})
    return out


def follow_pins(deck: dict, pinned: list[dict]) -> dict:
    """The deck after the pins changed on the PC or on an older phone: removed apps leave the deck,
    new ones join the end of the first page."""
    ids = {a["id"] for a in pinned}
    pages = [{"tiles": [t for t in p["tiles"] if t["type"] != "app" or t["app"] in ids]} for p in deck["pages"]]
    have = {t["app"] for p in pages for t in p["tiles"] if t["type"] == "app"}
    for a in pinned:
        if a["id"] not in have:
            target = next((p for p in pages if len(p["tiles"]) < MAX_TILES), None)
            if target is None:
                break
            target["tiles"].append(_app(a))
    return {"pages": pages}
