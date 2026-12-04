import json
import random
import unittest

from blinx.__main__ import DEFAULT_VECTORS
from blinx.protocol import (
    HEADER_SIZE, Assembler, Envelope, FrameHeader, Kind, ProtocolError, encode_message,
)

VECTORS = json.loads(DEFAULT_VECTORS.read_text(encoding="utf-8"))


def envelope_from(j: dict) -> Envelope:
    return Envelope(Kind[j["kind"]], j["name"], j["mime_type"], bytes.fromhex(j["content_hex"]))


def assemble(frames):
    asm = Assembler()
    result = None
    for f in frames:
        result = asm.accept(f)
    return result


class VectorTests(unittest.TestCase):
    def test_encoder_matches_vectors(self):
        for v in VECTORS["valid"]:
            with self.subTest(v["name"]):
                env = envelope_from(v["envelope"])
                self.assertEqual(env.encode().hex(), v["envelope_encoded_hex"])
                frames = encode_message(env, v["chunk_size"], int(v["msg_id_hex"], 16))
                self.assertEqual([f.hex() for f in frames], v["frames_hex"])

    def test_assembler_decodes_vectors_in_any_order_with_duplicates(self):
        rng = random.Random(1234)
        for v in VECTORS["valid"]:
            with self.subTest(v["name"]):
                frames = [bytes.fromhex(h) for h in v["frames_hex"]]
                shuffled = frames + frames[: len(frames) // 2]
                rng.shuffle(shuffled)
                asm = Assembler()
                results = [asm.accept(f) for f in shuffled]
                completes = [r for r in results if r[0] == "complete"]
                self.assertEqual(len(completes), 1)
                self.assertEqual(completes[0][1], envelope_from(v["envelope"]))
                self.assertTrue(all(r[0] in ("accepted", "duplicate", "complete") for r in results))

    def test_invalid_frames(self):
        for v in VECTORS["invalid_frames"]:
            with self.subTest(v["name"]):
                frame = bytes.fromhex(v["frame_hex"])
                with self.assertRaises(ProtocolError) as ctx:
                    FrameHeader.decode(frame)
                self.assertEqual(ctx.exception.code, v["error"])
                status, detail = Assembler().accept(frame)
                if v["error"] == "not_blinx":
                    self.assertEqual(status, "not_blinx")
                else:
                    self.assertEqual((status, detail[0]), ("rejected", v["error"]))

    def test_tampered_messages_fail_integrity(self):
        for v in VECTORS["tampered_messages"]:
            with self.subTest(v["name"]):
                status, detail = assemble(bytes.fromhex(h) for h in v["frames_hex"])
                self.assertEqual((status, detail[0]), ("rejected", v["error"]))


class AssemblerBehaviourTests(unittest.TestCase):
    def test_latches_onto_first_message(self):
        a = encode_message(Envelope.text("first message, long enough for frames"), 16, 1)
        b = encode_message(Envelope.text("second"), 16, 2)
        asm = Assembler()
        self.assertEqual(asm.accept(a[0])[0], "accepted")
        self.assertEqual(asm.accept(b[0])[0], "other_message")
        for f in a[1:]:
            last = asm.accept(f)
        self.assertEqual(last, ("complete", Envelope.text("first message, long enough for frames")))

    def test_inconsistent_total_is_rejected(self):
        frames = encode_message(Envelope.text("x" * 100), 16, 7)
        h = FrameHeader.decode(frames[1])
        forged = FrameHeader(h.cipher, h.kcv, h.msg_id, h.index, h.total + 1).encode() + frames[1][HEADER_SIZE:]
        asm = Assembler()
        asm.accept(frames[0])
        self.assertEqual(asm.accept(forged)[0], "rejected")

    def test_large_random_roundtrip(self):
        rng = random.Random(99)
        content = rng.randbytes(200_000)
        env = Envelope(Kind.FILE, "big.bin", "application/octet-stream", content)
        frames = encode_message(env, 700)
        rng.shuffle(frames)
        self.assertEqual(assemble(frames), ("complete", env))


if __name__ == "__main__":
    unittest.main()
