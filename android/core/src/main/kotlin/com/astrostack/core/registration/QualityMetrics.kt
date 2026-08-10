package com.astrostack.core.registration

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Metriques de qualite d'une trame, pour le tri en imagerie chanceuse.
 *
 * En planetaire/lunaire/solaire, seules les meilleures trames (typiquement
 * 5 a 30 % d'une video) doivent etre empilees : la turbulence degrade
 * fortement la majorite des images, et empiler les mauvaises ne fait
 * qu'etaler la PSF. Le tri suppose donc une mesure de nettete fiable.
 */
object QualityMetrics {

    enum class Metric {
        /** Energie du gradient (Sobel) : mesure de reference d'AutoStakkert. */
        GRADIENT,

        /** Variance du laplacien : plus sensible au bruit, mais tres discriminante en planetaire. */
        LAPLACIAN,

        /** Contraste local RMS : adapte aux surfaces peu texturees (Soleil en lumiere blanche). */
        CONTRAST,

        /** FWHM mediane des etoiles (ciel profond) : plus la valeur est basse, meilleure est la trame. */
        FWHM,
    }

    /**
     * Score de nettete. Plus la valeur est elevee, meilleure est la trame
     * (pour FWHM le score est inverse en amont par [Registrar]).
     */
    fun sharpness(img: FloatImage, metric: Metric = Metric.GRADIENT, mask: FloatImage? = null): Double {
        val mono = if (img.channels == 1) img else img.meanChannel()
        return when (metric) {
            Metric.GRADIENT -> gradientEnergy(mono, mask)
            Metric.LAPLACIAN -> laplacianVariance(mono, mask)
            Metric.CONTRAST -> localContrast(mono, mask)
            Metric.FWHM -> gradientEnergy(mono, mask)
        }
    }

    private fun gradientEnergy(mono: FloatImage, mask: FloatImage?): Double {
        val w = mono.width
        val h = mono.height
        var sum = 0.0
        var n = 0L
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                if (mask != null && mask[0, x, y] < 0.5f) continue
                val i = y * w + x
                val d = mono.data
                val gx = (d[i - w + 1] + 2 * d[i + 1] + d[i + w + 1]) -
                    (d[i - w - 1] + 2 * d[i - 1] + d[i + w - 1])
                val gy = (d[i + w - 1] + 2 * d[i + w] + d[i + w + 1]) -
                    (d[i - w - 1] + 2 * d[i - w] + d[i - w + 1])
                sum += (gx * gx + gy * gy).toDouble()
                n++
            }
        }
        return if (n == 0L) 0.0 else sqrt(sum / n)
    }

    private fun laplacianVariance(mono: FloatImage, mask: FloatImage?): Double {
        val w = mono.width
        val h = mono.height
        var sum = 0.0
        var sum2 = 0.0
        var n = 0L
        val d = mono.data
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            if (mask != null && mask[0, x, y] < 0.5f) continue
            val i = y * w + x
            val lap = (4f * d[i] - d[i - 1] - d[i + 1] - d[i - w] - d[i + w]).toDouble()
            sum += lap; sum2 += lap * lap; n++
        }
        if (n < 2) return 0.0
        val m = sum / n
        return sum2 / n - m * m
    }

    private fun localContrast(mono: FloatImage, mask: FloatImage?): Double {
        val w = mono.width
        val h = mono.height
        val box = 8
        var sum = 0.0
        var n = 0L
        var y = box
        while (y < h - box) {
            var x = box
            while (x < w - box) {
                if (mask == null || mask[0, x, y] >= 0.5f) {
                    var mn = Float.MAX_VALUE
                    var mx = -Float.MAX_VALUE
                    for (dy in -box..box step 2) for (dx in -box..box step 2) {
                        val v = mono[0, x + dx, y + dy]
                        if (v < mn) mn = v
                        if (v > mx) mx = v
                    }
                    val denom = mx + mn
                    if (denom > 1e-6f) { sum += ((mx - mn) / denom).toDouble(); n++ }
                }
                x += box
            }
            y += box
        }
        return if (n == 0L) 0.0 else sum / n
    }

    /** Signal sur bruit global, en dB : detecte les poses gachees (nuage, lune, phare). */
    fun snr(img: FloatImage): Double {
        val mono = if (img.channels == 1) img else img.meanChannel()
        val bg = Stats.clipped(Stats.sampleChannel(mono, 0))
        val noise = Stats.noiseEstimate(mono, 0).coerceAtLeast(1e-9f)
        var signal = 0.0
        var n = 0L
        for (v in mono.data) {
            val s = v - bg.median
            if (s > 3 * noise) { signal += s; n++ }
        }
        if (n == 0L) return 0.0
        return 20.0 * kotlin.math.log10((signal / n) / noise)
    }

    /**
     * Niveau de fond de ciel relatif : sert a ecarter les poses prises dans
     * les lueurs du crepuscule ou traversees par un nuage eclaire.
     */
    fun backgroundLevel(img: FloatImage): Double {
        val mono = if (img.channels == 1) img else img.meanChannel()
        return Stats.clipped(Stats.sampleChannel(mono, 0)).median.toDouble()
    }

    /** Detecte une trame saturee par des trainees (satellite, avion) : asymetrie du gradient. */
    fun trailIndicator(img: FloatImage): Double {
        val mono = if (img.channels == 1) img else img.meanChannel()
        val w = mono.width
        val h = mono.height
        val d = mono.data
        var gxSum = 0.0
        var gySum = 0.0
        for (y in 1 until h - 1 step 2) for (x in 1 until w - 1 step 2) {
            val i = y * w + x
            gxSum += abs(d[i + 1] - d[i - 1]).toDouble()
            gySum += abs(d[i + w] - d[i - w]).toDouble()
        }
        val t = gxSum + gySum
        return if (t < 1e-12) 0.0 else abs(gxSum - gySum) / t
    }
}
