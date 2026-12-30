package com.seakernel.android.scoreapp.database

import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.math.BigDecimal
import java.util.Locale

/**
 * Writes CSV (RFC 4180) the way spreadsheets open it best: UTF-8 with a byte order mark, so Excel reads accented and
 * emoji names correctly, and CRLF line endings. Values are written as they're stored: null as an empty cell, and
 * doubles in plain notation.
 *
 * It doesn't close [out], so several files can be written into one zip. Call [flush] when a file is done.
 */
class CsvWriter(out: OutputStream) {
    private val writer: Writer = OutputStreamWriter(out, Charsets.UTF_8).buffered()

    init {
        writer.write(BYTE_ORDER_MARK)
    }

    fun writeRow(values: List<Any?>) {
        values.forEachIndexed { index, value ->
            if (index > 0) writer.write(",")
            writer.write(escape(format(value)))
        }
        writer.write(LINE_END)
    }

    fun flush() = writer.flush()

    companion object {
        val BYTE_ORDER_MARK = Char(0xFEFF).toString()
        const val LINE_END = "\r\n"

        /** Quotes a field that has a comma, quote, or line break in it, doubling its quotes */
        fun escape(field: String): String {
            if (field.none { it == ',' || it == '"' || it == '\r' || it == '\n' }) return field
            return "\"" + field.replace("\"", "\"\"") + "\""
        }

        /** A stored value as text: null is empty, doubles are written out in full (never like 1.0E10) */
        fun format(value: Any?): String = when (value) {
            null -> ""
            is Double -> formatDouble(value)
            is Float -> formatDouble(value.toDouble())
            is ByteArray -> value.joinToString("") { String.format(Locale.ROOT, "%02X", it) }
            else -> value.toString()
        }

        /**
         * Plain notation, with the shortest digits that read back as the same double, like SQLite shows a REAL:
         * 3.0, 2.5, 10000000000.0, 0.00001
         */
        fun formatDouble(value: Double): String {
            if (value.isNaN() || value.isInfinite()) return value.toString()
            val plain = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
            return if (plain.contains('.')) plain else "$plain.0"
        }
    }
}
