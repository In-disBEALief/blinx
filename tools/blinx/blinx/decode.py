"""Decode BLInX frames from images, a video file (e.g. a phone screen recording) or a webcam.

Requires the optional dependencies in requirements.txt (zxing-cpp, opencv-python).
"""
from __future__ import annotations

import re
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Iterator

from .protocol import Assembler, Envelope, FrameHeader, Kind, ProtocolError

IMAGE_SUFFIXES = {".png", ".jpg", ".jpeg", ".bmp", ".webp"}


def _deps():
    try:
        import cv2
        import zxingcpp
    except ImportError as e:  # pragma: no cover - environment guidance
        raise SystemExit(f"{e}. Install the decode extras: pip install -r requirements.txt") from None
    return cv2, zxingcpp


@dataclass
class Stats:
    images: int = 0
    qr_reads: int = 0
    accepted: int = 0
    duplicates: int = 0
    first_accept_t: float | None = None
    last_accept_t: float | None = None
    rejections: dict[str, int] = field(default_factory=dict)


def _images(paths: list[Path]) -> Iterator[tuple[float, "object"]]:
    cv2, _ = _deps()
    files: list[Path] = []
    for p in paths:
        files += sorted(f for f in p.iterdir() if f.suffix.lower() in IMAGE_SUFFIXES) if p.is_dir() else [p]
    for i, f in enumerate(files):
        img = cv2.imread(str(f), cv2.IMREAD_GRAYSCALE)
        if img is None:
            print(f"! could not read {f}")
            continue
        yield float(i), img


def _capture(source, live: bool) -> Iterator[tuple[float, "object"]]:
    cv2, _ = _deps()
    cap = cv2.VideoCapture(source)
    if not cap.isOpened():
        raise SystemExit(f"could not open {source!r}")
    start = time.monotonic()
    try:
        while True:
            ok, frame = cap.read()
            if not ok:
                return
            t = time.monotonic() - start if live else cap.get(cv2.CAP_PROP_POS_MSEC) / 1000.0
            gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
            if live:
                cv2.imshow("blinx decode (q to quit)", gray)
                if cv2.waitKey(1) & 0xFF == ord("q"):
                    return
            yield t, gray
    finally:
        cap.release()
        if live:
            cv2.destroyAllWindows()


def _safe_name(name: str) -> str:
    name = re.sub(r'[<>:"/\|?*\x00-\x1f]', "_", name).strip(" .")
    return name or "received.bin"


def _save(env: Envelope, out_dir: Path) -> Path:
    out_dir.mkdir(parents=True, exist_ok=True)
    target = out_dir / _safe_name(env.name if env.kind == Kind.FILE else "received.txt")
    stem, suffix, n = target.stem, target.suffix, 1
    while target.exists():
        target = out_dir / f"{stem} ({n}){suffix}"
        n += 1
    target.write_bytes(env.content)
    return target


def run(source: str, out_dir: Path) -> int:
    _, zxingcpp = _deps()
    if source.startswith("webcam"):
        frames = _capture(int(source.partition(":")[2] or 0), live=True)
    else:
        paths = [Path(p) for p in source.split(",")]
        is_video = len(paths) == 1 and paths[0].is_file() and paths[0].suffix.lower() not in IMAGE_SUFFIXES
        frames = _capture(str(paths[0]), live=False) if is_video else _images(paths)

    asm, stats = Assembler(), Stats()
    for t, img in frames:
        stats.images += 1
        for barcode in zxingcpp.read_barcodes(img, formats=zxingcpp.BarcodeFormat.QRCode):
            stats.qr_reads += 1
            data = barcode.bytes
            status, detail = asm.accept(data)
            if status == "accepted" or status == "complete":
                if stats.accepted == 0:
                    h = FrameHeader.decode(data)
                    print(f"latched msg {h.msg_id:08x}: {h.total} frames, cipher {h.cipher.name}, "
                          f"chunk {len(data) - 12} B")
                stats.accepted += 1
                stats.first_accept_t = stats.first_accept_t if stats.first_accept_t is not None else t
                stats.last_accept_t = t
                print(f"\r  {asm.received}/{asm.total} frames  (t={t:6.2f}s)", end="", flush=True)
            elif status == "duplicate":
                stats.duplicates += 1
            elif status == "rejected":
                code = detail[0]
                stats.rejections[code] = stats.rejections.get(code, 0) + 1
                print(f"\n! rejected: {detail[0]} - {detail[1]}")
            if status == "complete":
                print()
                _report(stats, asm)
                env = detail
                if env.kind == Kind.TEXT:
                    print("--- text ---")
                    print(env.content.decode("utf-8", errors="replace"))
                    print("------------")
                path = _save(env, out_dir)
                print(f"saved {len(env.content)} bytes ({env.mime_type}) -> {path}")
                return 0

    print()
    _report(stats, asm)
    if asm.total:
        missing = [i for i in range(asm.total) if asm.chunks[i] is None]
        print(f"incomplete: missing {len(missing)} of {asm.total}: {_ranges(missing)}")
    else:
        print("no BLInX frames found")
    return 1


def _report(stats: Stats, asm: Assembler) -> None:
    print(f"images {stats.images}, QR reads {stats.qr_reads}, new frames {stats.accepted}, "
          f"duplicates {stats.duplicates}, rejected {sum(stats.rejections.values())}")
    if stats.first_accept_t is not None and stats.last_accept_t and stats.last_accept_t > stats.first_accept_t:
        span = stats.last_accept_t - stats.first_accept_t
        print(f"new frames/s {(stats.accepted - 1) / span:.2f} over {span:.2f}s")


def _ranges(xs: list[int]) -> str:
    out, i = [], 0
    while i < len(xs):
        j = i
        while j + 1 < len(xs) and xs[j + 1] == xs[j] + 1:
            j += 1
        out.append(str(xs[i]) if i == j else f"{xs[i]}-{xs[j]}")
        i = j + 1
    return ", ".join(out[:20]) + (" ..." if len(out) > 20 else "")
