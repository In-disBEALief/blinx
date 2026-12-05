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
    snd = sub.add_parser("send", help="loop a file or text as BLInX QR codes in a window")
    what = snd.add_mutually_exclusive_group(required=True)
    what.add_argument("--file", type=Path)
    what.add_argument("--text")
    snd.add_argument("--chunk", type=int, default=512, help="payload bytes per QR code (default 512)")
    snd.add_argument("--ecc", choices="LMQH", default="M", help="QR error correction level (default M)")
    snd.add_argument("--fps", type=float, default=5, help="frames per second (default 5)")
    snd.add_argument("--size", type=int, default=720, help="approximate QR size in pixels (default 720)")

    dec = sub.add_parser("decode", help="decode BLInX QR frames from images, a video file or a webcam")
    dec.add_argument("source", help="image file(s)/dir (comma-separated), a video file, or webcam[:N]")
    dec.add_argument("--out", type=Path, default=Path("received"), help="where to save the result")
    args = parser.parse_args()

    if args.command == "send":
        from . import send
        raise SystemExit(send.run(args.file, args.text, args.chunk, args.ecc, args.fps, args.size))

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
