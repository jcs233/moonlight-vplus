package com.limelight.binding.input

/** The most recent rows are useful even after a long idle period or a high-rate mouse.
 * Counts cover the full recording. No system logs, key events, or absolute screen positions. */
internal class PadTraceReport(private val limit: Int = 12000, val started: Long = 0) {
    private val rows = ArrayDeque<String>()
    private var total = 0
    private var callbacks = 0
    private var zeroPackets = 0
    private var restored = 0
    private var submissions = 0
    private var errors = 0
    private var previousPosition: Pair<Int, Int>? = null
    private var absoluteCount = 0
    private var switches = 0
    private var peakRelative = 0
    private var lastKind: String? = null
    private var lastSubmittedAt: Long? = null
    private var blocked = 0
    private var slowDispatch = 0

    @Synchronized
    fun mark(at: Long, message: String) {
        line("  at=${at - started} $message")
    }

    @Synchronized
    fun route(name: String) {
        if (name.startsWith("blocked-absolute")) blocked++
        line("  route=$name")
    }

    @Synchronized
    fun line(text: String) {
        if (rows.size == limit) rows.removeFirst()
        rows.addLast(text)
        total++
    }

    @Synchronized
    fun input(text: String, lagMs: Long = 0) {
        if (lagMs >= 32) slowDispatch++
        callbacks++
        line(text)
    }

    @Synchronized
    fun motion(rawX: Float, rawY: Float, x: Float, y: Float, dx: Int, dy: Int,
               priorTruncation: Boolean, carryX: Float, carryY: Float) {
        val oldX = if (priorTruncation) x.toInt().toShort().toInt() else dx
        val oldY = if (priorTruncation) y.toInt().toShort().toInt() else dy
        if (dx == 0 && dy == 0) zeroPackets++
        else if (oldX == 0 && oldY == 0) restored++
        line("  relative raw=$rawX,$rawY corrected=$x,$y legacy=$oldX,$oldY out=$dx,$dy carry=$carryX,$carryY")
    }

    @Synchronized
    fun submitted(kind: String, result: Int?, x: Int, y: Int, absolute: Boolean,
                  at: Long = started, costMs: Long = 0) {
        if (absolute) absoluteCount++
        else peakRelative = maxOf(peakRelative, kotlin.math.abs(x), kotlin.math.abs(y))
        if (lastKind != null && lastKind != kind) {
            switches++
            mark(at, "switch=$lastKind->$kind")
        }
        val interval = lastSubmittedAt?.let { at - it }
        lastSubmittedAt = at
        lastKind = kind
        val last = previousPosition
        previousPosition = if (absolute) x to y else null
        val movement = when {
            !absolute -> "$x,$y"
            last == null -> "origin"
            else -> "${x - last.first},${y - last.second}"
        }
        submissions++
        if (result != 0) errors++
        line("  submit=$kind delta=$movement rc=${result ?: "skipped"} at=${at - started} gapMs=$interval costMs=$costMs")
    }

    @Synchronized
    fun snapshot(header: String, elapsed: Long): List<String> = buildList {
        add(header)
        add("durationMs=$elapsed events=$callbacks suppressed=$zeroPackets recovered=$restored submissions=$submissions errors=$errors droppedRows=${total - rows.size}")
        add("absoluteSubmissions=$absoluteCount routeSwitches=$switches blockedAbsolute=$blocked maxRelativeAxis=$peakRelative dispatchOver32ms=$slowDispatch")
        add("t=ms since recording. xy=relative input or change from previous absolute sample. rel=AXIS_RELATIVE_X/Y. rc=0 means accepted by the client API only.")
        addAll(rows)
    }
}
