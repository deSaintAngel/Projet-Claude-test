package com.astrostack.core.image

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Statistiques robustes.
 *
 * En astro l'histogramme est extremement asymetrique (99 % de fond de ciel,
 * une queue d'etoiles saturees). Moyenne et ecart-type classiques sont donc
 * inutilisables tels quels : on s'appuie sur mediane / MAD, et sur des
 * estimateurs a rejet iteratif (sigma-clipping) pour tout ce qui touche au
 * fond de ciel.
 */
object Stats {

    /** Mediane par selection rapide (modifie une copie du tableau). */
    fun median(values: FloatArray, from: Int = 0, to: Int = values.size): Float {
        val n = to - from
        if (n <= 0) return 0f
        val buf = values.copyOfRange(from, to)
        return medianInPlace(buf, 0, n)
    }

    /** Mediane destructive : reordonne [buf] entre [from] et [to]. */
    fun medianInPlace(buf: FloatArray, from: Int, to: Int): Float {
        val n = to - from
        if (n <= 0) return 0f
        if (n == 1) return buf[from]
        return if (n % 2 == 1) {
            select(buf, from, to, from + n / 2)
        } else {
            val hi = select(buf, from, to, from + n / 2)
            val lo = select(buf, from, from + n / 2, from + n / 2 - 1)
            0.5f * (lo + hi)
        }
    }

    /** k-ieme plus petit element (indice absolu), algorithme de Hoare. */
    fun select(buf: FloatArray, from: Int, to: Int, k: Int): Float {
        var lo = from
        var hi = to - 1
        while (lo < hi) {
            val pivot = buf[(lo + hi) ushr 1]
            var i = lo
            var j = hi
            while (i <= j) {
                while (buf[i] < pivot) i++
                while (buf[j] > pivot) j--
                if (i <= j) {
                    val t = buf[i]; buf[i] = buf[j]; buf[j] = t
                    i++; j--
                }
            }
            if (k <= j) hi = j else if (k >= i) lo = i else return buf[k]
        }
        return buf[k]
    }

    fun percentile(values: FloatArray, p: Double): Float {
        if (values.isEmpty()) return 0f
        val buf = values.copyOf()
        val k = ((values.size - 1) * p).toInt().coerceIn(0, values.size - 1)
        return select(buf, 0, buf.size, k)
    }

    /** Median Absolute Deviation. */
    fun mad(values: FloatArray, med: Float = median(values)): Float {
        if (values.isEmpty()) return 0f
        val dev = FloatArray(values.size) { abs(values[it] - med) }
        return medianInPlace(dev, 0, dev.size)
    }

    /** MAD remise a l'echelle d'un ecart-type gaussien (facteur 1.4826). */
    fun sigmaFromMad(values: FloatArray, med: Float = median(values)): Float =
        1.4826f * mad(values, med)

    fun mean(values: FloatArray): Float {
        if (values.isEmpty()) return 0f
        var s = 0.0
        for (v in values) s += v
        return (s / values.size).toFloat()
    }

    fun stdDev(values: FloatArray, m: Float = mean(values)): Float {
        if (values.size < 2) return 0f
        var s = 0.0
        for (v in values) {
            val d = (v - m).toDouble()
            s += d * d
        }
        return sqrt(s / (values.size - 1)).toFloat()
    }

    data class Robust(val median: Float, val sigma: Float, val min: Float, val max: Float, val count: Int)

    /**
     * Localisation/dispersion apres sigma-clipping iteratif.
     * Sert de base a l'estimation du fond de ciel et au seuil de detection.
     */
    fun clipped(values: FloatArray, kLow: Float = 3f, kHigh: Float = 3f, iterations: Int = 5): Robust {
        if (values.isEmpty()) return Robust(0f, 0f, 0f, 0f, 0)
        var buf = values.copyOf()
        var med = medianInPlace(buf, 0, buf.size)
        var sig = sigmaFromMad(buf, med)
        var mn = Float.MAX_VALUE
        var mx = -Float.MAX_VALUE
        for (v in buf) { if (v < mn) mn = v; if (v > mx) mx = v }
        repeat(iterations) {
            if (sig <= 0f) return@repeat
            val lo = med - kLow * sig
            val hi = med + kHigh * sig
            var n = 0
            val next = FloatArray(buf.size)
            for (v in buf) if (v in lo..hi) next[n++] = v
            if (n < 8 || n == buf.size) return@repeat
            buf = next.copyOf(n)
            med = medianInPlace(buf, 0, n)
            sig = sigmaFromMad(buf, med)
        }
        return Robust(med, sig, mn, mx, buf.size)
    }

    /**
     * Echantillonne un canal sur une grille reguliere : evite de manipuler
     * des millions de pixels quand seule une statistique globale est requise.
     */
    fun sampleChannel(img: FloatImage, c: Int, maxSamples: Int = 250_000): FloatArray {
        val n = img.pixelsPerChannel
        val step = max(1, n / maxSamples)
        val out = FloatArray((n + step - 1) / step)
        val o = img.offset(c)
        var j = 0
        var i = 0
        while (i < n && j < out.size) {
            out[j++] = img.data[o + i]
            i += step
        }
        return if (j == out.size) out else out.copyOf(j)
    }

    /** Niveau de fond de ciel et bruit associe, par canal. */
    fun backgroundLevel(img: FloatImage, c: Int): Robust = clipped(sampleChannel(img, c))

    /**
     * Estimation du bruit par la MAD des differences de pixels voisins
     * (k-sigma sur le laplacien) : insensible aux structures etendues, c'est
     * l'estimateur utilise pour ponderer les images lors de l'empilement.
     */
    fun noiseEstimate(img: FloatImage, c: Int): Float {
        val w = img.width
        val h = img.height
        val o = img.offset(c)
        val stepY = max(1, h / 512)
        val stepX = max(1, w / 512)
        val vals = ArrayList<Float>(4096)
        var y = 1
        while (y < h - 1) {
            var x = 1
            while (x < w - 1) {
                val i = o + y * w + x
                // Noyau laplacien normalise : sigma_laplacien = sqrt(20)/6 * sigma_pixel
                val lap = 4f * img.data[i] - img.data[i - 1] - img.data[i + 1] -
                    img.data[i - w] - img.data[i + w]
                vals.add(abs(lap))
                x += stepX
            }
            y += stepY
        }
        if (vals.isEmpty()) return 0f
        val arr = FloatArray(vals.size) { vals[it] }
        val m = medianInPlace(arr, 0, arr.size)
        return (1.4826f * m) / 3.3166248f
    }

    fun histogram(img: FloatImage, c: Int, bins: Int = 512): IntArray {
        val hist = IntArray(bins)
        val o = img.offset(c)
        val n = img.pixelsPerChannel
        val step = max(1, n / 400_000)
        var i = 0
        while (i < n) {
            val v = img.data[o + i]
            val b = (v * (bins - 1)).toInt().coerceIn(0, bins - 1)
            hist[b]++
            i += step
        }
        return hist
    }
}
