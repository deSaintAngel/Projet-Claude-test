package com.astrostack.core.io

import com.astrostack.core.image.AstroImage
import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.ImageMeta
import java.io.File
import java.io.OutputStream
import java.util.zip.Inflater

/**
 * TIFF baseline : lecture 8/16/32 bits (entier ou flottant), mono ou RGB,
 * non compresse, Deflate ou LZW ; ecriture 16 bits non compresse.
 *
 * C'est le format d'echange de facto avec Siril, GraXpert, StarNet et
 * PixInsight : indispensable pour permettre des allers-retours avec un
 * poste fixe.
 */
object TiffIO {

    val EXTENSIONS = setOf("tif", "tiff")

    private const val TAG_WIDTH = 256
    private const val TAG_LENGTH = 257
    private const val TAG_BITS = 258
    private const val TAG_COMPRESSION = 259
    private const val TAG_PHOTOMETRIC = 262
    private const val TAG_STRIP_OFFSETS = 273
    private const val TAG_SAMPLES = 277
    private const val TAG_ROWS_PER_STRIP = 278
    private const val TAG_STRIP_COUNTS = 279
    private const val TAG_PLANAR = 284
    private const val TAG_PREDICTOR = 317
    private const val TAG_SAMPLE_FORMAT = 339

    fun isTiff(source: ImageSource): Boolean = source.extension in EXTENSIONS

    private class Reader(val b: ByteArray, val little: Boolean) {
        fun u16(p: Int): Int = if (little)
            (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)
        else (b[p + 1].toInt() and 0xFF) or ((b[p].toInt() and 0xFF) shl 8)

        fun i32(p: Int): Int = if (little)
            (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
                ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)
        else (b[p + 3].toInt() and 0xFF) or ((b[p + 2].toInt() and 0xFF) shl 8) or
            ((b[p + 1].toInt() and 0xFF) shl 16) or ((b[p].toInt() and 0xFF) shl 24)
    }

    fun read(source: ImageSource): AstroImage {
        val bytes = source.open().use { it.readBytes() }
        require(bytes.size > 8) { "TIFF tronque" }
        val little = when {
            bytes[0] == 'I'.code.toByte() && bytes[1] == 'I'.code.toByte() -> true
            bytes[0] == 'M'.code.toByte() && bytes[1] == 'M'.code.toByte() -> false
            else -> throw IllegalArgumentException("Signature TIFF absente (${source.name})")
        }
        val r = Reader(bytes, little)
        require(r.u16(2) == 42) { "TIFF: version non supportee (BigTIFF ?)" }
        val ifd = r.i32(4)

        val entries = HashMap<Int, LongArray>()
        val count = r.u16(ifd)
        for (i in 0 until count) {
            val p = ifd + 2 + i * 12
            val tag = r.u16(p)
            val type = r.u16(p + 2)
            val n = r.i32(p + 4)
            val sizeOf = when (type) { 1, 2, 6, 7 -> 1; 3, 8 -> 2; 4, 9, 11 -> 4; 5, 10, 12 -> 8; else -> 1 }
            val total = sizeOf * n
            val base = if (total <= 4) p + 8 else r.i32(p + 8)
            val vals = LongArray(n)
            for (k in 0 until n) {
                val q = base + k * sizeOf
                if (q + sizeOf > bytes.size) break
                vals[k] = when (type) {
                    1, 2, 6, 7 -> (bytes[q].toLong() and 0xFF)
                    3, 8 -> r.u16(q).toLong()
                    else -> r.i32(q).toLong()
                }
            }
            entries[tag] = vals
        }

        fun tag(t: Int, def: Long): Long = entries[t]?.firstOrNull() ?: def

        val w = tag(TAG_WIDTH, 0).toInt()
        val h = tag(TAG_LENGTH, 0).toInt()
        require(w > 0 && h > 0) { "TIFF: dimensions invalides" }
        val samples = tag(TAG_SAMPLES, 1).toInt()
        val bits = (entries[TAG_BITS]?.firstOrNull() ?: 8L).toInt()
        val compression = tag(TAG_COMPRESSION, 1).toInt()
        val planar = tag(TAG_PLANAR, 1).toInt()
        val predictor = tag(TAG_PREDICTOR, 1).toInt()
        val sampleFormat = tag(TAG_SAMPLE_FORMAT, 1).toInt()
        val rowsPerStrip = tag(TAG_ROWS_PER_STRIP, h.toLong()).toInt().coerceAtLeast(1)
        val offsets = entries[TAG_STRIP_OFFSETS] ?: throw IllegalArgumentException("TIFF: StripOffsets absent")
        val counts = entries[TAG_STRIP_COUNTS] ?: throw IllegalArgumentException("TIFF: StripByteCounts absent")
        require(planar == 1) { "TIFF: PlanarConfiguration=2 non supporte" }
        require(samples == 1 || samples >= 3) { "TIFF: SamplesPerPixel=$samples non supporte" }
        require(bits == 8 || bits == 16 || bits == 32) { "TIFF: $bits bits non supporte" }

        val bytesPerSample = bits / 8
        val lineBytes = w * samples * bytesPerSample
        val raster = ByteArray(lineBytes * h)
        var dst = 0
        for (s in offsets.indices) {
            val off = offsets[s].toInt()
            val len = counts[s].toInt()
            val rows = minOf(rowsPerStrip, h - s * rowsPerStrip)
            if (rows <= 0) break
            val expected = rows * lineBytes
            val chunk = when (compression) {
                1 -> bytes.copyOfRange(off, minOf(bytes.size, off + len))
                8, 32946 -> inflate(bytes, off, len, expected)
                5 -> lzwDecode(bytes, off, len, expected)
                else -> throw IllegalArgumentException("TIFF: compression $compression non supportee")
            }
            val copy = minOf(chunk.size, raster.size - dst)
            System.arraycopy(chunk, 0, raster, dst, copy)
            dst += copy
        }

        if (predictor == 2) applyHorizontalPredictor(raster, w, h, samples, bytesPerSample, lineBytes, little)

        val channels = if (samples >= 3) 3 else 1
        val img = FloatImage(w, h, channels)
        val maxVal = when (bits) { 8 -> 255f; 16 -> 65535f; else -> 1f }
        for (y in 0 until h) {
            val rowBase = y * lineBytes
            for (x in 0 until w) {
                for (c in 0 until channels) {
                    val p = rowBase + (x * samples + c) * bytesPerSample
                    val v = when {
                        bits == 8 -> (raster[p].toInt() and 0xFF) / maxVal
                        bits == 16 -> readU16(raster, p, little) / maxVal
                        sampleFormat == 3 -> Float.fromBits(readI32(raster, p, little))
                        else -> readI32(raster, p, little).toLong().let {
                            ((it and 0xFFFFFFFFL).toDouble() / 4294967295.0).toFloat()
                        }
                    }
                    img[c, x, y] = v
                }
            }
        }
        return AstroImage(img, ImageMeta(name = source.name, bitDepth = bits))
    }

    private fun readU16(b: ByteArray, p: Int, little: Boolean): Float =
        if (little) ((b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)).toFloat()
        else ((b[p + 1].toInt() and 0xFF) or ((b[p].toInt() and 0xFF) shl 8)).toFloat()

    private fun readI32(b: ByteArray, p: Int, little: Boolean): Int =
        if (little) (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
            ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)
        else (b[p + 3].toInt() and 0xFF) or ((b[p + 2].toInt() and 0xFF) shl 8) or
            ((b[p + 1].toInt() and 0xFF) shl 16) or ((b[p].toInt() and 0xFF) shl 24)

    private fun applyHorizontalPredictor(
        raster: ByteArray, w: Int, h: Int, samples: Int, bps: Int, lineBytes: Int, little: Boolean,
    ) {
        for (y in 0 until h) {
            val base = y * lineBytes
            for (x in 1 until w) {
                for (c in 0 until samples) {
                    val cur = base + (x * samples + c) * bps
                    val prev = base + ((x - 1) * samples + c) * bps
                    when (bps) {
                        1 -> raster[cur] = ((raster[cur].toInt() + raster[prev].toInt()) and 0xFF).toByte()
                        2 -> {
                            val v = (readU16(raster, cur, little).toInt() + readU16(raster, prev, little).toInt()) and 0xFFFF
                            if (little) { raster[cur] = v.toByte(); raster[cur + 1] = (v ushr 8).toByte() }
                            else { raster[cur] = (v ushr 8).toByte(); raster[cur + 1] = v.toByte() }
                        }
                    }
                }
            }
        }
    }

    private fun inflate(src: ByteArray, off: Int, len: Int, expected: Int): ByteArray {
        val inf = Inflater()
        inf.setInput(src, off, len)
        val out = ByteArray(expected)
        var n = 0
        while (!inf.finished() && n < expected) {
            val r = inf.inflate(out, n, expected - n)
            if (r == 0) break
            n += r
        }
        inf.end()
        return out
    }

    /** LZW TIFF (codes MSB-first, early change de 1). */
    private fun lzwDecode(src: ByteArray, off: Int, len: Int, expected: Int): ByteArray {
        val out = ByteArray(expected)
        var outPos = 0
        val dict = arrayOfNulls<ByteArray>(4096)
        for (i in 0 until 256) dict[i] = byteArrayOf(i.toByte())
        var next = 258
        var codeSize = 9
        var bitPos = 0
        var prev: ByteArray? = null
        val totalBits = len * 8

        fun readCode(): Int {
            if (bitPos + codeSize > totalBits) return 257
            var v = 0
            for (i in 0 until codeSize) {
                val bp = bitPos + i
                val byte = src[off + (bp ushr 3)].toInt() and 0xFF
                v = (v shl 1) or ((byte ushr (7 - (bp and 7))) and 1)
            }
            bitPos += codeSize
            return v
        }

        while (true) {
            val code = readCode()
            if (code == 257) break
            if (code == 256) {
                next = 258; codeSize = 9; prev = null
                for (i in 258 until 4096) dict[i] = null
                continue
            }
            val entry: ByteArray = when {
                dict[code] != null -> dict[code]!!
                prev != null -> prev!! + prev!![0]
                else -> break
            }
            val copy = minOf(entry.size, out.size - outPos)
            if (copy <= 0) break
            System.arraycopy(entry, 0, out, outPos, copy)
            outPos += copy
            if (prev != null && next < 4096) {
                dict[next++] = prev!! + entry[0]
                if (next + 1 >= (1 shl codeSize) && codeSize < 12) codeSize++
            }
            prev = entry
        }
        return out
    }

    // --------------------------------------------------------------- ecriture

    /** TIFF 16 bits non compresse (mono ou RGB entrelace). */
    fun write(file: File, image: FloatImage) {
        file.outputStream().buffered(1 shl 18).use { write(it, image) }
    }

    fun write(out: OutputStream, image: FloatImage) {
        val w = image.width
        val h = image.height
        val spp = image.channels
        val dataSize = w * h * spp * 2
        val entries = 10
        val ifdOffset = 8
        val ifdSize = 2 + entries * 12 + 4
        val bitsOffset = ifdOffset + ifdSize
        val bitsSize = if (spp > 1) spp * 2 else 0
        val dataOffset = bitsOffset + bitsSize

        val head = ByteArray(dataOffset)
        var p = 0
        fun put16(v: Int) { head[p++] = v.toByte(); head[p++] = (v ushr 8).toByte() }
        fun put32(v: Int) {
            head[p++] = v.toByte(); head[p++] = (v ushr 8).toByte()
            head[p++] = (v ushr 16).toByte(); head[p++] = (v ushr 24).toByte()
        }
        head[p++] = 'I'.code.toByte(); head[p++] = 'I'.code.toByte()
        put16(42); put32(ifdOffset)
        put16(entries)
        fun entry(tag: Int, type: Int, count: Int, value: Int) {
            put16(tag); put16(type); put32(count)
            if (type == 3 && count == 1) { put16(value); put16(0) } else put32(value)
        }
        entry(TAG_WIDTH, 3, 1, w)
        entry(TAG_LENGTH, 3, 1, h)
        entry(TAG_BITS, 3, spp, if (spp > 1) bitsOffset else 16)
        entry(TAG_COMPRESSION, 3, 1, 1)
        entry(TAG_PHOTOMETRIC, 3, 1, if (spp >= 3) 2 else 1)
        entry(TAG_STRIP_OFFSETS, 4, 1, dataOffset)
        entry(TAG_SAMPLES, 3, 1, spp)
        entry(TAG_ROWS_PER_STRIP, 4, 1, h)
        entry(TAG_STRIP_COUNTS, 4, 1, dataSize)
        entry(TAG_SAMPLE_FORMAT, 3, 1, 1)
        put32(0)
        if (spp > 1) repeat(spp) { put16(16) }
        out.write(head)

        val row = ByteArray(w * spp * 2)
        for (y in 0 until h) {
            var q = 0
            for (x in 0 until w) {
                for (c in 0 until spp) {
                    val v = (image[c, x, y].coerceIn(0f, 1f) * 65535f + 0.5f).toInt()
                    row[q++] = v.toByte(); row[q++] = (v ushr 8).toByte()
                }
            }
            out.write(row)
        }
    }
}
