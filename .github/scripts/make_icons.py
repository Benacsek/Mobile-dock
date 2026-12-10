"""Draws the logo files from the one logo in host/mobiledock_host/tray.py.

Run it after the logo changes:  python .github/scripts/make_icons.py
It rewrites the phone launcher icons. With --ico PATH it also writes the exe icon, which CI does.
"""

import argparse
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "host"))

from mobiledock_host.tray import draw_logo, make_icon  # noqa: E402

LAUNCHER = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
LAUNCHER_BACK = "#1C1C1E"  # the phone's dark card color


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--ico", type=Path, help="also write the exe icon here")
    args = parser.parse_args()
    if args.ico:
        make_icon(args.ico)
        return
    for density, size in LAUNCHER.items():
        path = ROOT / "android/app/src/main/res" / f"mipmap-{density}" / "ic_launcher.png"
        draw_logo(size, LAUNCHER_BACK).save(path, optimize=True)
        print(path.relative_to(ROOT), size)


if __name__ == "__main__":
    main()
