package com.astrostack.core.io

import com.astrostack.core.image.AstroImage
import com.astrostack.core.image.BayerPattern
import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.ImageMeta
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Lecture/ecriture FITS sans dependance externe.
 *
 * On implemente ici le sous-ensemble reellement produit par le materiel
 * amateur (Seestar S30/S50, ASIAIR, Siril, N.I.N.A.) : HDU primaire, image
 * 2D mono ou 3D a 3 plans, BITPIX 8/16/32/-32/-64, BZERO/BSCALE.
 *
 * Choix d'une implementation maison plutot que nom-tam-fits : le format est
 * trivial, cela evite une dependance de ~1 Mo dans l'APK, et surtout cela
 * garde le module `core` compilable et testable en JVM pure.
 */
object FitsIO {

    private const val BLOCK = 2880
    private const val CARD = 80

    val EXTENSIONS = setOf("fit", "fits", "fts")

    fun isFits(source: ImageSource): Boolean = source.extension in EXTENSIONS

    // ---------------------------------------------------------------- lecture

    class Header(private val cards: LinkedHashMap<String, String>) {
        fun raw(key: String): String? = cards[key]
        fun str(key: String): String? = cards[key]?.trim()?.trim('\'')?.trim()
        fun int(key: String, def: Int = 0): Int = cards[key]?.trim()?.toDoubleOrNull()?.toInt() ?: def
        fun dbl(key: String, def: Double = Double.NaN): Double = cards[key]?.trim()?.toDoubleOrNull() ?: def
        fun bool(key: String, def: Boolean = false): Boolean = when (cards[key]?.trim()) {
            "T" -> true; "F" -> false; else -> def
        }
        fun keys(): Set<String> = cards.keys
        fun asMap(): Map<String, String> = cards
    }

    private fun readHeader(input: DataInputStream): Header {
        val cards = LinkedHashMap<String, String>()
        val block = ByteArray(BLOCK)
        while (true) {
            input.readFully(block)
            var i = 0
            while (i < BLOCK) {
                val card = String(block, i, CARD, Charsets.US_ASCII)
                i += CARD
                val key = card.substring(0, 8).trim()
                if (key == "END") return Header(cards)
                if (key.isEmpty() || key == "COMMENT" || key == "HISTORY") continue
                if (card.length > 9 && card[8] == '=') {
                    var value = card.substring(9)
                    // Retirer le commentaire, sans casser une chaine quotee.
                    var inQuote = false
                    var cut = value.length
                    for (j in value.indices) {
                        val ch = value[j]
                        if (ch == '\'') inQuote = !inQuote
                        if (ch == '/' && !inQuote) { cut = j; break }
                    }
                    value = value.substring(0, cut).trim()
                    cards[key] = value
                }
            }
        }
    }

    /** Lit uniquement l'entete : utilise pour trier une sequence sans tout charger. */
    fun readMeta(source: ImageSource): ImageMeta {
        DataInputStream(source.open()).use { input ->
            val h = readHeader(input)
            return metaFrom(h, source.name)
        }
    }

    private fun metaFrom(h: Header, name: String): ImageMeta {
        val rowOrder = h.str("ROWORDER") ?: "BOTTOM-UP"
        val bitpix = h.int("BITPIX", 16)
        return ImageMeta(
            name = name,
            exposure = firstFinite(h.dbl("EXPTIME"), h.dbl("EXPOSURE"), h.dbl("EXPOSUR1")),
            gain = h.int("GAIN", -1),
            offset = h.int("OFFSET", -1),
            ccdTemp = firstFinite(h.dbl("CCD-TEMP"), h.dbl("CCDTEMP"), h.dbl("TEMPERAT")),
            dateObs = h.str("DATE-OBS"),
            instrument = h.str("INSTRUME"),
            filter = h.str("FILTER"),
            objectName = h.str("OBJECT"),
            bayer = BayerPattern.parse(h.str("BAYERPAT")),
            bayerOffsetX = h.int("XBAYROFF", 0),
            bayerOffsetY = h.int("YBAYROFF", 0),
            pixelSizeUm = firstFinite(h.dbl("XPIXSZ"), h.dbl("PIXSIZE1")),
            focalLengthMm = firstFinite(h.dbl("FOCALLEN"), h.dbl("FOCAL")),
            bitDepth = if (bitpix < 0) 32 else bitpix,
            bottomUp = !rowOrder.uppercase().startsWith("TOP"),
            extra = h.asMap(),
        )
    }

    private fun firstFinite(vararg v: Double): Double {
        for (x in v) if (!x.isNaN()) return x
        return Double.NaN
    }

    /**
     * Charge une image FITS et normalise les donnees dans [0,1].
     *
     * `BZERO`/`BSCALE` sont appliques ; pour BITPIX=16 avec BZERO=32768 (cas
     * standard des cameras) on retombe sur de l'entier non signe 16 bits.
     */
    fun read(source: ImageSource): AstroImage {
        DataInputStream(source.open().buffered(1 shl 18)).use { input ->
            val h = readHeader(input)
            val bitpix = h.int("BITPIX", 16)
            val naxis = h.int("NAXIS", 2)
            require(naxis in 2..3) { "FITS: NAXIS=$naxis non supporte (${source.name})" }
            val w = h.int("NAXIS1")
            val hgt = h.int("NAXIS2")
            val planes = if (naxis == 3) h.int("NAXIS3", 1) else 1
            require(w > 0 && hgt > 0) { "FITS: dimensions invalides ${w}x$hgt" }
            require(planes == 1 || planes == 3) { "FITS: NAXIS3=$planes non supporte" }

            val bzero = h.dbl("BZERO", 0.0).let { if (it.isNaN()) 0.0 else it }
            val bscale = h.dbl("BSCALE", 1.0).let { if (it.isNaN() || it == 0.0) 1.0 else it }

            val meta = metaFrom(h, source.name)
            val n = w * hgt * planes
            val raw = FloatArray(n)

            // Normalisation : on ramene la pleine echelle du type entier dans [0,1].
            val scale: Double = when (bitpix) {
                8 -> 1.0 / 255.0
                16 -> 1.0 / 65535.0
                32 -> 1.0 / 4294967295.0
                -32, -64 -> 1.0
                else -> throw IllegalArgumentException("FITS: BITPIX=$bitpix non supporte")
            }

            readData(input, bitpix, n, raw, bzero, bscale, scale)

            // Les FITS flottants ne suivent pas de convention unique : certains
            // logiciels ecrivent [0,1], d'autres conservent l'ADU (0..65535).
            // On ne devine que si la dynamique observee est sans ambiguite.
            if (bitpix < 0) {
                var mx = 0f
                for (v in raw) if (v > mx) mx = v
                val div = when {
                    mx <= 1.5f -> 1f
                    mx <= 70000f -> 65535f
                    else -> mx
                }
                if (div != 1f) {
                    val k = 1f / div
                    for (j in raw.indices) raw[j] *= k
                }
            }

            val img = FloatImage(w, hgt, if (planes == 3) 3 else 1, raw)
            val oriented = if (meta.bottomUp) flipVertical(img) else img
            return AstroImage(oriented, meta)
        }
    }

    private fun readData(
        input: DataInputStream,
        bitpix: Int,
        n: Int,
        out: FloatArray,
        bzero: Double,
        bscale: Double,
        scale: Double,
    ) {
        val chunk = 1 shl 16
        val bytesPerSample = kotlin.math.abs(bitpix) / 8
        val buf = ByteArray(chunk * bytesPerSample)
        var i = 0
        while (i < n) {
            val count = minOf(chunk, n - i)
            val toRead = count * bytesPerSample
            var read = 0
            while (read < toRead) {
                val r = input.read(buf, read, toRead - read)
                if (r < 0) throw EOFException("FITS: donnees tronquees")
                read += r
            }
            var b = 0
            when (bitpix) {
                8 -> for (k in 0 until count) {
                    out[i + k] = ((buf[b++].toInt() and 0xFF) * bscale + bzero).toFloat() * scale.toFloat()
                }
                16 -> for (k in 0 until count) {
                    val v = ((buf[b].toInt() shl 8) or (buf[b + 1].toInt() and 0xFF)).toShort().toInt()
                    b += 2
                    out[i + k] = ((v * bscale + bzero) * scale).toFloat()
                }
                32 -> for (k in 0 until count) {
                    val v = ((buf[b].toInt() and 0xFF) shl 24) or ((buf[b + 1].toInt() and 0xFF) shl 16) or
                        ((buf[b + 2].toInt() and 0xFF) shl 8) or (buf[b + 3].toInt() and 0xFF)
                    b += 4
                    out[i + k] = ((v * bscale + bzero) * scale).toFloat()
                }
                -32 -> for (k in 0 until count) {
                    val bits = ((buf[b].toInt() and 0xFF) shl 24) or ((buf[b + 1].toInt() and 0xFF) shl 16) or
                        ((buf[b + 2].toInt() and 0xFF) shl 8) or (buf[b + 3].toInt() and 0xFF)
                    b += 4
                    out[i + k] = (Float.fromBits(bits) * bscale + bzero).toFloat()
                }
                -64 -> for (k in 0 until count) {
                    var bits = 0L
                    for (j in 0 until 8) bits = (bits shl 8) or (buf[b + j].toLong() and 0xFF)
                    b += 8
                    out[i + k] = (Double.fromBits(bits) * bscale + bzero).toFloat()
                }
            }
            i += count
        }
    }

    private fun flipVertical(img: FloatImage): FloatImage {
        val out = FloatImage(img.width, img.height, img.channels)
        val w = img.width
        for (c in 0 until img.channels) {
            val so = img.offset(c)
            val doff = out.offset(c)
            for (y in 0 until img.height) {
                System.arraycopy(img.data, so + y * w, out.data, doff + (img.height - 1 - y) * w, w)
            }
        }
        return out
    }

    // --------------------------------------------------------------- ecriture

    /**
     * Ecrit un FITS 32 bits flottant (BITPIX = -32), orientation TOP-DOWN
     * declaree explicitement via ROWORDER pour rester interoperable avec
     * Siril et PixInsight.
     */
    fun write(file: File, image: AstroImage, extraCards: List<Pair<String, String>> = emptyList()) {
        file.outputStream().buffered(1 shl 18).use { write(it, image, extraCards) }
    }

    fun write(out: OutputStream, image: AstroImage, extraCards: List<Pair<String, String>> = emptyList()) {
        val img = image.image
        val cards = ArrayList<String>()
        cards += card("SIMPLE", "T", "Fichier conforme au standard FITS")
        cards += card("BITPIX", "-32", "IEEE single precision")
        cards += card("NAXIS", if (img.channels == 3) "3" else "2", "")
        cards += card("NAXIS1", img.width.toString(), "")
        cards += card("NAXIS2", img.height.toString(), "")
        if (img.channels == 3) cards += card("NAXIS3", "3", "")
        cards += card("BZERO", "0.0", "")
        cards += card("BSCALE", "1.0", "")
        cards += card("ROWORDER", "'TOP-DOWN'", "Ordre des lignes")
        val m = image.meta
        if (m.exposure > 0) cards += card("EXPTIME", fmt(m.exposure), "Pose totale (s)")
        if (m.gain >= 0) cards += card("GAIN", m.gain.toString(), "")
        if (!m.ccdTemp.isNaN()) cards += card("CCD-TEMP", fmt(m.ccdTemp), "")
        m.instrument?.let { cards += card("INSTRUME", "'${it.take(60)}'", "") }
        m.objectName?.let { cards += card("OBJECT", "'${it.take(60)}'", "") }
        m.filter?.let { cards += card("FILTER", "'${it.take(60)}'", "") }
        if (!m.pixelSizeUm.isNaN()) cards += card("XPIXSZ", fmt(m.pixelSizeUm), "")
        if (!m.focalLengthMm.isNaN()) cards += card("FOCALLEN", fmt(m.focalLengthMm), "")
        cards += card("PROGRAM", "'AstroStack'", "Genere par AstroStack")
        for ((k, v) in extraCards) cards += card(k, v, "")
        cards += "END".padEnd(CARD)

        val sb = StringBuilder()
        for (c in cards) sb.append(c.padEnd(CARD).substring(0, CARD))
        while (sb.length % BLOCK != 0) sb.append(' ')
        out.write(sb.toString().toByteArray(Charsets.US_ASCII))

        // Les donnees sont ecrites telles quelles (deja en TOP-DOWN).
        val n = img.data.size
        val chunk = 1 shl 16
        val buf = ByteArray(chunk * 4)
        var i = 0
        while (i < n) {
            val count = minOf(chunk, n - i)
            var b = 0
            for (k in 0 until count) {
                val bits = img.data[i + k].toRawBits()
                buf[b++] = (bits ushr 24).toByte()
                buf[b++] = (bits ushr 16).toByte()
                buf[b++] = (bits ushr 8).toByte()
                buf[b++] = bits.toByte()
            }
            out.write(buf, 0, count * 4)
            i += count
        }
        val pad = (BLOCK - (n * 4) % BLOCK) % BLOCK
        if (pad > 0) out.write(ByteArray(pad))
    }

    private fun fmt(v: Double): String = String.format(java.util.Locale.US, "%.6f", v)

    private fun card(key: String, value: String, comment: String): String {
        val k = key.padEnd(8).substring(0, 8)
        val v = value.padStart(20)
        val body = "$k= $v"
        return if (comment.isEmpty()) body else "$body / $comment"
    }

    /** Petit utilitaire pour les tests et l'export disque. */
    fun read(file: File): AstroImage = read(FileImageSource(file))

    fun readStream(name: String, stream: InputStream): AstroImage =
        read(object : ImageSource {
            override val name = name
            override fun open(): InputStream = stream
        })
}
