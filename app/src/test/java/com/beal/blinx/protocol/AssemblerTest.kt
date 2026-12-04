package com.beal.blinx.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AssemblerTest {
    @Test
    fun latchesOntoFirstMessageAndIgnoresOthers() {
        val text = "first message, long enough for frames"
        val a = MessageEncoder.encode(Envelope.text(text), chunkSize = 16, msgId = 1)
        val b = MessageEncoder.encode(Envelope.text("second"), chunkSize = 16, msgId = 2)
        val assembler = Assembler()

        assertTrue(assembler.accept(a[0]) is Assembler.Result.Accepted)
        assertEquals(Assembler.Result.OtherMessage, assembler.accept(b[0]))
        val last = a.drop(1).map { assembler.accept(it) }.last()
        assertEquals(Envelope.text(text), (last as Assembler.Result.Complete).envelope)
    }

    @Test
    fun tracksProgressPerIndex() {
        val frames = MessageEncoder.encode(Envelope.text("x".repeat(100)), chunkSize = 16)
        val assembler = Assembler()
        assembler.accept(frames[2])

        assertEquals(1, assembler.received)
        assertEquals(frames.size, assembler.total)
        assertTrue(assembler.isReceived(2))
        assertFalse(assembler.isReceived(0))
        assertEquals(Assembler.Result.Duplicate(1, frames.size), assembler.accept(frames[2]))
    }

    @Test
    fun inconsistentHeaderIsRejected() {
        val frames = MessageEncoder.encode(Envelope.text("x".repeat(100)), chunkSize = 16, msgId = 7)
        val h = FrameHeader.decode(frames[1])
        val forged = h.copy(total = h.total + 1).encode() + frames[1].copyOfRange(FrameHeader.SIZE, frames[1].size)
        val assembler = Assembler()
        assembler.accept(frames[0])

        val result = assembler.accept(forged)
        assertEquals(ProtocolException.MALFORMED, (result as Assembler.Result.Rejected).code)
    }

    @Test
    fun largeRandomFileRoundTrips() {
        val rng = Random(99)
        val envelope = Envelope(Envelope.Kind.FILE, "big.bin", "application/octet-stream", rng.nextBytes(200_000))
        val frames = MessageEncoder.encode(envelope, chunkSize = 700).shuffled(rng)
        val assembler = Assembler()

        val last = frames.map { assembler.accept(it) }.last()
        assertEquals(envelope, (last as Assembler.Result.Complete).envelope)
    }

    @Test
    fun resetAllowsANewMessage() {
        val assembler = Assembler()
        MessageEncoder.encode(Envelope.text("one"), chunkSize = 64, msgId = 1).forEach { assembler.accept(it) }
        assembler.reset()
        val result = MessageEncoder.encode(Envelope.text("two"), chunkSize = 64, msgId = 2).map { assembler.accept(it) }.last()
        assertEquals(Envelope.text("two"), (result as Assembler.Result.Complete).envelope)
    }

    @Test
    fun msgIdHighBitSurvivesRoundTrip() {
        val msgId = "fedcba98".toUInt(16).toInt()
        val frame = MessageEncoder.encode(Envelope.text("hi"), chunkSize = 64, msgId = msgId).single()
        assertEquals(msgId, FrameHeader.decode(frame).msgId)
    }
}
