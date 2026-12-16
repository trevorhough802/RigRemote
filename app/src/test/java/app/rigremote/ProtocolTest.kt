package app.rigremote

import app.rigremote.protocol.Analytics
import app.rigremote.protocol.Commands
import app.rigremote.protocol.Crc16
import app.rigremote.protocol.HeatingProfile
import app.rigremote.protocol.Incoming
import app.rigremote.protocol.Parser
import app.rigremote.protocol.SettingsFrame
import app.rigremote.protocol.TempUnit
import app.rigremote.protocol.fToC
import app.rigremote.protocol.parseHex
import app.rigremote.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    @Test fun clockSyncMatchesDocumentedExample() {
        assertEquals("B1 09 07 EA 0C 0B 12 05 B1", Commands.clockSync(2026, 12, 11, 18, 5).toHex())
    }

    @Test fun presetTempEncoding() {
        // 500 F = 0x01F4, 260 C = 0x0104
        assertEquals("B3 08 02 01 F4 01 04 B3", Commands.presetTemp(2, 500, fToC(500)).toHex())
    }

    @Test fun holdAndProfile() {
        assertEquals("B7 06 01 00 1E B7", Commands.presetHold(1, 30).toHex())
        assertEquals("B5 05 03 F1 B5", Commands.presetProfile(3, HeatingProfile.CUSTOM).toHex())
    }

    @Test fun settingsFrameLayout() {
        val f = Commands.settings(
            SettingsFrame(
                preset = 2, lightMode = 12, autoOffMinutes = 5, unit = TempUnit.F, sessionOn = true,
                haptics = true, sessionExtend = 0, brightness = 80, tempShift = -10,
            )
        )
        assertEquals(20, f.size)
        assertEquals("B9 14 00 02 00 00 0C 00 05 0F AA AA 00 50 F6 00 00 00 00 B9", f.toHex())
    }

    @Test fun renameSplitsInto17And12() {
        val (a, b) = Commands.rename("My Rig")
        assertEquals(20, a.size); assertEquals(15, b.size)
        assertEquals(0xD1, a[0].toInt() and 0xFF); assertEquals(0xD1, a[19].toInt() and 0xFF)
        assertEquals('M'.code, a[2].toInt())
        assertEquals(0, b[2].toInt())
    }

    @Test fun parsesStatus() {
        val raw = parseHex("A9 14 FB 03 00 00 0C AA 05 04 01 C2 0F 1E AA 00 4B 00 64 A9")!!
        val s = (Parser.parse(raw) as Incoming.Status).s
        assertEquals(-5, s.tempShift)
        assertEquals(3, s.preset)
        assertEquals(12, s.lightMode)
        assertEquals(450, s.liveTemp)
        assertEquals(TempUnit.F, s.unit)
        assertEquals(75, s.battery)
        assertEquals(false, s.charging)
        assertEquals(100, s.brightness)
        assertTrue(s.haptics)
        assertTrue(s.sessionActive)
    }

    @Test fun parsesAnalyticsDabCount() {
        val raw = parseHex("A2 14 01 C2 00 E6 04 D2 00 0C 00 21 A1 0C 00 10 00 01 00 A2")!!
        val upd = Parser.parse(raw) as Incoming.AnalyticsUpdate
        val a = upd.apply(Analytics())
        assertEquals(1234, a.totalHeatingCycles)
        assertEquals(450, a.favoriteTempF)
    }

    @Test fun parsesOtaAck() {
        val ack = Parser.parse(byteArrayOf('O'.code.toByte(), 'K'.code.toByte(), 0x12, 0x34, 0x12, 0x34))
        assertEquals(Incoming.OtaAck(0x1234, 0x1234), ack)
    }

    @Test fun crc16KnownVector() {
        assertEquals(0x29B1, Crc16.ccittFalse("123456789".toByteArray()))
    }

    @Test fun parseHexAcceptsTheUsualWaysOfWritingBytes() {
        val want = listOf(0xB2, 0x04, 0xFF, 0xB2)
        for (t in listOf("B2 04 FF B2", "b2 04 ff b2", "B204FFB2", "0xB2,0x04,0xFF,0xB2", "  B2  04\nFF:B2 ", "B204 FFB2")) {
            assertEquals(t, want, parseHex(t)!!.map { it.toInt() and 0xFF })
        }
    }

    @Test fun parseHexRejectsAmbiguousInputInsteadOfGuessing() {
        // Each of these used to be "repaired" into different bytes than were meant.
        for (t in listOf("A B C D", "B2 4 FF B2", "B2 O4 FF", "B2 G4", "B2-04", "0x", "", "   ")) {
            assertNull(t, parseHex(t))
        }
    }
}
