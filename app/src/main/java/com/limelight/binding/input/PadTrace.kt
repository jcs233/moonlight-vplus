package com.limelight.binding.input

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AtomicFile
import android.view.InputDevice
import android.view.MotionEvent
import androidx.preference.PreferenceManager
import com.limelight.BuildConfig
import com.limelight.Game
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** One explicitly armed stream. Keep the report in the app's private, non-backed-up directory. */
internal class PadTrace private constructor(private val game: Game) {
    private val generation = epoch.incrementAndGet()
    private val started = SystemClock.uptimeMillis()
    private val report = PadTraceReport(started = started)
    private val connection = game.conn
    private val timer = Handler(Looper.getMainLooper())
    private val stopTask = Runnable { finish() }
    private val header = "V+ Pad Test v2 startUnixMs=${System.currentTimeMillis()} build=${BuildConfig.VERSION_NAME} api=${Build.VERSION.SDK_INT} model=${Build.MANUFACTURER} ${Build.MODEL}"
    private var nextFlush = started + 5000L
    private var device = -1
    private var source = -1
    private var lastMode = ""
    private var lastX = 0f
    private var lastY = 0f
    private var baseline = false
    private var recording = true
    private var selected = false

    init {
        connection?.pointerReport = report
        timer.postDelayed(stopTask, 120000L)
        report.line("start mode=${game.prefConfig.externalMouseMode} nativePad=${game.prefConfig.optimizeHardwareTouchpad}")
        save()
    }

    fun input(event: MotionEvent) {
        selected = false
        if (!recording || event.pointerCount == 0 || epoch.get() != generation) return
        val mouse = event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)
        if (!mouse && !event.isFromSource(InputDevice.SOURCE_TOUCHPAD) && !event.isFromSource(InputDevice.SOURCE_MOUSE)) return
        // Some vendors combine SOURCE_MOUSE with SOURCE_STYLUS. Use the tool to exclude actual pens.
        if (event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) ||
            event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS || event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) return
        val now = SystemClock.uptimeMillis()
        if (now - started >= 120000L) {
            finish()
            return
        }
        if (now >= nextFlush) {
            save()
            nextFlush = now + 5000L
        }
        selected = true
        val prefs = game.prefConfig
        val provider = game.inputCaptureProvider
        val screen = game.activeStreamView
        val mode = "mode=${prefs.externalMouseMode} absolute=${prefs.absoluteMouseMode} locked=${game.absoluteMouseLocked} nativePad=${prefs.optimizeHardwareTouchpad} speed=${prefs.hardwareTouchpadPointerSpeedPercent} axes=${prefs.mouseAxisCorrection} localCursor=${prefs.enableLocalCursorRendering} view=${screen?.width}x${screen?.height}"
        if (lastMode != mode || source != event.source || device != event.deviceId) {
            lastMode = mode
            device = event.deviceId
            source = event.source
            baseline = false
            val hardware = event.device
            report.line("device=$device vid=${hardware?.vendorId} pid=${hardware?.productId} sources=${hardware?.sources?.toString(16)} $mode")
        }
        for (i in 0 until event.historySize) {
            val hx = event.getHistoricalX(i)
            val hy = event.getHistoricalY(i)
            val diffX = if (mouse) hx else if (baseline) hx - lastX else 0f
            val diffY = if (mouse) hy else if (baseline) hy - lastY else 0f
            val relX = event.getHistoricalAxisValue(MotionEvent.AXIS_RELATIVE_X, i)
            val relY = event.getHistoricalAxisValue(MotionEvent.AXIS_RELATIVE_Y, i)
            report.line("  history t=${event.getHistoricalEventTime(i) - started} xy=$diffX,$diffY rel=$relX,$relY")
            lastX = hx
            lastY = hy
            baseline = true
        }
        val dx = if (mouse) event.x else if (baseline) event.x - lastX else 0f
        val dy = if (mouse) event.y else if (baseline) event.y - lastY else 0f
        lastX = event.x
        lastY = event.y
        baseline = event.actionMasked != MotionEvent.ACTION_CANCEL && event.actionMasked != MotionEvent.ACTION_UP
        val rx = event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)
        val ry = event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)
        val lag = now - event.eventTime
        report.input("t=${event.eventTime - started} received=${now - started} lagMs=$lag ${game.padVideoTiming(now)} dev=$device src=0x${source.toString(16)} tool=${event.getToolType(0)} a=${event.actionMasked} fingers=${event.pointerCount} history=${event.historySize} grab=${game.grabbedInput} capture=${provider.isCapturingActive()} xy=$dx,$dy rel=$rx,$ry", lag)
    }

    fun route(name: String) { if (selected) report.route(name) }

    fun motion(rawX: Float, rawY: Float, x: Float, y: Float, dx: Short, dy: Short,
               priorTruncation: Boolean, carry: Pair<Float, Float>) {
        if (selected) report.motion(rawX, rawY, x, y, dx.toInt(), dy.toInt(), priorTruncation, carry.first, carry.second)
    }

    fun finish() {
        if (!recording) return
        timer.removeCallbacks(stopTask)
        connection?.let { if (it.pointerReport === report) it.pointerReport = null }
        selected = false
        report.mark(SystemClock.uptimeMillis(), "end")
        save()
        recording = false
    }

    fun save() {
        if (!recording || epoch.get() != generation) return
        val lines = report.snapshot(header + "\nlastMode=" + lastMode, SystemClock.uptimeMillis() - started)
        val app = game.applicationContext
        io.execute {
            if (epoch.get() != generation) return@execute
            val file = file(app)
            try {
                val out = file.startWrite()
                try {
                    val writer = out.bufferedWriter()
                    for (line in lines) { writer.write(line); writer.newLine() }
                    writer.flush()
                    file.finishWrite(out)
                } catch (e: IOException) {
                    file.failWrite(out)
                    throw e
                }
                failed = false
            } catch (_: IOException) { failed = true }
        }
    }

    companion object {
        const val ARM = "pad_test_record_next"
        private val epoch = AtomicLong()
        private val io = Executors.newSingleThreadExecutor()
        private val dispatcher = io.asCoroutineDispatcher()
        @Volatile private var failed = false
        private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "pad-trace.txt"))

        fun startIfArmed(game: Game): PadTrace? {
            if (!BuildConfig.DEBUG) return null
            val prefs = PreferenceManager.getDefaultSharedPreferences(game)
            if (!prefs.getBoolean(ARM, false)) return null
            prefs.edit().putBoolean(ARM, false).apply()
            return PadTrace(game)
        }

        suspend fun hasReport(context: Context) = withContext(dispatcher) {
            !failed && file(context).baseFile.isFile
        }

        suspend fun export(context: Context, uri: Uri) = withContext(dispatcher) {
            check(!failed)
            file(context).openRead().use { input ->
                val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                output.use { input.copyTo(it) }
            }
        }

        suspend fun clear(context: Context) = withContext(dispatcher) {
            epoch.incrementAndGet()
            file(context).delete()
            failed = false
        }
    }
}
