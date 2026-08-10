package com.astrostack.core.process

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Transformee en ondelettes « a trous » (starlet) et transformee median
 * multi-echelle (MMT).
 *
 * C'est l'outil central du traitement astronomique multi-echelle :
 * l'information d'une image du ciel est fortement structuree par taille
 * (bruit de lecture au pixel, etoiles a quelques pixels, nebulosite a
 * plusieurs centaines). Decomposer par echelle permet de traiter chaque
 * composante independamment — debruitage, reduction d'etoiles, renforcement
 * de contraste, separation etoiles/fond.
 *
 * La starlet (Starck & Murtagh) est *non decimee* et isotrope : contrairement
 * a une ondelette de Daubechies decimee, elle n'introduit ni artefact de
 * bloc ni dependance a la position, ce qui est indispensable sur des objets
 * ponctuels.
 *
 * Noyau B3-spline separable : [1, 4, 6, 4, 1]/16, dilate de 2^j a l'echelle j.
 */
object Wavelets {

    private val B3 = floatArrayOf(1f / 16f, 4f / 16f, 6f / 16f, 4f / 16f, 1f / 16f)

    /**
     * Decomposition starlet d'un canal.
     * @return `layers[0..scales-1]` = plans de details, `layers[scales]` = residu lisse.
     *   La somme exacte de tous les plans redonne l'image d'origine.
     */
    fun starletDecompose(src: FloatImage, channel: Int, scales: Int): Array<FloatArray> {
        val w = src.width
        val h = src.height
        val n = w * h
        var current = FloatArray(n)
        System.arraycopy(src.data, src.offset(channel), current, 0, n)
        val layers = Array(scales + 1) { FloatArray(n) }
        val tmp = FloatArray(n)
        for (j in 0 until scales) {
            val step = 1 shl j
            convolveSeparable(current, tmp, w, h, step)
            for (i in 0 until n) layers[j][i] = current[i] - tmp[i]
            current = tmp.copyOf()
        }
        layers[scales] = current
        return layers
    }

    /** Reconstruction : simple somme des plans (propriete de la starlet). */
    fun starletReconstruct(layers: Array<FloatArray>, w: Int, h: Int): FloatArray {
        val out = FloatArray(w * h)
        for (l in layers) for (i in out.indices) out[i] += l[i]
        return out
    }

    private fun convolveSeparable(src: FloatArray, dst: FloatArray, w: Int, h: Int, step: Int) {
        val tmp = FloatArray(w * h)
        // Horizontal
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var s = 0f
                for (k in -2..2) {
                    val xx = mirror(x + k * step, w)
                    s += B3[k + 2] * src[row + xx]
                }
                tmp[row + x] = s
            }
        }
        // Vertical
        for (y in 0 until h) {
            for (x in 0 until w) {
                var s = 0f
                for (k in -2..2) {
                    val yy = mirror(y + k * step, h)
                    s += B3[k + 2] * tmp[yy * w + x]
                }
                dst[y * w + x] = s
            }
        }
    }

    /** Bord miroir : evite les artefacts de bord d'un bord replique. */
    private fun mirror(i: Int, n: Int): Int {
        var v = i
        if (v < 0) v = -v
        if (v >= n) v = 2 * (n - 1) - v
        return v.coerceIn(0, n - 1)
    }

    /**
     * Facteurs de normalisation du bruit par echelle starlet.
     *
     * Le bruit gaussien blanc ne se repartit pas uniformement entre les
     * plans : ces coefficients (calcules une fois pour toutes sur du bruit
     * synthetique) permettent de convertir un sigma image en sigma de plan,
     * et donc de seuiller a k.sigma de facon coherente d'une echelle a
     * l'autre.
     */
    val NOISE_SIGMA = floatArrayOf(0.8907f, 0.2007f, 0.0856f, 0.0413f, 0.0205f, 0.0103f, 0.0052f, 0.0026f)

    fun scaleSigma(scale: Int): Float =
        if (scale < NOISE_SIGMA.size) NOISE_SIGMA[scale] else NOISE_SIGMA.last() / (1 shl (scale - NOISE_SIGMA.size + 1))

    /**
     * Transformee median multi-echelle.
     *
     * La mediane etant non lineaire, la MMT isole beaucoup mieux les objets
     * ponctuels que la starlet : un plan MMT ne contient quasiment que des
     * structures de la taille correspondante, sans les « ailes » d'une
     * convolution lineaire. C'est la base de la separation etoiles/fond
     * classique (non IA).
     */
    fun mmtDecompose(src: FloatImage, channel: Int, scales: Int): Array<FloatArray> {
        val w = src.width
        val h = src.height
        val n = w * h
        var current = FloatArray(n)
        System.arraycopy(src.data, src.offset(channel), current, 0, n)
        val layers = Array(scales + 1) { FloatArray(n) }
        for (j in 0 until scales) {
            val radius = 1 shl j
            val smooth = medianFilter(current, w, h, radius)
            for (i in 0 until n) layers[j][i] = current[i] - smooth[i]
            current = smooth
        }
        layers[scales] = current
        return layers
    }

    /**
     * Filtre median a rayon variable, echantillonne sur une croix + diagonales
     * pour rester lineaire en rayon plutot que quadratique. Compromis
     * indispensable sur mobile : un median 33x33 exact serait inutilisable.
     */
    fun medianFilter(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val out = FloatArray(w * h)
        val r = radius.coerceAtLeast(1)
        val offsets = ArrayList<IntArray>()
        for (k in -r..r) {
            offsets.add(intArrayOf(k, 0))
            if (k != 0) offsets.add(intArrayOf(0, k))
            if (k != 0) { offsets.add(intArrayOf(k, k)); offsets.add(intArrayOf(k, -k)) }
        }
        val buf = FloatArray(offsets.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var n = 0
                for (o in offsets) {
                    val xx = mirror(x + o[0], w)
                    val yy = mirror(y + o[1], h)
                    buf[n++] = src[yy * w + xx]
                }
                out[y * w + x] = Stats.medianInPlace(buf, 0, n)
            }
        }
        return out
    }

    /**
     * Renforcement multi-echelle (equivalent des « ondelettes » de Registax
     * pour le planetaire).
     *
     * @param gains gain applique a chaque plan de details, du plus fin au
     *   plus grossier. Un gain > 1 accentue, < 1 attenue.
     * @param denoiseThresholds seuil de bruit par echelle, en sigma : les
     *   coefficients sous le seuil sont attenues avant amplification, ce qui
     *   evite d'amplifier le bruit avec le detail.
     */
    fun multiscaleSharpen(
        img: FloatImage,
        gains: FloatArray,
        denoiseThresholds: FloatArray? = null,
    ): FloatImage {
        val out = img.copy()
        val scales = gains.size
        for (c in 0 until img.channels) {
            val layers = starletDecompose(img, c, scales)
            val sigma = Stats.noiseEstimate(img, c)
            for (j in 0 until scales) {
                val thr = denoiseThresholds?.getOrNull(j)?.let { it * sigma * scaleSigma(j) } ?: 0f
                val g = gains[j]
                val layer = layers[j]
                for (i in layer.indices) {
                    var v = layer[i]
                    if (thr > 0f) {
                        // Seuillage doux : moins d'artefacts en « grains de
                        // riz » qu'un seuillage dur.
                        val a = abs(v)
                        v = if (a <= thr) 0f else (a - thr) * (if (v < 0) -1f else 1f)
                    }
                    layer[i] = v * g
                }
            }
            val rec = starletReconstruct(layers, img.width, img.height)
            System.arraycopy(rec, 0, out.data, out.offset(c), rec.size)
        }
        return out
    }

    /**
     * Masque flou classique, avec rayon en pixels.
     * Conserve pour le confort : plus previsible que le multi-echelle sur
     * une image deja bien traitee.
     */
    fun unsharpMask(img: FloatImage, radius: Float, amount: Float, threshold: Float = 0f): FloatImage {
        val out = img.copy()
        val sigma = radius.coerceAtLeast(0.3f)
        for (c in 0 until img.channels) {
            val blurred = gaussianBlur(img, c, sigma)
            val o = img.offset(c)
            for (i in 0 until img.pixelsPerChannel) {
                val d = img.data[o + i] - blurred[i]
                out.data[o + i] = if (abs(d) < threshold) img.data[o + i] else img.data[o + i] + amount * d
            }
        }
        return out
    }

    /** Flou gaussien separable, noyau tronque a 3 sigma. */
    fun gaussianBlur(img: FloatImage, channel: Int, sigma: Float): FloatArray {
        val w = img.width
        val h = img.height
        val r = kotlin.math.ceil(3.0 * sigma).toInt().coerceIn(1, 128)
        val kernel = FloatArray(2 * r + 1)
        var sum = 0f
        for (i in -r..r) {
            val v = kotlin.math.exp(-(i * i).toDouble() / (2.0 * sigma * sigma)).toFloat()
            kernel[i + r] = v
            sum += v
        }
        for (i in kernel.indices) kernel[i] /= sum

        val src = FloatArray(w * h)
        System.arraycopy(img.data, img.offset(channel), src, 0, w * h)
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var s = 0f
                for (k in -r..r) s += kernel[k + r] * src[row + mirror(x + k, w)]
                tmp[row + x] = s
            }
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                var s = 0f
                for (k in -r..r) s += kernel[k + r] * tmp[mirror(y + k, h) * w + x]
                out[y * w + x] = s
            }
        }
        return out
    }

    /** Ecart-type d'une image, utilitaire partage par les modules de traitement. */
    fun rms(v: FloatArray): Float {
        var s = 0.0
        for (x in v) s += x.toDouble() * x
        return sqrt(s / v.size).toFloat()
    }
}
