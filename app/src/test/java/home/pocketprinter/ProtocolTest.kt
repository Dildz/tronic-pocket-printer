package home.pocketprinter

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

/** Expected values are from a recording of the official app printing (thermal-printer-ble, MIT). */
class ProtocolTest {
    private val mac = "260813008cb3".hexToByteArray()
    private val nonce = "1fab781525fba7222070".hexToByteArray()

    @Test fun handshake() {
        assertEquals("5a0100000000000000000000", Protocol.infoRequest().toHexString())
        assertEquals("5a0a1fab781525fba7222070", Protocol.authChallenge(nonce).toHexString())
        assertEquals("5a0b4e7de4bde4972ffd9d77", Protocol.authAnswer(nonce, mac).toHexString())
        assertEquals("60d23e2ea345b9e70493", Protocol.expectedAuthReply(nonce, mac).toHexString())
    }

    @Test fun job() {
        assertEquals("5a0c05", Protocol.density(5).toHexString())
        assertEquals("5a0401280000ff0000000000", Protocol.startJob(296, 384).toHexString())
        assertEquals("5a0401280100000000000000", Protocol.endJob(296).toHexString())
    }

    @Test fun replies() {
        val info = Protocol.parse("5a010003260813008cb30100".hexToByteArray()) as Protocol.DeviceInfo
        assertArrayEquals(mac, info.mac)
        assertEquals(96, info.payload)
        assertEquals(Protocol.Status(94, false, false), Protocol.parse("5a025e000000000303250000".hexToByteArray()))
        assertEquals(Protocol.AuthResult(true), Protocol.parse("5a0b01000000000000000000".hexToByteArray()))
        assertEquals(Protocol.Pause, Protocol.parse("5a0800000000000000000000".hexToByteArray()))
        assertEquals(Protocol.Resume(0x5F), Protocol.parse("5a05005f0100000000000000".hexToByteArray()))
        assertEquals(Protocol.JobComplete(296), Protocol.parse("5a0601280100000000000000".hexToByteArray()))
        assertNull(Protocol.parse(byteArrayOf(0x5A)))
    }

    @Test fun dithering() {
        for (mode in Dither.entries) {
            fun black(gray: Int) = dither(IntArray(64 * 64) { gray }, 64, mode).count { it } / 4096.0
            assertEquals("$mode white", 0.0, black(255), 0.0)
            assertEquals("$mode black", 1.0, black(0), 0.0)
            assertEquals("$mode grey", 0.5, black(128), 0.05)
        }
    }

    @Test fun trimsEmptyPaper() {
        val rows = ByteArray(48 * 100)
        assertNull(inkedRows(rows))
        rows[48 * 50 + 47] = 1
        assertEquals(42..58, inkedRows(rows))
        rows[0] = 1
        rows[48 * 99] = 1
        assertEquals(0..99, inkedRows(rows))
    }

    @Test fun snapping() {
        assertEquals(100f, snap(94f, listOf(0f, 100f), 8f))
        assertEquals(10f, snap(8f, listOf(0f, 10f), 8f)) // the nearest, not the first
        assertNull(snap(50f, listOf(0f, 100f), 8f))
        assertNull(snap(50f, emptyList(), 8f))
    }

    @Test fun savingNotes() {
        val dir = java.nio.file.Files.createTempDirectory("notes").toFile()
        val store = NoteStore(dir)
        val items = listOf(
            Frame("cat"), Stroke(listOf(Offset(1.5f, 2f), Offset(3f, 4f)), 9f, true),
            Thing(newId(), 10f, 20f, 1.25f, -30f, text = "Zażółć \"x\"\nline", font = 2), Thing(newId(), 5f, 6f, sticker = "1 Party/1F382.png"),
            Thing(newId(), 7f, 8f, picture = "1.jpg", style = Dither.GRID), Thing(newId(), 9f, 9f, text = "a", outline = true, wide = true),
        )
        store.write(Page(7, items, 640, 40..680))
        val back = store.all().single()
        assertEquals(7L, back.file)
        assertEquals(640, back.height)
        assertEquals(40..680, back.cut)
        assertEquals(items[0], back.items[0])
        (back.items[1] as Stroke).let { assertEquals((items[1] as Stroke).points, it.points); assertEquals(9f, it.width); assertTrue(it.eraser) }
        for (i in 2..5) assertEquals((items[i] as Thing).copy(id = 0), (back.items[i] as Thing).copy(id = 0))
        store.write(Page(7, emptyList(), 640)) // an emptied note goes away
        assertTrue(store.all().isEmpty())
        dir.deleteRecursively()
    }

    @Test fun issues() {
        val file = java.io.File.createTempFile("issues", ".json").apply { delete() }
        val issues = Issues(file)
        assertTrue(issues.all().isEmpty())
        val a = Issue(1, "Problem", "It \"broke\"\nż", "2026-12-29 11:00", "2.0", error = "x")
        issues.add(a); issues.add(a.copy(id = 2, kind = "Idea"))
        issues.delete(2)
        assertEquals(listOf(a), issues.all())
        file.delete()
    }

    @Test fun templateIdsAreUnique() = assertEquals(TEMPLATES.size, TEMPLATES_BY_ID.size)

    @Test fun packets() {
        val packets = Protocol.dataPackets(ByteArray(48) { -1 }, 96)
        assertEquals(2, packets.size) // padded to an even number
        assertEquals("550000", packets[0].copyOf(3).toHexString())
        assertEquals("550001", packets[1].copyOf(3).toHexString())
        assertTrue(packets.all { it.size == 100 && it.last() == 0.toByte() })
        assertEquals(384, Protocol.maxDots(ByteArray(48) { -1 }))
    }

    @Test fun bannerLengthGoesInWholeCentimetres() {
        assertEquals(listOf(880, 720, 480, 400, 80), listOf(stepLength(800, true), stepLength(800, false), stepLength(424, true), stepLength(424, false), stepLength(80, false)))
    }
}
