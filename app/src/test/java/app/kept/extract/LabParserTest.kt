package app.kept.extract

import app.kept.extract.LabParser.Box
import app.kept.extract.LabParser.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabParserTest {
    private val report = """
        Sussex Pathology | Royal Sussex County Hospital
        Patient | Maya Hart | DOB | 14/03/1974
        Date collected | 18/11/2026
        Test | Result | Units | Reference range | Flag
        Thyroid Stimulating Hormone (TSH) | 6.8 | mIU/L | 0.40 - 4.00 | H
        Free T4 | 11.2 | pmol/L | 12.0 - 22.0 | L
        Vitamin D, 25-Hydroxy | 14.2 | nmol/L | 50 - 125
        LDL Cholesterol | 3.9 | mmol/L | < 3.0
        HDL Cholesterol | 1.4 | mmol/L | > 1.2
        Haemoglobin | 128 g/L | 115 - 165
        Tel 01273 696955 | Brighton BN2 5BE
    """.trimIndent()

    @Test fun readsResultsAndWorksOutStatusInCode() {
        val r = LabParser.parse(report).associateBy { it.key }
        assertEquals(setOf("tsh", "freet4", "vitamind", "ldl", "hdl", "haemoglobin"), r.keys)
        assertEquals("6.8", r["tsh"]!!.value); assertEquals("mIU/L", r["tsh"]!!.unit); assertEquals("0.40 – 4.00", r["tsh"]!!.range)
        assertEquals(Status.HIGH, r["tsh"]!!.status)
        assertEquals(Status.LOW, r["freet4"]!!.status)
        assertEquals(Status.LOW, r["vitamind"]!!.status)
        assertEquals(Status.HIGH, r["ldl"]!!.status); assertEquals(3.0, r["ldl"]!!.high)
        assertEquals(Status.IN_RANGE, r["hdl"]!!.status); assertEquals(1.2, r["hdl"]!!.low)
        assertEquals(Status.IN_RANGE, r["haemoglobin"]!!.status); assertEquals("g/L", r["haemoglobin"]!!.unit)
    }

    @Test fun headersDatesAndAddressesAreNotResults() {
        val keys = LabParser.parse(report).map { it.name }
        assertTrue(keys.none { it.startsWith("Test") || it.startsWith("Date") || it.startsWith("Patient") || it.startsWith("Tel") })
    }

    @Test fun rowsRebuildATableFromPositions() {
        // ML Kit returns columns as separate lines; their heights put them back on one row.
        val lines = listOf(Box(40, 100, 260, 130, "TSH"), Box(400, 102, 460, 128, "6.8"), Box(500, 101, 580, 129, "mIU/L"),
            Box(620, 100, 760, 130, "0.40 - 4.00"), Box(40, 150, 200, 180, "Free T4"), Box(400, 152, 470, 178, "11.2"))
        assertEquals("TSH | 6.8 | mIU/L | 0.40 - 4.00\nFree T4 | 11.2", LabParser.rows(lines))
    }

    @Test fun sameTestAcrossLabs() {
        assertEquals(LabParser.keyOf("TSH"), LabParser.keyOf("Thyroid Stimulating Hormone (TSH)"))
        assertEquals(LabParser.keyOf("25-OH Vitamin D"), LabParser.keyOf("Vitamin D, 25-Hydroxy"))
        assertNull(LabParser.parse("Thyroid Stimulating Hormone | pending").firstOrNull())
    }

    @Test fun unitsOcrMisreadsAreFixed() {
        val r = LabParser.parse("Thyroid Stimulating Hormone (TSH) | 6.8 | mlUL | 0.40 - 4.00\nSodium | 138 | mmo/L | 133 - 146\nFree T4 | 11.2 | pmol/L | 12.0- 22.0\nTotal Cholesterol | 5.6 | mmo/L | <5.0")
            .associateBy { it.key }
        assertEquals("mIU/L", r["tsh"]!!.unit); assertEquals("mmol/L", r["sodium"]!!.unit)
        assertEquals(Status.LOW, r["freet4"]!!.status); assertEquals(Status.HIGH, r["cholesterol"]!!.status)
    }
}
