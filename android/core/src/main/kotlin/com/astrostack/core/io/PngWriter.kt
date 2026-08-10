package com.astrostack.core.io

import com.astrostack.core.image.FloatImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Ecriture PNG 8 ou 16 bits, sans passer par `android.graphics.Bitmap`.
 *
 * Interet : le module `core` reste utilisable hors Android (tests, CLI), et
 * l'export 16 bits n'est de toute facon pas possible via Bitmap.
 */
object PngWriter {

    fun write(file: File, image: FloatImage, bitDepth: Int = 16) {
        file.outputStream().buffered(1 shl 18).use { write(it, image, bitDepth) }
    }

    fun write(out: OutputStream, image: FloatImage, bitDepth: Int = 16) {
        require(bitDepth == 8 || bitDepth == 16) { "PNG: profondeur $bitDepth non supportee" }
        val w = image.width
        val h = image.height
        val ch = image.channels
        val colorType = if (ch == 3) 2 else 0
        val bytesPerSample = bitDepth / 8
        val stride = w * ch * bytesPerSample

        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))

        val ihdr = ByteArrayOutputStream()
        writeInt(ihdr, w); writeInt(ihdr, h)
        ihdr.write(bitDepth); ihdr.write(colorType); ihdr.write(0); ihdr.write(0); ihdr.write(0)
        chunk(out, "IHDR", ihdr.toByteArray())

        // Filtre 1 (Sub) sur chaque ligne : bon compromis cout/compression sur
        // des degrades de fond de ciel, sans le cout d'une recherche adaptative.
        val raw = ByteArray((stride + 1) * h)
        val maxVal = if (bitDepth == 8) 255f else 65535f
        var p = 0
        val line = ByteArray(stride)
        for (y in 0 until h) {
            var q = 0
            for (x in 0 until w) {
                for (c in 0 until ch) {
                    val v = (image[c, x, y].coerceIn(0f, 1f) * maxVal + 0.5f).toInt()
                    if (bitDepth == 8) line[q++] = v.toByte()
                    else { line[q++] = (v ushr 8).toByte(); line[q++] = v.toByte() }
                }
            }
            raw[p++] = 1
            val bpp = ch * bytesPerSample
            for (i in 0 until stride) {
                val left = if (i >= bpp) line[i - bpp].toInt() else 0
                raw[p++] = ((line[i].toInt() - left) and 0xFF).toByte()
            }
        }

        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(raw); deflater.finish()
        val buf = ByteArrayOutputStream(raw.size / 2)
        val tmp = ByteArray(1 shl 16)
        while (!deflater.finished()) {
            val n = deflater.deflate(tmp)
            if (n > 0) buf.write(tmp, 0, n)
        }
        deflater.end()
        chunk(out, "IDAT", buf.toByteArray())
        chunk(out, "IEND", ByteArray(0))
    }

    private fun writeInt(o: ByteArrayOutputStream, v: Int) {
        o.write(v ushr 24); o.write(v ushr 16); o.write(v ushr 8); o.write(v)
    }

    private fun chunk(out: OutputStream, type: String, data: ByteArray) {
        val len = data.size
        out.write(byteArrayOf((len ushr 24).toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte()))
        val t = type.toByteArray(Charsets.US_ASCII)
        out.write(t); out.write(data)
        val crc = CRC32()
        crc.update(t); crc.update(data)
        val c = crc.value.toInt()
        out.write(byteArrayOf((c ushr 24).toByte(), (c ushr 16).toByte(), (c ushr 8).toByte(), c.toByte()))
    }
}
