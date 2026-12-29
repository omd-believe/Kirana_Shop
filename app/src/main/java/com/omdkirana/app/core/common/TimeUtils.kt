package com.omdkirana.app.core.common

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

object IdGenerator {
    fun newUuid(): String = UUID.randomUUID().toString()

    fun newInvoiceNumber(prefix: String, sequenceNumber: Long, epochMillis: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
        val yy = (cal.get(Calendar.YEAR) % 100).toString().padStart(2, '0')
        val mm = (cal.get(Calendar.MONTH) + 1).toString().padStart(2, '0')
        val dd = cal.get(Calendar.DAY_OF_MONTH).toString().padStart(2, '0')
        val seq = sequenceNumber.toString().padStart(4, '0')
        val cleanPrefix = prefix.ifBlank { "INV" }.uppercase(Locale.ENGLISH)
        return "$cleanPrefix-$yy$mm$dd-$seq"
    }
}

object TimeUtils {
    private val dateTimeFormat = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)
    private val dateOnlyFormat = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH)
    private val timeOnlyFormat = SimpleDateFormat("hh:mm a", Locale.ENGLISH)
    private val dayKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH)

    fun formatDateTime(epochMillis: Long): String = dateTimeFormat.format(Date(epochMillis))
    fun formatDate(epochMillis: Long): String = dateOnlyFormat.format(Date(epochMillis))
    fun formatTime(epochMillis: Long): String = timeOnlyFormat.format(Date(epochMillis))
    fun dayKey(epochMillis: Long = System.currentTimeMillis()): String = dayKeyFormat.format(Date(epochMillis))

    fun startOfDayMillis(epochMillis: Long = System.currentTimeMillis()): Long {
        return Calendar.getInstance().apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun endOfDayMillis(epochMillis: Long = System.currentTimeMillis()): Long {
        return Calendar.getInstance().apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }
}
