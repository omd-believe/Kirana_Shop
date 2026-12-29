package com.omdkirana.app

import com.omdkirana.app.feature.billing.BarcodeScanGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class BarcodeScanGateTest {

    @Test
    fun continuousVisibilityFor10Seconds_producesExactlyOneScan() {
        val gate = BarcodeScanGate(continuousMode = true, rearmAbsenceMs = 850L)
        val accepted = mutableListOf<String>()
        var t = 1000L
        // Simulate 300 frames over 10 seconds (every ~33ms) with Parle-G visible
        repeat(300) {
            gate.onFrameResult(listOf("8901719110051"), t)?.let { accepted.add(it) }
            t += 33L
        }
        assertEquals(listOf("8901719110051"), accepted)
    }

    @Test
    fun briefFocusFlicker_doesNotRearm() {
        val gate = BarcodeScanGate(continuousMode = true, rearmAbsenceMs = 850L)
        assertEquals("8901719110051", gate.onFrameResult(listOf("8901719110051"), 1000L))
        // Empty frames for 400ms (< 850ms)
        assertNull(gate.onFrameResult(emptyList(), 1100L))
        assertNull(gate.onFrameResult(emptyList(), 1400L))
        // Barcode returns -> absence timer resets, still locked
        assertNull(gate.onFrameResult(listOf("8901719110051"), 1450L))
        assertNull(gate.onFrameResult(emptyList(), 1900L)) // only 450ms since 1450L
        assertNull(gate.onFrameResult(listOf("8901719110051"), 1950L))
    }

    @Test
    fun disappearanceAndReappearance_fiveDeliberateScans_addsFive() {
        val gate = BarcodeScanGate(continuousMode = true, rearmAbsenceMs = 850L)
        val accepted = mutableListOf<String>()
        var t = 1000L
        repeat(5) {
            // Present for 500ms
            repeat(5) {
                gate.onFrameResult(listOf("8901719110051"), t)?.let { accepted.add(it) }
                t += 100L
            }
            // Absent for 950ms (>= 850ms)
            gate.onFrameResult(emptyList(), t)
            t += 950L
            gate.onFrameResult(emptyList(), t)
            t += 50L
        }
        assertEquals(5, accepted.size)
    }

    @Test
    fun differentBarcodesConsecutively_acceptedImmediately() {
        val gate = BarcodeScanGate(continuousMode = true, rearmAbsenceMs = 850L)
        assertEquals("111", gate.onFrameResult(listOf("111"), 1000L))
        assertEquals("222", gate.onFrameResult(listOf("222"), 1050L))
        assertEquals("333", gate.onFrameResult(listOf("333"), 1100L))
    }

    @Test
    fun twoBarcodesInOneFrame_locksFirstAndIgnoresWhileVisible() {
        val gate = BarcodeScanGate(continuousMode = true, rearmAbsenceMs = 850L)
        assertEquals("111", gate.onFrameResult(listOf("111", "222"), 1000L))
        assertNull(gate.onFrameResult(listOf("111", "222"), 1200L))
        assertNull(gate.onFrameResult(listOf("222", "111"), 1500L))
    }

    @Test
    fun singleScanMode_acceptsOnlyOnceUntilReset() {
        val gate = BarcodeScanGate(continuousMode = false)
        assertEquals("111", gate.onFrameResult(listOf("111"), 1000L))
        assertNull(gate.onFrameResult(listOf("222"), 5000L))
        gate.reset()
        assertEquals("222", gate.onFrameResult(listOf("222"), 6000L))
    }

    @Test
    fun concurrentCallbacks_onlyOneThreadAcceptsScan() {
        val gate = BarcodeScanGate(continuousMode = true, rearmAbsenceMs = 850L)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = (1..16).map {
                Callable { gate.onFrameResult(listOf("8901719110051"), 1000L) }
            }
            val results = pool.invokeAll(tasks).mapNotNull { it.get() }
            assertEquals(listOf("8901719110051"), results)
        } finally {
            pool.shutdown()
        }
    }
}
