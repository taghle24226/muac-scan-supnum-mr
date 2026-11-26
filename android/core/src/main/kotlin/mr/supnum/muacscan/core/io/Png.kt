package mr.supnum.muacscan.core.io

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * Minimal PNG writer for 16-bit greyscale images (raw depth in mm and confidence, §2.6).
 * Android's Bitmap cannot encode 16-bit PNG, hence this pure implementation (readable by OpenCV
 * `cv2.imread(path, cv2.IMREAD_UNCHANGED)` and by `javax.imageio`).
 */
object Png {
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)

    fun gray16(width: Int, height: Int, values: IntArray): ByteArray {
        require(values.size == width * height) { "size mismatch" }
        val raw = ByteArrayOutputStream(height * (1 + 2 * width))
        for (y in 0 until height) {
            raw.write(0) // filter: none
            for (x in 0 until width) {
                val v = values[y * width + x].coerceIn(0, 0xFFFF)
                raw.write(v ushr 8); raw.write(v and 0xFF)
            }
        }
        val idat = ByteArrayOutputStream()
        DeflaterOutputStream(idat, Deflater(Deflater.BEST_SPEED)).use { it.write(raw.toByteArray()) }
        val out = ByteArrayOutputStream()
        out.write(SIGNATURE)
        val ihdr = ByteArrayOutputStream()
        DataOutputStream(ihdr).apply {
            writeInt(width); writeInt(height)
            writeByte(16) // bit depth
            writeByte(0) // colour type: greyscale
            writeByte(0); writeByte(0); writeByte(0) // compression, filter, interlace
        }
        chunk(out, "IHDR", ihdr.toByteArray())
        chunk(out, "IDAT", idat.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val d = DataOutputStream(out)
        d.writeInt(data.size)
        val t = type.toByteArray(Charsets.US_ASCII)
        d.write(t); d.write(data)
        val crc = CRC32().apply { update(t); update(data) }
        d.writeInt(crc.value.toInt())
    }
}
