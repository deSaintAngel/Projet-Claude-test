package com.astrostack.core.stack

import com.astrostack.core.image.FloatImage
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * Cache disque des poses recalees.
 *
 * Raison d'etre : les algorithmes de rejet statistique (sigma-clipping,
 * mediane, ajustement lineaire) ont besoin, pour un pixel donne, de *toutes*
 * les valeurs de la pile. Charger 200 poses de 1920x1080x3 en flottant
 * demanderait 5 Go — impensable sur mobile.
 *
 * La solution retenue est l'empilement par bandes : chaque pose recalee est
 * ecrite une fois sur le cache en entiers 16 bits (soit 12 Mo par pose au
 * lieu de 25), puis l'empilement lit une bande de lignes a la fois dans
 * chaque fichier. L'empreinte memoire devient
 * `nb_poses x largeur x hauteur_bande x canaux x 2 octets`, soit quelques
 * dizaines de Mo pour une bande de 32 lignes.
 *
 * Le stockage 16 bits est sans perte utile ici : les capteurs concernes ont
 * un ADC 12 a 16 bits, et le facteur d'echelle par pose preserve la
 * dynamique des poses etirees.
 */
class FrameStore(private val directory: File) : Closeable {

    companion object {
        private const val MAGIC = 0x41534631 // "ASF1"
        private const val HEADER_BYTES = 24
    }

    /** Une pose recalee dans le cache. */
    class Entry(
        val index: Int,
        val name: String,
        val file: File,
        val width: Int,
        val height: Int,
        val channels: Int,
        val scale: Float,
        /** Poids d'integration (bruit, FWHM, transparence). */
        var weight: Float = 1f,
        /** Coefficients de normalisation `v' = (v - offset) * gain + reference`. */
        var normOffset: FloatArray = FloatArray(channels),
        var normGain: FloatArray = FloatArray(channels) { 1f },
        var normTarget: FloatArray = FloatArray(channels),
        /**
         * Transformation appliquee pour produire cette pose recalee, et
         * geometrie de la pose d'origine. Elles permettent de savoir
         * *analytiquement* quels pixels de sortie sont reellement couverts,
         * sans stocker de masque : indispensable en monture azimutale ou la
         * rotation de champ laisse des coins non couverts qui, comptes comme
         * des zeros, creuseraient les bords de l'empilement.
         */
        var transform: com.astrostack.core.registration.Transform2D? = null,
        var sourceWidth: Int = width,
        var sourceHeight: Int = height,
    ) {
        internal var raf: RandomAccessFile? = null

        internal fun ensureOpen(): RandomAccessFile {
            var r = raf
            if (r == null) {
                r = RandomAccessFile(file, "r")
                raf = r
            }
            return r
        }

        internal fun close() {
            raf?.close()
            raf = null
        }
    }

    private val entries = ArrayList<Entry>()
    val frames: List<Entry> get() = entries

    init {
        if (!directory.exists()) directory.mkdirs()
    }

    /** Ecrit une pose recalee dans le cache. */
    fun add(index: Int, name: String, img: FloatImage): Entry {
        var mx = 1f
        for (v in img.data) if (v > mx) mx = v
        val scale = mx
        val file = File(directory, "frame_%05d.asf".format(index))
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(0)
            val header = java.nio.ByteBuffer.allocate(HEADER_BYTES)
            header.putInt(MAGIC)
            header.putInt(img.width)
            header.putInt(img.height)
            header.putInt(img.channels)
            header.putFloat(scale)
            header.putInt(0)
            raf.write(header.array())

            val inv = 65535f / scale
            val rowBytes = img.width * 2
            val buf = ByteArray(rowBytes)
            for (c in 0 until img.channels) {
                val o = img.offset(c)
                for (y in 0 until img.height) {
                    var p = 0
                    val base = o + y * img.width
                    for (x in 0 until img.width) {
                        val v = (img.data[base + x] * inv + 0.5f).toInt().coerceIn(0, 65535)
                        buf[p++] = (v ushr 8).toByte()
                        buf[p++] = v.toByte()
                    }
                    raf.write(buf)
                }
            }
        }
        val e = Entry(index, name, file, img.width, img.height, img.channels, scale)
        entries.add(e)
        return e
    }

    /**
     * Lit une bande de lignes [y0, y0+rows) d'un canal, en flottant
     * denormalise, directement dans [out] (taille >= width * rows).
     */
    fun readBand(entry: Entry, channel: Int, y0: Int, rows: Int, out: FloatArray) {
        val raf = entry.ensureOpen()
        val w = entry.width
        val offset = HEADER_BYTES.toLong() +
            (channel.toLong() * entry.height + y0.toLong()) * w * 2L
        raf.seek(offset)
        val bytes = ByteArray(w * rows * 2)
        raf.readFully(bytes)
        val k = entry.scale / 65535f
        var p = 0
        for (i in 0 until w * rows) {
            val v = ((bytes[p].toInt() and 0xFF) shl 8) or (bytes[p + 1].toInt() and 0xFF)
            p += 2
            out[i] = v * k
        }
    }

    /** Relit une pose complete (previsualisation, controle qualite). */
    fun readFull(entry: Entry): FloatImage {
        val img = FloatImage(entry.width, entry.height, entry.channels)
        val band = FloatArray(entry.width * entry.height)
        for (c in 0 until entry.channels) {
            readBand(entry, c, 0, entry.height, band)
            System.arraycopy(band, 0, img.data, img.offset(c), band.size)
        }
        return img
    }

    /** Espace disque occupe, en octets. */
    fun diskUsage(): Long = entries.sumOf { it.file.length() }

    /** Estimation de l'espace necessaire pour [count] poses. */
    fun estimateBytes(count: Int, width: Int, height: Int, channels: Int): Long =
        count.toLong() * (HEADER_BYTES + width.toLong() * height * channels * 2)

    override fun close() {
        for (e in entries) e.close()
    }

    /** Supprime les fichiers temporaires. */
    fun clear() {
        close()
        for (e in entries) e.file.delete()
        entries.clear()
    }
}
