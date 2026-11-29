package com.seakernel.android.scoreapp

import com.seakernel.android.scoreapp.database.CsvWriter
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

class CsvWriterTest {

    private val bom = CsvWriter.BYTE_ORDER_MARK

    private fun csv(vararg rows: List<Any?>): String {
        val out = ByteArrayOutputStream()
        val writer = CsvWriter(out)
        rows.forEach(writer::writeRow)
        writer.flush()
        return out.toString(Charsets.UTF_8.name())
    }

    @Test
    fun startsWithAByteOrderMarkAndEndsRowsWithCrlf() {
        assertEquals("${bom}a,b\r\n1,2\r\n", csv(listOf("a", "b"), listOf(1L, 2L)))
    }

    @Test
    fun writesUtf8() {
        val out = ByteArrayOutputStream()
        CsvWriter(out).apply { writeRow(listOf("é")); flush() }
        assertEquals(listOf(0xEF, 0xBB, 0xBF, 0xC3, 0xA9, 0x0D, 0x0A), out.toByteArray().map { it.toInt() and 0xFF })
    }

    @Test
    fun plainFieldsAreNotQuoted() {
        assertEquals("Bob", CsvWriter.escape("Bob"))
        assertEquals("Mary Ann", CsvWriter.escape("Mary Ann"))
        assertEquals("", CsvWriter.escape(""))
    }

    @Test
    fun commasAreQuoted() {
        assertEquals("\"Smith, Jo\"", CsvWriter.escape("Smith, Jo"))
    }

    @Test
    fun quotesAreDoubled() {
        assertEquals("\"The \"\"Ace\"\"\"", CsvWriter.escape("The \"Ace\""))
        assertEquals("\"\"\"\"", CsvWriter.escape("\""))
    }

    @Test
    fun lineBreaksAreQuoted() {
        assertEquals("\"Shot the moon\nthen passed\"", CsvWriter.escape("Shot the moon\nthen passed"))
        assertEquals("\"a\r\nb\"", CsvWriter.escape("a\r\nb"))
        assertEquals("\"a\rb\"", CsvWriter.escape("a\rb"))
    }

    @Test
    fun emojiAndAccentsAreKept() {
        assertEquals("😀 Émilie", CsvWriter.escape("😀 Émilie"))
        assertEquals("${bom}😀 Émilie,\"Zoë, Jr.\"\r\n", csv(listOf("😀 Émilie", "Zoë, Jr.")))
    }

    @Test
    fun nullIsAnEmptyCell() {
        assertEquals("", CsvWriter.format(null))
        assertEquals("${bom}1,,3\r\n", csv(listOf(1L, null, 3L)))
        assertEquals("${bom},\r\n", csv(listOf(null, null)))
    }

    @Test
    fun integersAreWrittenAsTheyAre() {
        assertEquals("0", CsvWriter.format(0L))
        assertEquals("-16776961", CsvWriter.format(-16776961L)) // An ARGB color
        assertEquals("9223372036854775807", CsvWriter.format(Long.MAX_VALUE))
    }

    @Test
    fun doublesAreInPlainNotation() {
        assertEquals("10000000000.0", CsvWriter.format(1.0E10))
        assertEquals("123456789012345680000.0", CsvWriter.format(1.2345678901234568E20))
        assertEquals("0.0000001", CsvWriter.format(1.0E-7))
        assertEquals("-2.5", CsvWriter.format(-2.5))
        assertEquals("0.1", CsvWriter.format(0.1))
        assertEquals("3.0", CsvWriter.format(3.0))
        assertEquals("0.0", CsvWriter.format(0.0))
        assertEquals("0.0", CsvWriter.format(-0.0))
        // 1.7976931348623157E308, all 309 digits of it
        assertEquals("17976931348623157" + "0".repeat(292) + ".0", CsvWriter.format(Double.MAX_VALUE))
    }

    @Test
    fun doublesReadBackTheSame() {
        for (value in listOf(1.0E10, 1.0E-7, 0.1, 1.0 / 3, -2.5, 1.2345678901234568E20, Double.MAX_VALUE, Double.MIN_VALUE)) {
            assertEquals(value, CsvWriter.format(value).toDouble(), 0.0)
        }
    }

    @Test
    fun infinityIsSpelledOut() {
        assertEquals("Infinity", CsvWriter.format(Double.POSITIVE_INFINITY))
        assertEquals("-Infinity", CsvWriter.format(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun blobsAreHex() {
        assertEquals("00FF7F", CsvWriter.format(byteArrayOf(0, -1, 127)))
    }

    @Test
    fun aRowWithEveryKindOfValue() {
        assertEquals(
            "${bom}1,\"Hearts, \"\"Friday\"\"\r\nNight\",,10000000000.0,😀\r\n",
            csv(listOf(1L, "Hearts, \"Friday\"\r\nNight", null, 1.0E10, "😀")),
        )
    }
}
