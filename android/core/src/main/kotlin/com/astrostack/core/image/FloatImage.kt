package com.astrostack.core.image

/**
 * Conteneur d'image en virgule flottante, stockage *planaire*.
 *
 * Layout : `data[c * width * height + y * width + x]`.
 *
 * Le planaire est retenu parce que la quasi-totalite des traitements astro
 * travaillent canal par canal (extraction de fond, SCNR, ondelettes,
 * deconvolution...) : on evite ainsi un stride de 3 sur chaque acces.
 *
 * Convention de dynamique : les donnees sont normalisees dans [0,1] apres
 * lecture (division par 2^bitpix - 1 pour les entiers). Les traitements
 * peuvent temporairement sortir de cet intervalle ; [clip] remet en forme.
 */
class FloatImage(
    val width: Int,
    val height: Int,
    val channels: Int,
    val data: FloatArray,
) {
    init {
        require(width > 0 && height > 0) { "Dimensions invalides ${width}x$height" }
        require(channels == 1 || channels == 3) { "Nombre de canaux non supporte: $channels" }
        require(data.size == width * height * channels) {
            "Taille du buffer incoherente: ${data.size} != ${width * height * channels}"
        }
    }

    val pixelsPerChannel: Int get() = width * height
    val isColor: Boolean get() = channels == 3

    constructor(width: Int, height: Int, channels: Int) :
        this(width, height, channels, FloatArray(width * height * channels))

    fun offset(c: Int): Int = c * width * height

    operator fun get(c: Int, x: Int, y: Int): Float = data[c * width * height + y * width + x]

    operator fun set(c: Int, x: Int, y: Int, v: Float) {
        data[c * width * height + y * width + x] = v
    }

    /** Vue-copie d'un canal sous forme d'image monochrome. */
    fun channel(c: Int): FloatImage {
        val out = FloatArray(pixelsPerChannel)
        System.arraycopy(data, offset(c), out, 0, pixelsPerChannel)
        return FloatImage(width, height, 1, out)
    }

    /** Ecrit [src] (mono, memes dimensions) dans le canal [c]. */
    fun setChannel(c: Int, src: FloatImage) {
        require(src.width == width && src.height == height && src.channels == 1)
        System.arraycopy(src.data, 0, data, offset(c), pixelsPerChannel)
    }

    fun copy(): FloatImage = FloatImage(width, height, channels, data.copyOf())

    fun sameGeometry(other: FloatImage): Boolean =
        width == other.width && height == other.height && channels == other.channels

    /** Luminance perceptuelle Rec.709 (ou le canal unique si mono). */
    fun luminance(): FloatImage {
        if (channels == 1) return channel(0)
        val n = pixelsPerChannel
        val out = FloatArray(n)
        val r = 0
        val g = n
        val b = 2 * n
        for (i in 0 until n) {
            out[i] = 0.2126f * data[r + i] + 0.7152f * data[g + i] + 0.0722f * data[b + i]
        }
        return FloatImage(width, height, 1, out)
    }

    /** Moyenne arithmetique des canaux : utilisee comme signal de detection d'etoiles. */
    fun meanChannel(): FloatImage {
        if (channels == 1) return channel(0)
        val n = pixelsPerChannel
        val out = FloatArray(n)
        for (i in 0 until n) out[i] = (data[i] + data[n + i] + data[2 * n + i]) / 3f
        return FloatImage(width, height, 1, out)
    }

    fun clip(lo: Float = 0f, hi: Float = 1f): FloatImage {
        for (i in data.indices) {
            val v = data[i]
            data[i] = if (v < lo) lo else if (v > hi) hi else v
        }
        return this
    }

    fun crop(x0: Int, y0: Int, w: Int, h: Int): FloatImage {
        require(x0 >= 0 && y0 >= 0 && x0 + w <= width && y0 + h <= height) { "Recadrage hors limites" }
        val out = FloatImage(w, h, channels)
        for (c in 0 until channels) {
            val so = offset(c)
            val doff = out.offset(c)
            for (y in 0 until h) {
                System.arraycopy(data, so + (y0 + y) * width + x0, out.data, doff + y * w, w)
            }
        }
        return out
    }

    /** Reechantillonnage bilineaire (previsualisation, calcul de vignettes). */
    fun resize(w: Int, h: Int): FloatImage {
        val out = FloatImage(w, h, channels)
        val sx = width.toFloat() / w
        val sy = height.toFloat() / h
        for (c in 0 until channels) {
            val so = offset(c)
            val dof = out.offset(c)
            for (y in 0 until h) {
                val fy = ((y + 0.5f) * sy - 0.5f).coerceIn(0f, (height - 1).toFloat())
                val y0 = fy.toInt().coerceAtMost(height - 2).coerceAtLeast(0)
                val wy = fy - y0
                for (x in 0 until w) {
                    val fx = ((x + 0.5f) * sx - 0.5f).coerceIn(0f, (width - 1).toFloat())
                    val x0 = fx.toInt().coerceAtMost(width - 2).coerceAtLeast(0)
                    val wx = fx - x0
                    val i00 = so + y0 * width + x0
                    val v = (1 - wy) * ((1 - wx) * data[i00] + wx * data[i00 + 1]) +
                        wy * ((1 - wx) * data[i00 + width] + wx * data[i00 + width + 1])
                    out.data[dof + y * w + x] = v
                }
            }
        }
        return out
    }

    /** Sous-echantillonnage entier par moyenne de blocs (binning logiciel). */
    fun binned(factor: Int): FloatImage {
        require(factor >= 1)
        if (factor == 1) return copy()
        val w = width / factor
        val h = height / factor
        val out = FloatImage(w, h, channels)
        val inv = 1f / (factor * factor)
        for (c in 0 until channels) {
            val so = offset(c)
            val dof = out.offset(c)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    var s = 0f
                    for (dy in 0 until factor) {
                        val row = so + (y * factor + dy) * width + x * factor
                        for (dx in 0 until factor) s += data[row + dx]
                    }
                    out.data[dof + y * w + x] = s * inv
                }
            }
        }
        return out
    }

    /** Interpolation bilineaire avec bord replique (utilisee par les warps). */
    fun sampleBilinear(c: Int, x: Float, y: Float): Float {
        if (x < -1f || y < -1f || x > width.toFloat() || y > height.toFloat()) return 0f
        val cx = x.coerceIn(0f, (width - 1).toFloat())
        val cy = y.coerceIn(0f, (height - 1).toFloat())
        val x0 = cx.toInt().coerceAtMost(width - 1)
        val y0 = cy.toInt().coerceAtMost(height - 1)
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val y1 = (y0 + 1).coerceAtMost(height - 1)
        val fx = cx - x0
        val fy = cy - y0
        val o = offset(c)
        val v00 = data[o + y0 * width + x0]
        val v10 = data[o + y0 * width + x1]
        val v01 = data[o + y1 * width + x0]
        val v11 = data[o + y1 * width + x1]
        return (1 - fy) * ((1 - fx) * v00 + fx * v10) + fy * ((1 - fx) * v01 + fx * v11)
    }

    /**
     * Interpolation bicubique (Catmull-Rom, a = -0.5).
     *
     * Plus fidele que le bilineaire pour le recalage sous-pixel : le bilineaire
     * agit comme un filtre passe-bas et degrade la FWHM a chaque warp.
     */
    fun sampleBicubic(c: Int, x: Float, y: Float): Float {
        val o = offset(c)
        val ix = kotlin.math.floor(x).toInt()
        val iy = kotlin.math.floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        var acc = 0f
        for (m in -1..2) {
            val yy = (iy + m).coerceIn(0, height - 1)
            var rowAcc = 0f
            for (n in -1..2) {
                val xx = (ix + n).coerceIn(0, width - 1)
                rowAcc += cubicWeight(fx - n) * data[o + yy * width + xx]
            }
            acc += cubicWeight(fy - m) * rowAcc
        }
        return acc
    }

    private fun cubicWeight(t: Float): Float {
        val a = -0.5f
        val at = kotlin.math.abs(t)
        return when {
            at <= 1f -> ((a + 2f) * at - (a + 3f)) * at * at + 1f
            at < 2f -> (((at - 5f) * at + 8f) * at - 4f) * a
            else -> 0f
        }
    }

    companion object {
        fun mono(width: Int, height: Int) = FloatImage(width, height, 1)
        fun rgb(width: Int, height: Int) = FloatImage(width, height, 3)
    }
}
