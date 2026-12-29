package home.pocketprinter

/**
 * The printer's messages as bytes in and bytes out, no Bluetooth here.
 * Ported from github.com/mvidner/thermal-printer-ble (MIT, see licenses/).
 */
object Protocol {
    const val DEVICE_NAME = "Thermo Printer"
    const val WIDTH = 384 // dots per row
    const val ROW_BYTES = WIDTH / 8
    const val NONCE_LENGTH = 10

    private fun frame(vararg fields: Int) = ByteArray(12) { fields.getOrElse(it) { 0 }.toByte() }

    fun crc16(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) { crc = (if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1) and 0xFFFF }
        }
        return crc
    }

    private fun authCrcs(nonce: ByteArray, mac: ByteArray): List<Int> {
        require(nonce.size == NONCE_LENGTH)
        return nonce.map { crc16(byteArrayOf(it) + mac) }
    }

    fun infoRequest() = frame(0x5A, 0x01)
    fun authChallenge(nonce: ByteArray) = frame(0x5A, 0x0A, *nonce.map { it.toInt() }.toIntArray())
    fun authAnswer(nonce: ByteArray, mac: ByteArray) =
        frame(0x5A, 0x0B, *authCrcs(nonce, mac).map { it shr 8 }.toIntArray())

    fun expectedAuthReply(nonce: ByteArray, mac: ByteArray) =
        authCrcs(nonce, mac).map { it.toByte() }.toByteArray()

    fun density(level: Int): ByteArray {
        require(level in 0..6)
        return byteArrayOf(0x5A, 0x0C, level.toByte())
    }

    fun startJob(packets: Int, maxDots: Int) =
        frame(0x5A, 0x04, packets shr 8, packets, 0, 0, minOf(maxDots, 255))

    fun endJob(packets: Int) = frame(0x5A, 0x04, packets shr 8, packets, 1, 0)

    /** The most black dots in any one row. */
    fun maxDots(rows: ByteArray): Int = (rows.indices step ROW_BYTES).maxOfOrNull { start ->
        (start until start + ROW_BYTES).sumOf { (rows[it].toInt() and 0xFF).countOneBits() }
    } ?: 0

    /** [rows] is 48 bytes per row, leftmost dot in the highest bit, 1 = black. */
    fun dataPackets(rows: ByteArray, payload: Int): List<ByteArray> {
        require(rows.isNotEmpty() && rows.size % ROW_BYTES == 0)
        var count = (rows.size + payload - 1) / payload
        count += count % 2 // the official app always sends an even number
        require(count <= 0xFFFF) { "Too long to print" }
        return List(count) { i ->
            ByteArray(payload + 4).also { p ->
                p[0] = 0x55
                p[1] = (i shr 8).toByte()
                p[2] = i.toByte()
                val from = i * payload
                if (from < rows.size) rows.copyInto(p, 3, from, minOf(from + payload, rows.size))
            }
        }
    }

    sealed interface Message
    class DeviceInfo(val mac: ByteArray, val payload: Int) : Message
    class AuthReply(val bytes: ByteArray) : Message
    data class AuthResult(val accepted: Boolean) : Message
    data class Status(val battery: Int, val noPaper: Boolean, val hot: Boolean) : Message
    data object Pause : Message
    data class Resume(val index: Int) : Message
    data class JobComplete(val packets: Int) : Message
    data object Disconnected : Message // never sent by the printer, see Printer.kt

    fun parse(d: ByteArray): Message? {
        if (d.size < 2 || d[0].toInt() != 0x5A) return null
        fun u8(i: Int) = d[i].toInt() and 0xFF
        fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
        return when (u8(1)) {
            0x01 -> if (d.size >= 12) DeviceInfo(d.copyOfRange(4, 10), if (u8(11) == 0xA4) 104 else 96) else null
            0x02 -> if (d.size >= 6) Status(u8(2), u8(3) != 0, u8(5) != 0) else null
            0x05 -> if (d.size >= 4) Resume(u16(2)) else null
            0x06 -> if (d.size >= 4) JobComplete(u16(2)) else null
            0x08 -> Pause
            0x0A -> if (d.size >= 12) AuthReply(d.copyOfRange(2, 12)) else null
            0x0B -> if (d.size >= 3) AuthResult(u8(2) == 1) else null
            else -> null
        }
    }
}
