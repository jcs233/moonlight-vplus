package com.limelight.binding.input

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PadTraceReportTest {
    @Test fun recordsRecoveredMotionAndClientErrors() {
        val trace = PadTraceReport()
        repeat(4) {
            trace.input("motion")
            trace.motion(.25f, 0f, .25f, 0f, if (it == 3) 1 else 0, 0, true, 0f, 0f)
        }
        trace.submitted("relative", 0, 1, 0, false)
        trace.submitted("relative", -1, 1, 0, false)
        val report = trace.snapshot("header", 150).joinToString("\n")
        assertTrue(report.contains("events=4 suppressed=3 recovered=1 submissions=2 errors=1"))
        assertTrue(report.contains("legacy=0,0 out=1,0"))
    }

    @Test fun routeSwitchesAndDelayedCallbacksSurviveEviction() {
        val trace = PadTraceReport(limit = 4, started = 700L)
        trace.input("delayed", 68L)
        trace.route("blocked-absolute-locked")
        trace.submitted("relative", 0, -3, 0, false, 705L)
        trace.submitted("absolute", 0, 2167, 1732, true, 798L)
        trace.submitted("relative", 0, 1, 0, false, 812L, 2L)
        val text = trace.snapshot("header", 120L).joinToString("\n")
        assertTrue(text.contains("absoluteSubmissions=1 routeSwitches=2 blockedAbsolute=1 maxRelativeAxis=3 dispatchOver32ms=1"))
        assertTrue(text.contains("at=112 gapMs=14 costMs=2"))
        assertTrue(text.contains("switch=absolute->relative"))
        assertFalse(text.contains("2167"))
        assertFalse(text.contains("1732"))
    }

    @Test fun absolutePositionsAreNotExportedAndQueueIsBounded() {
        val trace = PadTraceReport(2)
        trace.line("expired")
        trace.submitted("system-position", 0, 567, 834, true)
        trace.submitted("system-position", 0, 569, 831, true)
        val report = trace.snapshot("header", 80).joinToString("\n")
        assertFalse(report.contains("expired"))
        assertFalse(report.contains("567"))
        assertFalse(report.contains("831"))
        assertTrue(report.contains("delta=2,-3"))
        assertTrue(report.contains("droppedRows=1"))
    }
}
