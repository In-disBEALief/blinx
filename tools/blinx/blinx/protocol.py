"""BLInX protocol v1 — mirror of app/src/main/java/com/beal/blinx/protocol."""
from __future__ import annotations

import hashlib
import hmac
import secrets
import struct
from dataclasses import dataclass, replace
from enum import IntEnum

MAGIC = 0xB1  # never the first byte of valid UTF-8
VERSION = 1
HEADER_SIZE = 12
MAX_FRAMES = 0xFFFF
TAG_SIZE = 16
MAX_STRING_BYTES = 255
TEXT_MIME = "text/plain; charset=utf-8"

_HEADER = struct.Struct(">BBHIHH")  # magic, version<<4|cipher, kcv, msgId, index, total


class ErrorCode:
    NOT_BLINX = "not_blinx"
    UNSUPPORTED_VERSION = "unsupported_version"
    UNSUPPORTED_CIPHER = "unsupported_cipher"
    MALFORMED = "malformed"
    INTEGRITY = "integrity"


class ProtocolError(Exception):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code


class Cipher(IntEnum):
    NONE = 0x00
    # AES_256_GCM = 0x01 and CHACHA20_POLY1305 = 0x02 arrive in phase 5.

    def seal(self, aad: bytes, plaintext: bytes) -> bytes:
        return plaintext + _none_tag(aad, plaintext)

    def open(self, aad: bytes, sealed: bytes) -> bytes:
        if len(sealed) < TAG_SIZE:
            raise ProtocolError(ErrorCode.INTEGRITY, "sealed data shorter than tag")
        plaintext, tag = sealed[:-TAG_SIZE], sealed[-TAG_SIZE:]
        if not hmac.compare_digest(tag, _none_tag(aad, plaintext)):
            raise ProtocolError(ErrorCode.INTEGRITY, "integrity check failed")
        return plaintext


def _none_tag(aad: bytes, plaintext: bytes) -> bytes:
    return hashlib.sha256(aad + plaintext).digest()[:TAG_SIZE]


@dataclass(frozen=True)
class FrameHeader:
    cipher: Cipher
    kcv: int
    msg_id: int  # unsigned 32-bit
    index: int
    total: int

    def encode(self) -> bytes:
        return _HEADER.pack(MAGIC, VERSION << 4 | self.cipher, self.kcv, self.msg_id, self.index, self.total)

    def aad(self) -> bytes:
        return replace(self, index=0).encode()

    @staticmethod
    def decode(frame: bytes) -> "FrameHeader":
        if len(frame) <= HEADER_SIZE or frame[0] != MAGIC:
            raise ProtocolError(ErrorCode.NOT_BLINX, "not a BLInX frame")
        _, version_cipher, kcv, msg_id, index, total = _HEADER.unpack_from(frame)
        version, cipher_id = version_cipher >> 4, version_cipher & 0x0F
        if version != VERSION:
            raise ProtocolError(ErrorCode.UNSUPPORTED_VERSION, f"unsupported version {version}")
        try:
            cipher = Cipher(cipher_id)
        except ValueError:
            raise ProtocolError(ErrorCode.UNSUPPORTED_CIPHER, f"unsupported cipher {cipher_id}") from None
        if total == 0 or index >= total:
            raise ProtocolError(ErrorCode.MALFORMED, f"index {index} / total {total}")
        return FrameHeader(cipher, kcv, msg_id, index, total)


class Kind(IntEnum):
    TEXT = 0x01
    FILE = 0x02


@dataclass(frozen=True)
class Envelope:
    kind: Kind
    name: str
    mime_type: str
    content: bytes

    @staticmethod
    def text(text: str) -> "Envelope":
        return Envelope(Kind.TEXT, "", TEXT_MIME, text.encode("utf-8"))

    def encode(self) -> bytes:
        name, mime = self.name.encode("utf-8"), self.mime_type.encode("utf-8")
        if len(name) > MAX_STRING_BYTES or len(mime) > MAX_STRING_BYTES:
            raise ValueError("name or mime type too long")
        return bytes([self.kind, len(name)]) + name + bytes([len(mime)]) + mime + self.content

    @staticmethod
    def decode(data: bytes) -> "Envelope":
        reader = _Reader(data)
        try:
            kind = Kind(reader.take(1)[0])
        except ValueError:
            raise ProtocolError(ErrorCode.MALFORMED, "unknown envelope kind") from None
        name = reader.string()
        mime = reader.string()
        return Envelope(kind, name, mime, reader.take(reader.remaining()))


class _Reader:
    def __init__(self, data: bytes):
        self.data, self.pos = data, 0

    def remaining(self) -> int:
        return len(self.data) - self.pos

    def take(self, n: int) -> bytes:
        if n > self.remaining():
            raise ProtocolError(ErrorCode.MALFORMED, "envelope truncated")
        out = self.data[self.pos:self.pos + n]
        self.pos += n
        return out

    def string(self) -> str:
        n = self.take(1)[0]
        try:
            return self.take(n).decode("utf-8")
        except UnicodeDecodeError:
            raise ProtocolError(ErrorCode.MALFORMED, "invalid UTF-8") from None


def new_msg_id() -> int:
    return secrets.randbits(32)


def encode_message(envelope: Envelope, chunk_size: int, msg_id: int | None = None,
                   cipher: Cipher = Cipher.NONE, kcv: int = 0) -> list[bytes]:
    if chunk_size <= 0:
        raise ValueError("chunk_size must be positive")
    plaintext = envelope.encode()
    total = -(-(len(plaintext) + TAG_SIZE) // chunk_size)
    if total > MAX_FRAMES:
        raise ValueError(f"message needs {total} frames; max is {MAX_FRAMES}")
    first = FrameHeader(cipher, kcv, new_msg_id() if msg_id is None else msg_id, 0, total)
    sealed = cipher.seal(first.aad(), plaintext)
    return [
        replace(first, index=i).encode() + sealed[i * chunk_size:(i + 1) * chunk_size]
        for i in range(total)
    ]


class Assembler:
    """Collects frames for one message; latches onto the first valid msgId.

    accept() returns (status, detail) where status is one of:
    "not_blinx", "rejected" (detail = (code, message)), "other_message",
    "duplicate", "accepted" (detail = index), "complete" (detail = Envelope).
    """

    def __init__(self):
        self.reset()

    def reset(self):
        self.header: FrameHeader | None = None
        self.chunks: list[bytes | None] = []
        self.received = 0
        self.completed: Envelope | None = None

    @property
    def total(self) -> int:
        return len(self.chunks)

    def accept(self, frame: bytes):
        try:
            incoming = FrameHeader.decode(frame)
        except ProtocolError as e:
            return ("not_blinx", None) if e.code == ErrorCode.NOT_BLINX else ("rejected", (e.code, str(e)))

        if self.header is None:
            self.header = incoming
            self.chunks = [None] * incoming.total
        else:
            h = self.header
            if incoming.msg_id != h.msg_id:
                return "other_message", None
            if (incoming.cipher, incoming.kcv, incoming.total) != (h.cipher, h.kcv, h.total):
                return "rejected", (ErrorCode.MALFORMED, "frame header inconsistent with message")

        if self.completed is not None or self.chunks[incoming.index] is not None:
            return "duplicate", None

        self.chunks[incoming.index] = frame[HEADER_SIZE:]
        self.received += 1
        if self.received < self.total:
            return "accepted", incoming.index

        try:
            sealed = b"".join(self.chunks)  # type: ignore[arg-type]
            self.completed = Envelope.decode(incoming.cipher.open(incoming.aad(), sealed))
            return "complete", self.completed
        except ProtocolError as e:
            return "rejected", (e.code, str(e))
