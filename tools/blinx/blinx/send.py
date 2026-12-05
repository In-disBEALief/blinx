"""Loop BLInX frames as QR codes in a desktop window — a stand-in sender for testing the receiver.

Keys: space pause/resume, ←/→ step (while paused), +/- frame rate, q/Esc quit.
"""
from __future__ import annotations

import mimetypes
import time
from pathlib import Path

from .protocol import HEADER_SIZE, Envelope, Kind, encode_message

QUIET_ZONE = 4
WINDOW = "blinx send"


def _deps():
    try:
        import cv2
        import numpy as np
        import zxingcpp
    except ImportError as e:  # pragma: no cover
        raise SystemExit(f"{e}. Install the extras: pip install -r requirements.txt") from None
    return cv2, np, zxingcpp


def run(file: Path | None, text: str | None, chunk: int, ecc: str, fps: float, size: int) -> int:
    cv2, np, zxingcpp = _deps()
    if file is not None:
        mime = mimetypes.guess_type(file.name)[0] or "application/octet-stream"
        env = Envelope(Kind.FILE, file.name, mime, file.read_bytes())
        label = f"{file.name} ({len(env.content)} B)"
    else:
        env = Envelope.text(text or "")
        label = f"text ({len(env.content)} B)"

    frames = encode_message(env, chunk)
    msg_id = int.from_bytes(frames[0][4:8], "big")
    print(f"msg {msg_id:08X}: {len(frames)} frames, {chunk} B chunks, ECC {ecc}, {label}")

    def render(i: int):
        barcode = zxingcpp.create_barcode(frames[i], zxingcpp.BarcodeFormat.QRCode, ec_level=ecc)
        modules = np.array(barcode.to_image(scale=1, add_quiet_zones=False))
        modules = np.pad(modules, QUIET_ZONE, constant_values=255)
        scale = max(1, size // modules.shape[0])
        img = cv2.resize(modules, None, fx=scale, fy=scale, interpolation=cv2.INTER_NEAREST)
        canvas = np.full((img.shape[0] + 40, img.shape[1]), 255, np.uint8)
        canvas[: img.shape[0]] = img
        return canvas

    cv2.namedWindow(WINDOW, cv2.WINDOW_AUTOSIZE)
    cache = [render(i) for i in range(len(frames))] if len(frames) <= 256 else None
    index, paused, deadline = 0, False, time.monotonic()
    while True:
        img = (cache[index] if cache else render(index)).copy()
        status = f"{index + 1}/{len(frames)}  {fps:g} fps  msg {msg_id:08X}{'  PAUSED' if paused else ''}"
        cv2.putText(img, status, (10, img.shape[0] - 12), cv2.FONT_HERSHEY_SIMPLEX, 0.6, 0, 1, cv2.LINE_AA)
        cv2.imshow(WINDOW, img)

        deadline += 1.0 / fps
        wait_ms = 50 if paused else max(1, int((deadline - time.monotonic()) * 1000))
        key = cv2.waitKeyEx(wait_ms)
        if key in (ord("q"), 27) or cv2.getWindowProperty(WINDOW, cv2.WND_PROP_VISIBLE) < 1:
            break
        if key == ord(" "):
            paused = not paused
        elif key in (ord("+"), ord("=")):
            fps = min(30.0, fps + 1)
        elif key in (ord("-"), ord("_")):
            fps = max(1.0, fps - 1)
        elif paused and key in (2424832, 81):  # left arrow (Windows / Linux)
            index = (index - 1) % len(frames)
        elif paused and key in (2555904, 83):  # right arrow
            index = (index + 1) % len(frames)

        if paused:
            deadline = time.monotonic()
        else:
            index = (index + 1) % len(frames)
            if deadline < time.monotonic():
                deadline = time.monotonic()
    cv2.destroyAllWindows()
    return 0
