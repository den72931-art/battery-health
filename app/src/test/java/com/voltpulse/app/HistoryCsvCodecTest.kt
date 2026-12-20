package com.voltpulse.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryCsvCodecTest {
    private val header = "type,timestamp,start_level,end_level,temperature_c,voltage_mv,current_ma,status,power_source,charge_counter_uah,screen_on,session_type,end_timestamp"
    private val legacyHeader = header.substringBeforeLast(",")

    @Test fun parsesCurrentExportAndPreservesSessionEndTimestamp() {
        val csv = "$header\n" +
            "sample,1700000000000,80,,31.5,4000,250.0,Discharging,Battery,3200000,screen_off,,\n" +
            "session,1700000000000,80,65,,,,,,,,Discharging,1700003600000\n"
        val result = HistoryCsvCodec.parse(csv)
        assertEquals(1, result.samples.size)
        assertEquals(80, result.samples.single().level)
        assertEquals(false, result.samples.single().screenOn)
        assertEquals(2, result.sessions.size)
        assertEquals("Discharging", result.sessions.single().type)
        assertEquals(1700003600000L, result.sessions.first().end)\n        assertNull(result.sessions.last().end)
    }

    @Test fun acceptsLegacyExportsWithoutSessionEndTimestamp() {
        val csv = "$legacyHeader\n" +
            "session,1700000000000,80,65,,,,,,,,Discharging\n"
        val session = HistoryCsvCodec.parse(csv).sessions.single()
        assertEquals("Discharging", session.type)
        assertNull(session.end)
    }

    @Test fun acceptsQuotedCommasAndEscapedQuotes() {
        val csv = "$header\n" +
            "sample,1700000000000,50,,30,4000,100,\"Discharging, normal\",\"Battery \"\"main\"\"\",,,,\n"
        val result = HistoryCsvCodec.parse(csv)
        assertEquals("Discharging, normal", result.samples.single().status)
        assertEquals("Battery \"main\"", result.samples.single().source)
    }

    @Test fun rejectsWrongHeaderAndInvalidLevels() {
        assertTrue(runCatching { HistoryCsvCodec.parse("a,b,c") }.isFailure)
        val invalid = "$header\nsample,1700000000000,150,,,,,,,,,,"
        assertTrue(runCatching { HistoryCsvCodec.parse(invalid) }.isFailure)
    }

    @Test fun keepsMissingOptionalFieldsNull() {
        val csv = "$header\nsample,1700000000000,50,,,,,,,,,,"
        val sample = HistoryCsvCodec.parse(csv).samples.single()
        assertNull(sample.temperatureC)
        assertNull(sample.chargeCounterUah)
    }
}
