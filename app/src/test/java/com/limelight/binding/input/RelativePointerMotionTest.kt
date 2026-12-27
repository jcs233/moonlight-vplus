package com.limelight.binding.input

import org.junit.Assert.assertEquals
import org.junit.Test

class RelativePointerMotionTest {
    private val motion = RelativePointerMotion()
    private fun move(x: Float, y: Float = 0f, device: Int = 1, source: Int = 0x20004,
                     speed: Int = 100, asPosition: Boolean = false,
                     axes: MouseAxisCorrection = MouseAxisCorrection.OFF): Pair<Int, Int> {
        val (dx, dy) = motion.consume(device, source, x, y, speed, axes, asPosition)
        return dx.toInt() to dy.toInt()
    }

    @Test fun slowBothDirectionsAndDiagonals() {
        val packets = List(40) { move(0.25f, -0.75f) }
        assertEquals(10, packets.sumOf { it.first })
        assertEquals(-30, packets.sumOf { it.second })
        assertEquals(2 to -1, move(2f, -1f))
    }

    @Test fun reversalsDoNotDriftAndDevicesDoNotShareFractions() {
        repeat(50) { move(0.75f); move(-0.75f) }
        assertEquals(0 to 0, move(0.75f))
        assertEquals(0 to 0, move(0.5f, device = 2))
        assertEquals(1 to 0, move(0.25f))
        assertEquals(1 to 0, move(0.5f, device = 2))
    }

    @Test fun discontinuitiesClearCarry() {
        move(0.75f)
        motion.forget(1)
        assertEquals(0 to 0, move(0.75f))
        assertEquals(0 to 0, move(0.75f, source = 0x100008))
        assertEquals(0 to 0, move(0.75f, source = 0x100008, speed = 50))
        assertEquals(0 to 0, move(0.75f, source = 0x100008, speed = 50, asPosition = true))
        assertEquals(0 to 0, move(0.75f))
        assertEquals(0 to 0, move(0.75f, axes = MouseAxisCorrection.ROTATE_90))
        motion.reset()
        assertEquals(0 to 0, move(0.75f, axes = MouseAxisCorrection.ROTATE_90))
    }

    @Test fun touchpadScalingAndPacketLimits() {
        assertEquals(0 to 0, move(1f, -1f, speed = 50))
        assertEquals(1 to -1, move(1f, -1f, speed = 50))
        assertEquals(32767 to -32768, move(40000f, -40000f))
    }
}
