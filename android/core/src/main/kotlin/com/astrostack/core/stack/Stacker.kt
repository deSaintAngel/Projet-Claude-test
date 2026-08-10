package com.astrostack.core.stack

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import com.astrostack.core.registration.Transform2D
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Integration de la pile, par bandes de lignes.
 *
 * Point cle de l'implementation : rien n'est jamais charge en entier. Pour
 * chaque canal et chaque bande de lignes, on lit la meme bande dans toutes
 * les poses du cache, on normalise, on rejette, on combine. L'empreinte
 * memoire est bornee par la taille de bande, pas par le nombre de poses —
 * ce qui permet d'empiler plusieurs centaines de poses sur un telephone.
 */
object Stacker {

    /** Fonction de combinaison appliquee aux valeurs conservees. */
    enum class Combination {
        /** Moyenne ponderee : optimal en rapport signal/bruit. Le defaut. */
        MEAN,

        /** Mediane : plus robuste sans rejet explicite, mais ~25 % de SNR en moins. */
        MEDIAN,

        /** Somme : conserve la photometrie, utile pour la mesure de flux. */
        SUM,

        /** Maximum : trainees d'etoiles, filés, meteores. */
        MAXIMUM,

        /** Minimum : elimination des objets mobiles, extraction du fond. */
        MINIMUM,
    }

    /** Ponderation appliquee a chaque pose. */
    enum class Weighting {
        /** Toutes les poses au meme poids. */
        EQUAL,

        /** 1/sigma² : optimal au sens du maximum de vraisemblance pour un bruit gaussien. */
        NOISE,

        /** Favorise les poses les plus fines (1/FWHM²). Ciel profond sous seeing variable. */
        FWHM,

        /** Score de nettete de l'imagerie chanceuse. Planetaire/lunaire. */
        QUALITY,

        /** Nombre d'etoiles detectees : proxy de la transparence du ciel. */
        STAR_COUNT,
    }

    data class Options(
        val combination: Combination = Combination.MEAN,
        val rejection: Rejection.Params = Rejection.Params(),
        val normalization: Normalization.Mode = Normalization.Mode.ADDITIVE_MULTIPLICATIVE,
        val weighting: Weighting = Weighting.NOISE,
        /** Memoire cible pour les tampons de bande, en octets. */
        val bandMemoryBudget: Long = 64L * 1024 * 1024,
        /** Normalise la sortie par la couverture (bords partiels). */
        val normalizeByCoverage: Boolean = true,
        /** Rogne la sortie a la zone couverte par au moins cette fraction de poses. */
        val minCoverageFraction: Float = 0.0f,
    )

    data class Report(
        val frames: Int,
        val rejectedFraction: Double,
        val coverageMin: Int,
        val coverageMax: Int,
        val noiseEstimate: Double,
        val expectedGain: Double,
    )

    data class Result(val image: FloatImage, val coverage: FloatImage, val report: Report)

    fun interface Progress {
        fun onProgress(done: Int, total: Int, label: String)
    }

    /**
     * @param store cache des poses recalees, deja normalisees en amont via
     *   [Normalization.compute] (coefficients portes par chaque entree).
     */
    fun integrate(
        store: FrameStore,
        opt: Options = Options(),
        progress: Progress? = null,
    ): Result {
        val frames = store.frames
        require(frames.isNotEmpty()) { "Aucune pose a empiler" }
        val w = frames[0].width
        val h = frames[0].height
        val ch = frames[0].channels
        require(frames.all { it.width == w && it.height == h && it.channels == ch }) {
            "Les poses recalees doivent partager la meme geometrie"
        }
        val n = frames.size

        val bytesPerRow = w.toLong() * 2 * n
        var bandRows = (opt.bandMemoryBudget / max(1L, bytesPerRow)).toInt()
        bandRows = bandRows.coerceIn(1, h)

        val out = FloatImage(w, h, ch)
        val coverage = FloatImage(w, h, 1)
        val buffers = Array(n) { FloatArray(w * bandRows) }
        val values = FloatArray(n)
        val weights = FloatArray(n)
        val scratch = FloatArray(n)
        val accept = BooleanArray(n)

        // Poids et validite geometrique precalcules par pose.
        val frameWeights = FloatArray(n) { frames[it].weight.coerceAtLeast(0f) }
        val wSum = frameWeights.sum()
        if (wSum <= 0f) for (i in 0 until n) frameWeights[i] = 1f
        val inverses = arrayOfNulls<Transform2D>(n)
        for (i in 0 until n) inverses[i] = frames[i].transform?.let {
            runCatching { it.invert() }.getOrNull()
        }

        var totalValues = 0L
        var totalRejected = 0L
        var covMin = Int.MAX_VALUE
        var covMax = 0

        val totalBands = ch * ((h + bandRows - 1) / bandRows)
        var bandIndex = 0

        for (c in 0 until ch) {
            var y0 = 0
            while (y0 < h) {
                val rows = minOf(bandRows, h - y0)
                for (f in 0 until n) store.readBand(frames[f], c, y0, rows, buffers[f])
                bandIndex++
                progress?.onProgress(bandIndex, totalBands, "Integration canal ${c + 1}")

                for (yy in 0 until rows) {
                    val y = y0 + yy
                    for (x in 0 until w) {
                        var k = 0
                        for (f in 0 until n) {
                            val e = frames[f]
                            val inv = inverses[f]
                            if (inv != null) {
                                val sx = inv.applyX(x.toDouble(), y.toDouble())
                                val sy = inv.applyY(x.toDouble(), y.toDouble())
                                if (sx < 0 || sy < 0 || sx > e.sourceWidth - 1 || sy > e.sourceHeight - 1) continue
                            }
                            val raw = buffers[f][yy * w + x]
                            values[k] = (raw - e.normOffset[c]) * e.normGain[c] + e.normTarget[c]
                            weights[k] = frameWeights[f]
                            k++
                        }
                        if (k == 0) continue
                        if (c == 0) {
                            coverage[0, x, y] = k.toFloat()
                            if (k < covMin) covMin = k
                            if (k > covMax) covMax = k
                        }

                        val kept = Rejection.reject(values, k, opt.rejection, scratch, accept)
                        totalValues += k
                        totalRejected += (k - kept)
                        out[c, x, y] = combine(values, weights, accept, k, opt.combination, scratch)
                    }
                }
                y0 += rows
            }
        }

        if (covMin == Int.MAX_VALUE) covMin = 0
        if (opt.normalizeByCoverage && opt.combination == Combination.SUM) {
            // La somme est deliberement non normalisee ; on se contente de
            // signaler la couverture a l'appelant.
        }
        if (opt.minCoverageFraction > 0f) {
            val threshold = opt.minCoverageFraction * n
            for (i in 0 until out.pixelsPerChannel) {
                if (coverage.data[i] < threshold) {
                    for (c in 0 until ch) out.data[out.offset(c) + i] = 0f
                }
            }
        }

        val noise = Stats.noiseEstimate(out, 0).toDouble()
        val gain = if (n > 0) sqrt(n.toDouble()) else 1.0
        val report = Report(
            frames = n,
            rejectedFraction = if (totalValues > 0) totalRejected.toDouble() / totalValues else 0.0,
            coverageMin = covMin,
            coverageMax = covMax,
            noiseEstimate = noise,
            expectedGain = gain,
        )
        return Result(out, coverage, report)
    }

    private fun combine(
        values: FloatArray,
        weights: FloatArray,
        accept: BooleanArray,
        n: Int,
        mode: Combination,
        scratch: FloatArray,
    ): Float {
        return when (mode) {
            Combination.MEAN -> {
                var s = 0.0
                var wsum = 0.0
                for (i in 0 until n) if (accept[i]) { s += values[i] * weights[i]; wsum += weights[i] }
                if (wsum > 0) (s / wsum).toFloat() else 0f
            }
            Combination.SUM -> {
                var s = 0.0
                for (i in 0 until n) if (accept[i]) s += values[i]
                s.toFloat()
            }
            Combination.MEDIAN -> {
                var k = 0
                for (i in 0 until n) if (accept[i]) scratch[k++] = values[i]
                if (k == 0) 0f else Stats.medianInPlace(scratch, 0, k)
            }
            Combination.MAXIMUM -> {
                var mx = -Float.MAX_VALUE
                for (i in 0 until n) if (accept[i] && values[i] > mx) mx = values[i]
                if (mx == -Float.MAX_VALUE) 0f else mx
            }
            Combination.MINIMUM -> {
                var mn = Float.MAX_VALUE
                for (i in 0 until n) if (accept[i] && values[i] < mn) mn = values[i]
                if (mn == Float.MAX_VALUE) 0f else mn
            }
        }
    }

    /**
     * Calcule les poids d'integration a partir des mesures faites au
     * recalage.
     *
     * Pour la ponderation par le bruit, le poids optimal est `1/sigma²` :
     * c'est la solution du maximum de vraisemblance pour des mesures
     * gaussiennes independantes. Pour la FWHM et la qualite, la ponderation
     * est empirique mais bien etablie en pratique.
     */
    fun computeWeights(
        noises: FloatArray? = null,
        fwhms: FloatArray? = null,
        qualities: DoubleArray? = null,
        starCounts: IntArray? = null,
        mode: Weighting = Weighting.NOISE,
    ): FloatArray {
        val n = noises?.size ?: fwhms?.size ?: qualities?.size ?: starCounts?.size ?: 0
        val w = FloatArray(n) { 1f }
        when (mode) {
            Weighting.EQUAL -> {}
            Weighting.NOISE -> noises?.let {
                for (i in 0 until n) {
                    val s = it[i]
                    w[i] = if (s > 1e-9f) 1f / (s * s) else 0f
                }
            }
            Weighting.FWHM -> fwhms?.let {
                for (i in 0 until n) {
                    val f = it[i]
                    w[i] = if (f.isNaN() || f <= 0f) 0f else 1f / (f * f)
                }
            }
            Weighting.QUALITY -> qualities?.let {
                for (i in 0 until n) w[i] = it[i].toFloat().coerceAtLeast(0f)
            }
            Weighting.STAR_COUNT -> starCounts?.let {
                for (i in 0 until n) w[i] = it[i].toFloat().coerceAtLeast(0f)
            }
        }
        // Normalisation a une moyenne de 1 : les poids restent lisibles et
        // le budget numerique du cumul est stable.
        var s = 0.0
        for (v in w) s += v
        if (s > 0) {
            val k = (n / s).toFloat()
            for (i in 0 until n) w[i] *= k
        } else {
            for (i in 0 until n) w[i] = 1f
        }
        return w
    }
}
