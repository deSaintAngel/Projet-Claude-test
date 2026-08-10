package com.astrostack.core.stack

import com.astrostack.core.image.Stats
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Algorithmes de rejet de pixels aberrants.
 *
 * Ce qu'il s'agit d'eliminer : satellites et avions, rayons cosmiques,
 * pixels chauds residuels, trainees de meteores, nuages passagers. Ce qu'il
 * ne faut surtout pas eliminer : le signal faible, qui n'est present que
 * dans la queue de distribution du bruit.
 *
 * Le choix depend du nombre de poses — c'est la regle empirique bien
 * etablie de PixInsight, reprise ici dans [suggest] :
 *   < 5      : aucune (ou min/max)
 *   5 a 8    : percentile clipping
 *   8 a 15   : sigma clipping
 *   15 a 25  : winsorized sigma clipping
 *   > 25     : linear fit clipping
 *
 * Toutes les fonctions travaillent sur un tableau de valeurs *deja
 * normalisees* correspondant a un meme pixel a travers la pile, et
 * renvoient un masque d'acceptation.
 */
object Rejection {

    enum class Algorithm {
        NONE,
        MIN_MAX,
        PERCENTILE_CLIP,
        SIGMA_CLIP,
        MEDIAN_SIGMA_CLIP,
        WINSORIZED_SIGMA_CLIP,
        LINEAR_FIT_CLIP,
        GESD,
    }

    data class Params(
        val algorithm: Algorithm = Algorithm.WINSORIZED_SIGMA_CLIP,
        val sigmaLow: Float = 3.0f,
        val sigmaHigh: Float = 3.0f,
        /** Percentile clipping : ecart relatif a la mediane. */
        val percentileLow: Float = 0.2f,
        val percentileHigh: Float = 0.1f,
        val iterations: Int = 5,
        /** GESD : proportion maximale de valeurs pouvant etre rejetees. */
        val gesdOutliers: Float = 0.3f,
        val gesdSignificance: Float = 0.05f,
        val minMaxLow: Int = 1,
        val minMaxHigh: Int = 1,
    )

    fun suggest(frameCount: Int): Algorithm = when {
        frameCount < 5 -> Algorithm.NONE
        frameCount < 8 -> Algorithm.PERCENTILE_CLIP
        frameCount < 15 -> Algorithm.SIGMA_CLIP
        frameCount <= 25 -> Algorithm.WINSORIZED_SIGMA_CLIP
        else -> Algorithm.LINEAR_FIT_CLIP
    }

    /**
     * Applique le rejet sur [values] (n premieres cases utiles).
     *
     * @param scratch tampon de travail de taille >= n, fourni par l'appelant
     *   pour eviter toute allocation dans la boucle par pixel.
     * @param accept masque de sortie, taille >= n.
     * @return nombre de valeurs conservees.
     */
    fun reject(
        values: FloatArray,
        n: Int,
        p: Params,
        scratch: FloatArray,
        accept: BooleanArray,
        /** Abscisses pour l'ajustement lineaire (rang de la pose triee). */
        xs: FloatArray? = null,
    ): Int {
        for (i in 0 until n) accept[i] = true
        if (n < 3 || p.algorithm == Algorithm.NONE) return n
        return when (p.algorithm) {
            Algorithm.NONE -> n
            Algorithm.MIN_MAX -> minMax(values, n, p, accept)
            Algorithm.PERCENTILE_CLIP -> percentileClip(values, n, p, scratch, accept)
            Algorithm.SIGMA_CLIP -> sigmaClip(values, n, p, scratch, accept, useMedian = false)
            Algorithm.MEDIAN_SIGMA_CLIP -> sigmaClip(values, n, p, scratch, accept, useMedian = true)
            Algorithm.WINSORIZED_SIGMA_CLIP -> winsorized(values, n, p, scratch, accept)
            Algorithm.LINEAR_FIT_CLIP -> linearFit(values, n, p, scratch, accept, xs)
            Algorithm.GESD -> gesd(values, n, p, scratch, accept)
        }
    }

    private fun minMax(values: FloatArray, n: Int, p: Params, accept: BooleanArray): Int {
        var kept = n
        repeat(p.minMaxLow) {
            var idx = -1
            var mn = Float.MAX_VALUE
            for (i in 0 until n) if (accept[i] && values[i] < mn) { mn = values[i]; idx = i }
            if (idx >= 0 && kept > 2) { accept[idx] = false; kept-- }
        }
        repeat(p.minMaxHigh) {
            var idx = -1
            var mx = -Float.MAX_VALUE
            for (i in 0 until n) if (accept[i] && values[i] > mx) { mx = values[i]; idx = i }
            if (idx >= 0 && kept > 2) { accept[idx] = false; kept-- }
        }
        return kept
    }

    /**
     * Percentile clipping : rejette ce qui s'ecarte de la mediane de plus
     * d'une fraction donnee. Robuste avec tres peu de poses, la ou toute
     * estimation d'ecart-type serait absurde.
     */
    private fun percentileClip(
        values: FloatArray, n: Int, p: Params, scratch: FloatArray, accept: BooleanArray,
    ): Int {
        System.arraycopy(values, 0, scratch, 0, n)
        val med = Stats.medianInPlace(scratch, 0, n)
        val denom = if (abs(med) > 1e-7f) abs(med) else 1e-7f
        var kept = 0
        for (i in 0 until n) {
            val d = (values[i] - med) / denom
            accept[i] = d >= -p.percentileLow && d <= p.percentileHigh
            if (accept[i]) kept++
        }
        if (kept < 2) { for (i in 0 until n) accept[i] = true; return n }
        return kept
    }

    private fun sigmaClip(
        values: FloatArray, n: Int, p: Params, scratch: FloatArray, accept: BooleanArray, useMedian: Boolean,
    ): Int {
        var kept = n
        repeat(p.iterations) {
            var m = 0.0
            var count = 0
            for (i in 0 until n) if (accept[i]) { m += values[i]; count++ }
            if (count < 3) return kept
            val center: Float
            val sigma: Float
            if (useMedian) {
                var k = 0
                for (i in 0 until n) if (accept[i]) scratch[k++] = values[i]
                center = Stats.medianInPlace(scratch, 0, k)
                for (i in 0 until k) scratch[i] = abs(scratch[i] - center)
                sigma = 1.4826f * Stats.medianInPlace(scratch, 0, k)
            } else {
                center = (m / count).toFloat()
                var v = 0.0
                for (i in 0 until n) if (accept[i]) {
                    val d = (values[i] - center).toDouble(); v += d * d
                }
                sigma = sqrt(v / (count - 1)).toFloat()
            }
            if (sigma <= 1e-9f) return kept
            var removed = 0
            for (i in 0 until n) {
                if (!accept[i]) continue
                val d = (values[i] - center) / sigma
                if (d < -p.sigmaLow || d > p.sigmaHigh) { accept[i] = false; removed++ }
            }
            kept -= removed
            if (removed == 0 || kept < 3) return kept
        }
        return kept
    }

    /**
     * Winsorized sigma clipping (Huber).
     *
     * L'idee : au lieu d'ecarter les extremes pour estimer la dispersion,
     * on les *remplace* par les valeurs seuils. L'estimateur d'echelle
     * reste alors non biaise meme quand la pile contient plusieurs valeurs
     * aberrantes du meme cote, cas ou le sigma-clipping classique gonfle
     * sigma et ne rejette plus rien.
     */
    private fun winsorized(
        values: FloatArray, n: Int, p: Params, scratch: FloatArray, accept: BooleanArray,
    ): Int {
        var kept = n
        repeat(p.iterations) {
            var k = 0
            for (i in 0 until n) if (accept[i]) scratch[k++] = values[i]
            if (k < 4) return kept
            val work = scratch.copyOf(k)
            val median = Stats.medianInPlace(work.copyOf(), 0, k)
            var sigma = 1.4826f * madOf(work, k, median)
            if (sigma <= 1e-9f) return kept

            // Winsorisation iterative : on ecrete a +-1.5 sigma et on
            // reestime, jusqu'a convergence de sigma (Huber, 1981).
            var prevSigma = Float.MAX_VALUE
            var med = median
            var iter = 0
            while (abs(sigma - prevSigma) / max(sigma, 1e-9f) > 0.0005f && iter < 10) {
                prevSigma = sigma
                val lo = med - 1.5f * sigma
                val hi = med + 1.5f * sigma
                for (i in 0 until k) work[i] = work[i].coerceIn(lo, hi)
                med = Stats.medianInPlace(work.copyOf(), 0, k)
                // 1.134 : facteur de correction du biais introduit par la winsorisation
                sigma = 1.134f * 1.4826f * madOf(work, k, med)
                if (sigma <= 1e-9f) break
                iter++
            }
            if (sigma <= 1e-9f) return kept

            var removed = 0
            for (i in 0 until n) {
                if (!accept[i]) continue
                val d = (values[i] - med) / sigma
                if (d < -p.sigmaLow || d > p.sigmaHigh) { accept[i] = false; removed++ }
            }
            kept -= removed
            if (removed == 0 || kept < 3) return kept
        }
        return kept
    }

    private fun madOf(work: FloatArray, k: Int, med: Float): Float {
        val dev = FloatArray(k) { abs(work[it] - med) }
        return Stats.medianInPlace(dev, 0, k)
    }

    /**
     * Linear fit clipping.
     *
     * On trie la pile et on ajuste une droite sur les valeurs ordonnees ;
     * les pixels s'ecartant de plus de k fois l'ecart-type des residus sont
     * rejetes. C'est l'algorithme le plus performant au-dela de 25 poses,
     * en particulier quand les poses portent des gradients de fond
     * d'orientations differentes — exactement le cas d'une longue session
     * en site periurbain.
     */
    private fun linearFit(
        values: FloatArray, n: Int, p: Params, scratch: FloatArray, accept: BooleanArray, xs: FloatArray?,
    ): Int {
        var kept = n
        val order = IntArray(n) { it }
        // Tri par insertion sur les indices : n est petit (nombre de poses).
        for (i in 1 until n) {
            val v = order[i]
            var j = i - 1
            while (j >= 0 && values[order[j]] > values[v]) { order[j + 1] = order[j]; j-- }
            order[j + 1] = v
        }
        val x = xs ?: FloatArray(n) { it.toFloat() }

        repeat(p.iterations) {
            var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0
            var count = 0
            for (r in 0 until n) {
                val i = order[r]
                if (!accept[i]) continue
                val xv = x[count].toDouble()
                val yv = values[i].toDouble()
                sx += xv; sy += yv; sxx += xv * xv; sxy += xv * yv
                count++
            }
            if (count < 4) return kept
            val denom = count * sxx - sx * sx
            if (abs(denom) < 1e-12) return kept
            val slope = (count * sxy - sx * sy) / denom
            val intercept = (sy - slope * sx) / count

            var k = 0
            var ss = 0.0
            for (r in 0 until n) {
                val i = order[r]
                if (!accept[i]) continue
                val res = values[i] - (slope * k + intercept)
                scratch[k] = res.toFloat()
                ss += res * res
                k++
            }
            val sigma = sqrt(ss / max(1, k - 2)).toFloat()
            if (sigma <= 1e-9f) return kept

            var removed = 0
            k = 0
            for (r in 0 until n) {
                val i = order[r]
                if (!accept[i]) continue
                val d = scratch[k] / sigma
                k++
                if (d < -p.sigmaLow || d > p.sigmaHigh) { accept[i] = false; removed++ }
            }
            kept -= removed
            if (removed == 0 || kept < 4) return kept
        }
        return kept
    }

    /**
     * Generalized Extreme Studentized Deviate (Rosner, 1983).
     *
     * Test statistique formel : on teste successivement l'hypothese « il y a
     * exactement i valeurs aberrantes » pour i croissant, et on retient le
     * plus grand i significatif. Contrairement au sigma-clipping, le taux de
     * faux rejet est controle explicitement, ce qui protege le signal faible
     * sur les tres grandes piles.
     */
    private fun gesd(
        values: FloatArray, n: Int, p: Params, scratch: FloatArray, accept: BooleanArray,
    ): Int {
        val maxOut = (n * p.gesdOutliers).toInt().coerceIn(1, n - 3)
        if (maxOut < 1) return n
        val removedIdx = IntArray(maxOut)
        var lastSignificant = -1

        for (step in 0 until maxOut) {
            var k = 0
            var sum = 0.0
            for (i in 0 until n) if (accept[i]) { scratch[k++] = values[i]; sum += values[i] }
            if (k < 4) break
            val mean = sum / k
            var v = 0.0
            for (i in 0 until k) { val d = scratch[i] - mean; v += d * d }
            val sd = sqrt(v / (k - 1))
            if (sd < 1e-12) break

            var worst = -1
            var worstR = -1.0
            for (i in 0 until n) {
                if (!accept[i]) continue
                val r = abs(values[i] - mean) / sd
                if (r > worstR) { worstR = r; worst = i }
            }
            if (worst < 0) break

            // Valeur critique lambda_i de Rosner, avec la loi de Student
            // approchee par sa forme asymptotique (suffisant pour k >= 8).
            val pq = 1.0 - p.gesdSignificance / (2.0 * k)
            val t = studentQuantile(pq, k - 2)
            val lambda = ((k - 1) * t) / sqrt((k - 2 + t * t) * k.toDouble())
            accept[worst] = false
            removedIdx[step] = worst
            if (worstR > lambda) lastSignificant = step
        }

        // Seules les valeurs jusqu'au dernier test significatif sont rejetees.
        for (step in lastSignificant + 1 until maxOut) {
            val i = removedIdx[step]
            if (i in 0 until n) accept[i] = true
        }
        var kept = 0
        for (i in 0 until n) if (accept[i]) kept++
        if (kept < 3) { for (i in 0 until n) accept[i] = true; return n }
        return kept
    }

    /**
     * Quantile de la loi de Student, par approximation de Cornish-Fisher a
     * partir du quantile normal. Precision suffisante (< 1 %) pour df >= 5,
     * ce qui est toujours verifie ici puisque GESD n'est propose qu'au-dela
     * de 25 poses.
     */
    private fun studentQuantile(p: Double, df: Int): Double {
        val z = normalQuantile(p)
        val g1 = (z * z * z + z) / 4.0
        val g2 = (5 * Math.pow(z, 5.0) + 16 * z * z * z + 3 * z) / 96.0
        val g3 = (3 * Math.pow(z, 7.0) + 19 * Math.pow(z, 5.0) + 17 * z * z * z - 15 * z) / 384.0
        val d = df.toDouble()
        return z + g1 / d + g2 / (d * d) + g3 / (d * d * d)
    }

    /** Quantile de la loi normale centree reduite (Acklam / Moro). */
    fun normalQuantile(p: Double): Double {
        if (p <= 0.0) return -8.0
        if (p >= 1.0) return 8.0
        val a = doubleArrayOf(-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02,
            1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00)
        val b = doubleArrayOf(-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02,
            6.680131188771972e+01, -1.328068155288572e+01)
        val c = doubleArrayOf(-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00,
            -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00)
        val d = doubleArrayOf(7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00,
            3.754408661907416e+00)
        val pLow = 0.02425
        return when {
            p < pLow -> {
                val q = sqrt(-2 * kotlin.math.ln(p))
                (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1)
            }
            p <= 1 - pLow -> {
                val q = p - 0.5
                val r = q * q
                (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q /
                    (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1)
            }
            else -> {
                val q = sqrt(-2 * kotlin.math.ln(1 - p))
                -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1)
            }
        }
    }
}
