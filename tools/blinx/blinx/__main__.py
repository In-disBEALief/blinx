"""BLInX command-line tool: test vectors and a PC-side decoder."""
from __future__ import annotations

import argparse
import json
from pathlib import Path

from . import vectors

REPO_ROOT = Path(__file__).resolve().parents[3]
DEFAULT_VECTORS = REPO_ROOT / "testvectors" / "protocol-v1.json"


def main() -> None:
    parser = argparse.ArgumentParser(prog="blinx")
    sub = parser.add_subparsers(dest="command", required=True)
    mv = sub.add_parser("make-vectors", help="regenerate the shared protocol test vectors")
    mv.add_argument("--out", type=Path, default=DEFAULT_VECTORS)
    mv.add_argument("--check", action="store_true", help="fail if the file on disk is out of date")
    dec = sub.add_parser("decode", help="decode BLInX QR frames from images, a video file or a webcam")
    dec.add_argument("source", help="image file(s)/dir (comma-separated), a video file, or webcam[:N]")
    dec.add_argument("--out", type=Path, default=Path("received"), help="where to save the result")
    args = parser.parse_args()

    if args.command == "decode":
        from . import decode
        raise SystemExit(decode.run(args.source, args.out))

    if args.command == "make-vectors":
        text = json.dumps(vectors.build(), indent=2, ensure_ascii=False) + "\n"
        if args.check:
            current = args.out.read_text(encoding="utf-8") if args.out.exists() else ""
            if current != text:
                raise SystemExit(f"{args.out} is out of date; run `python -m blinx make-vectors`")
            print(f"{args.out} is up to date")
        else:
            args.out.parent.mkdir(parents=True, exist_ok=True)
            args.out.write_text(text, encoding="utf-8", newline="\n")
            print(f"wrote {args.out}")


if __name__ == "__main__":
    main()
