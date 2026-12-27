package com.limelight.binding.input

import com.limelight.binding.input.touchpad.TouchpadPointerSpeed

/** Relative packets contain signed whole counts. Keep the discarded part for the next
 * event from the same device, including when Android presents a pad as a mouse. */
internal class RelativePointerMotion {
    private class State(val source: Int, val speed: Int, val axes: MouseAxisCorrection, val asPosition: Boolean) {
        var x = 0f
        var y = 0f
    }

    private val devices = mutableMapOf<Int, State>()

    fun remainder(device: Int): Pair<Float, Float> = devices[device]?.let { it.x to it.y } ?: (0f to 0f)
    fun reset() = devices.clear()
    fun forget(device: Int) { devices.remove(device) }

    fun consume(device: Int, source: Int, dx: Float, dy: Float, speed: Int,
                axes: MouseAxisCorrection, asPosition: Boolean): Pair<Short, Short> {
        val state = devices[device]?.takeIf {
            it.source == source && it.speed == speed && it.axes == axes && it.asPosition == asPosition
        } ?: State(source, speed, axes, asPosition).also { devices[device] = it }
        val (x, carryX) = TouchpadPointerSpeed.scaleRelativeDelta(dx, state.x, speed)
        val (y, carryY) = TouchpadPointerSpeed.scaleRelativeDelta(dy, state.y, speed)
        state.x = carryX
        state.y = carryY
        return x.toPacketCount() to y.toPacketCount()
    }

    private fun Int.toPacketCount() = coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
}
