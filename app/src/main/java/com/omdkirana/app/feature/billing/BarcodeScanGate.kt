package com.omdkirana.app.feature.billing

/**
 * Thread-safe scan-lock and re-arm state machine for CameraX + ML Kit barcode analysis.
 *
 * Rules:
 * - Single-scan mode: accepts at most 1 barcode until reset().
 * - Continuous POS mode:
 *   - Accepts a barcode once and locks it while it remains visible (indefinitely).
 *   - Requires the locked barcode to be absent from frames continuously for [rearmAbsenceMs]
 *     (default 850 ms) before re-arming for the same barcode.
 *   - A different barcode (when the locked barcode is no longer visible) is accepted immediately.
 */
class BarcodeScanGate(
    private val continuousMode: Boolean,
    private val rearmAbsenceMs: Long = 850L
) {
    private val lock = Any()
    private var singleScanLocked = false
    private var lockedBarcode: String? = null
    private var absenceStartMillis: Long? = null

    fun onFrameResult(detectedBarcodes: List<String>, nowMillis: Long): String? = synchronized(lock) {
        val cleaned = detectedBarcodes.mapNotNull { it.trim().takeIf(String::isNotEmpty) }

        if (!continuousMode) {
            if (singleScanLocked || cleaned.isEmpty()) return@synchronized null
            singleScanLocked = true
            return@synchronized cleaned.first()
        }

        val currentLock = lockedBarcode
        if (currentLock == null) {
            if (cleaned.isEmpty()) return@synchronized null
            val accepted = cleaned.first()
            lockedBarcode = accepted
            absenceStartMillis = null
            return@synchronized accepted
        }

        // Same barcode is still visible in the frame -> keep lock active indefinitely.
        if (currentLock in cleaned) {
            absenceStartMillis = null
            return@synchronized null
        }

        // Locked barcode is not in this frame.
        // If a different barcode is present, switch lock and accept it immediately.
        if (cleaned.isNotEmpty()) {
            val nextBarcode = cleaned.first()
            lockedBarcode = nextBarcode
            absenceStartMillis = null
            return@synchronized nextBarcode
        }

        // Empty frame: track continuous absence duration before re-arming.
        val start = absenceStartMillis
        if (start == null) {
            absenceStartMillis = nowMillis
        } else if (nowMillis - start >= rearmAbsenceMs) {
            lockedBarcode = null
            absenceStartMillis = null
        }
        null
    }

    fun reset() = synchronized(lock) {
        singleScanLocked = false
        lockedBarcode = null
        absenceStartMillis = null
    }
}
