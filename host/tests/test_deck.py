import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from mobiledock_host import deck  # noqa: E402

CASES = Path(__file__).resolve().parents[2] / "docs" / "deck-pack-cases.txt"


def _cells(text: str) -> list[tuple[int, int]]:
    return [tuple(int(n) for n in part.split(",")) for part in text.split()]


def test_pack_matches_the_phone():
    """The same cases as RulesTest on the phone, so the PC preview places tiles as the phone does."""
    lines = [ln for ln in CASES.read_text().splitlines() if ln.strip() and not ln.startswith("#")]
    assert lines
    for line in lines:
        cols, tiles, want = (part.strip() for part in line.split("|"))
        spans = _cells(tiles)
        got = deck.pack([w for w, _ in spans], [h for _, h in spans], int(cols))
        assert got == _cells(want), line


def test_span_of_each_size():
    assert deck.span({"size": "2x2"}) == (2, 2)
    assert deck.span({"size": "row"}) == (deck.ROW, 1)
    assert deck.span({}) == (1, 1)
    assert deck.span({"size": "3x2"}) == (3, 2)


def test_every_tile_can_be_resized():
    """All tiles but the App shortcuts row have more than one size, and each size has a span."""
    for tile in ({"type": "app"}, {"type": "keys"}, {"type": "action"}, {"type": "media", "media": "next"},
                 {"type": "media", "media": "now"}, {"type": "volume"}, {"type": "stat"}, {"type": "link"}):
        assert len(deck.sizes(tile)) > 1, tile
        assert all(size in deck.SPANS for size in deck.sizes(tile))
