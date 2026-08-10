package com.astrostack.core.process

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sinh

/**
 * Etirement de l'histogramme : passage du lineaire au visible.
 *
 * Le probleme fondamental : la dynamique d'une image du ciel profond couvre
 * plusieurs ordres de grandeur, alors qu'un ecran en offre deux. Etirer sans
 * methode revient soit a noyer le signal faible, soit a bruler les etoiles.
 *
 * Quatre transferts sont fournis, du plus simple au plus controlable :
 *
 * - [Method.MTF] : fonction de transfert des tons moyens de PixInsight/Siril.
 *   Un seul parametre, tres previsible.
 * - [Method.AUTO] : MTF dont les parametres sont deduits de la statistique
 *   de l'image (mediane et MAD), reproduisant l'autostretch de Siril.
 *   C'est ce qui doit etre propose par defaut a l'utilisateur.
 * - [Method.ASINH] : arcsinus hyperbolique. Preserve les rapports de
 *   couleur bien mieux que la MTF, donc a privilegier quand les etoiles
 *   doivent garder leur teinte.
 * - [Method.GHS] : etirement hyperbolique generalise (Payne & Cranfield,
 *   2021). Le plus puissant : un point de symetrie choisit *ou* le contraste
 *   est ajoute, ce qui permet de reveler la nebulosite sans toucher au fond
 *   ni aux hautes lumieres.
 */
object Stretch {

    enum class Method { MTF, AUTO, ASINH, GHS, LINEAR }

    data class Options(
        val method: Method = Method.AUTO,
        /** Point noir, en unites normalisees. */
        val shadows: Float = 0f,
        /** Balance des tons moyens, 0 a 1. Plus petit = etirement plus fort. */
        val midtones: Float = 0.25f,
        /** Point blanc. */
        val highlights: Float = 1f,
        /** AUTO : cible du fond de ciel apres etirement. 0,25 est la valeur de Siril. */
        val targetBackground: Float = 0.25f,
        /** AUTO : ecretage du point noir, en sigma sous la mediane. */
        val shadowsClipping: Float = -2.8f,
        /** ASINH : facteur d'etirement. */
        val asinhStretch: Float = 100f,
        /** ASINH : point noir. */
        val asinhBlackPoint: Float = 0f,
        /** GHS : intensite (D). */
        val ghsStretch: Float = 1.5f,
        /** GHS : contraste local (b). b = 0 donne une exponentielle, b < 0 une loi de puissance. */
        val ghsLocal: Float = 0f,
        /** GHS : point de symetrie (SP), la ou le contraste est maximal. */
        val ghsSymmetry: Float = 0.1f,
        /** GHS : protection des ombres (LP) et des hautes lumieres (HP). */
        val ghsShadowProtect: Float = 0f,
        val ghsHighlightProtect: Float = 1f,
        /** Traite les canaux ensemble (preserve la couleur) ou separement (neutralise). */
        val linked: Boolean = true,
    )

    fun apply(img: FloatImage, opt: Options = Options()): FloatImage = when (opt.method) {
        Method.LINEAR -> rescale(img, opt.shadows, opt.highlights)
        Method.MTF -> mtfStretch(img, opt.shadows, opt.midtones, opt.highlights)
        Method.AUTO -> autoStretch(img, opt)
        Method.ASINH -> asinhStretch(img, opt)
        Method.GHS -> ghsStretch(img, opt)
    }

    /**
     * Fonction de transfert des tons moyens.
     * `MTF(x, m) = ((m-1)x) / ((2m-1)x - m)`, definie sur [0,1].
     */
    fun mtf(x: Float, m: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        if (m <= 0f) return 1f
        if (m >= 1f) return 0f
        if (m == 0.5f) return x
        val num = (m - 1f) * x
        val den = (2f * m - 1f) * x - m
        return if (abs(den) < 1e-9f) x else num / den
    }

    fun mtfStretch(img: FloatImage, lo: Float, mid: Float, hi: Float): FloatImage {
        val out = img.copy()
        val span = (hi - lo).coerceAtLeast(1e-6f)
        for (i in out.data.indices) {
            val x = ((img.data[i] - lo) / span).coerceIn(0f, 1f)
            out.data[i] = mtf(x, mid)
        }
        return out
    }

    /**
     * Autostretch : parametres deduits de la statistique de l'image.
     *
     * Point noir place a `mediane + c.MAD` (c negatif), et tons moyens
     * choisis pour que le fond de ciel arrive precisement a la cible. C'est
     * l'algorithme de la visualisation « autostretch » de Siril, mais
     * applique de facon permanente ici.
     *
     * En mode lie, les trois canaux partagent les memes parametres, ce qui
     * *conserve* la dominante de couleur : c'est voulu, l'etalonnage
     * colorimetrique doit avoir eu lieu avant.
     */
    fun autoStretch(img: FloatImage, opt: Options = Options()): FloatImage {
        val out = img.copy()
        if (opt.linked) {
            var med = 0f
            var mad = 0f
            for (c in 0 until img.channels) {
                val s = Stats.sampleChannel(img, c)
                val m = Stats.median(s)
                med += m
                mad += Stats.mad(s, m)
            }
            med /= img.channels
            mad = (mad / img.channels) * 1.4826f
            val (lo, mid) = autoParams(med, mad, opt)
            for (i in out.data.indices) {
                val x = ((img.data[i] - lo) / (1f - lo).coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
                out.data[i] = mtf(x, mid)
            }
        } else {
            for (c in 0 until img.channels) {
                val s = Stats.sampleChannel(img, c)
                val m = Stats.median(s)
                val mad = Stats.mad(s, m) * 1.4826f
                val (lo, mid) = autoParams(m, mad, opt)
                val o = img.offset(c)
                for (i in 0 until img.pixelsPerChannel) {
                    val x = ((img.data[o + i] - lo) / (1f - lo).coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
                    out.data[o + i] = mtf(x, mid)
                }
            }
        }
        return out
    }

    private fun autoParams(median: Float, mad: Float, opt: Options): Pair<Float, Float> {
        val sigma = if (mad > 1e-8f) mad else 1e-4f
        val lo = (median + opt.shadowsClipping * sigma).coerceIn(0f, 0.98f)
        val normalizedMedian = ((median - lo) / (1f - lo).coerceAtLeast(1e-6f)).coerceIn(1e-6f, 0.999f)
        // Inversion de MTF : quel m amene normalizedMedian sur la cible ?
        val target = opt.targetBackground.coerceIn(0.001f, 0.999f)
        val mid = solveMidtones(normalizedMedian, target)
        return Pair(lo, mid)
    }

    /**
     * Resout `MTF(x, m) = target` en m. La MTF etant monotone en m, une
     * dichotomie converge en une trentaine d'iterations, largement assez
     * rapide et sans risque de divergence.
     */
    fun solveMidtones(x: Float, target: Float): Float {
        var lo = 1e-5f
        var hi = 1f - 1e-5f
        repeat(40) {
            val m = 0.5f * (lo + hi)
            if (mtf(x, m) < target) hi = m else lo = m
        }
        return 0.5f * (lo + hi)
    }

    /**
     * Etirement arcsinh.
     *
     * `f(x) = asinh(beta.x) / asinh(beta)`, applique a la *luminance* et
     * reporte proportionnellement sur les trois canaux. C'est ce report
     * proportionnel qui preserve la teinte : contrairement a la MTF appliquee
     * canal par canal, les etoiles ne virent pas au blanc.
     */
    fun asinhStretch(img: FloatImage, opt: Options = Options()): FloatImage {
        val out = img.copy()
        val beta = opt.asinhStretch.coerceAtLeast(1e-3f)
        val norm = asinh(beta.toDouble()).toFloat()
        val bp = opt.asinhBlackPoint
        val n = img.pixelsPerChannel

        if (img.channels == 1) {
            for (i in 0 until n) {
                val x = ((img.data[i] - bp) / (1f - bp).coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
                out.data[i] = (asinh((beta * x).toDouble()) / norm).toFloat()
            }
            return out
        }

        for (i in 0 until n) {
            val r = ((img.data[i] - bp) / (1f - bp).coerceAtLeast(1e-6f)).coerceAtLeast(0f)
            val g = ((img.data[n + i] - bp) / (1f - bp).coerceAtLeast(1e-6f)).coerceAtLeast(0f)
            val b = ((img.data[2 * n + i] - bp) / (1f - bp).coerceAtLeast(1e-6f)).coerceAtLeast(0f)
            val l = (r + g + b) / 3f
            if (l <= 1e-9f) { out.data[i] = 0f; out.data[n + i] = 0f; out.data[2 * n + i] = 0f; continue }
            val k = (asinh((beta * l).toDouble()) / norm / l).toFloat()
            out.data[i] = (r * k).coerceIn(0f, 1f)
            out.data[n + i] = (g * k).coerceIn(0f, 1f)
            out.data[2 * n + i] = (b * k).coerceIn(0f, 1f)
        }
        return out
    }

    /**
     * Etirement hyperbolique generalise.
     *
     * La transformation est definie par morceaux autour du point de symetrie
     * SP, avec continuite de la fonction et de sa derivee. Deux regimes :
     *  - `b > 0` : famille hyperbolique generalisee ;
     *  - `b = 0` : cas limite exponentiel ;
     *  - `b < 0` : loi de puissance (contraste plus doux).
     *
     * Le resultat est ensuite renormalise sur [0,1] en tenant compte des
     * points de protection LP et HP, qui rendent lineaires les portions
     * situees hors de la zone d'interet.
     */
    fun ghsStretch(img: FloatImage, opt: Options = Options()): FloatImage {
        val d = opt.ghsStretch.toDouble()
        val b = opt.ghsLocal.toDouble()
        val sp = opt.ghsSymmetry.toDouble().coerceIn(0.0, 1.0)
        val lp = opt.ghsShadowProtect.toDouble().coerceIn(0.0, sp)
        val hp = opt.ghsHighlightProtect.toDouble().coerceIn(sp, 1.0)

        val f = GhsTransfer(d, b, sp, lp, hp)
        val out = img.copy()
        if (opt.linked && img.channels == 3) {
            val n = img.pixelsPerChannel
            for (i in 0 until n) {
                val r = img.data[i].coerceIn(0f, 1f)
                val g = img.data[n + i].coerceIn(0f, 1f)
                val bl = img.data[2 * n + i].coerceIn(0f, 1f)
                val l = (r + g + bl) / 3f
                if (l <= 1e-9f) continue
                val k = (f.eval(l.toDouble()) / l).toFloat()
                out.data[i] = (r * k).coerceIn(0f, 1f)
                out.data[n + i] = (g * k).coerceIn(0f, 1f)
                out.data[2 * n + i] = (bl * k).coerceIn(0f, 1f)
            }
        } else {
            for (i in out.data.indices) {
                out.data[i] = f.eval(img.data[i].coerceIn(0f, 1f).toDouble()).toFloat()
            }
        }
        return out
    }

    /**
     * Noyau de la transformation GHS, tabule.
     *
     * Plutot que d'evaluer les expressions analytiques par morceaux des
     * millions de fois, on echantillonne la fonction sur 4096 points et on
     * interpole lineairement : l'erreur est tres inferieure au quantum d'un
     * codage 16 bits, pour un cout divise par un ordre de grandeur.
     */
    class GhsTransfer(
        private val d: Double,
        private val b: Double,
        private val sp: Double,
        private val lp: Double,
        private val hp: Double,
        tableSize: Int = 4096,
    ) {
        private val table = DoubleArray(tableSize)

        init {
            val raw = DoubleArray(tableSize)
            for (i in 0 until tableSize) {
                raw[i] = core(i.toDouble() / (tableSize - 1))
            }
            val lo = raw.first()
            val hi = raw.last()
            val span = if (abs(hi - lo) > 1e-12) hi - lo else 1.0
            for (i in 0 until tableSize) table[i] = ((raw[i] - lo) / span).coerceIn(0.0, 1.0)
        }

        private fun core(x: Double): Double {
            if (d <= 1e-9) return x
            // Zones de protection : lineaires, donc sans contraste ajoute.
            if (x < lp) return coreInner(lp) * (x / lp.coerceAtLeast(1e-9))
            if (x > hp) {
                val top = coreInner(hp)
                return top + (x - hp) * (1.0 - top) / (1.0 - hp).coerceAtLeast(1e-9)
            }
            return coreInner(x)
        }

        private fun coreInner(x: Double): Double {
            val t = x - sp
            return when {
                abs(b) < 1e-9 -> {
                    // Cas limite exponentiel.
                    if (t >= 0) 1.0 - exp(-d * t) else -(1.0 - exp(d * t))
                }
                b > 0 -> {
                    val q = 1.0 + b * d * abs(t)
                    val v = (q.pow(1.0 / b) - 1.0) / b
                    if (t >= 0) v else -v
                }
                else -> {
                    val bb = -b
                    val v = ln(1.0 + bb * d * abs(t)) / bb
                    if (t >= 0) v else -v
                }
            }
        }

        fun eval(x: Double): Double {
            val f = (x.coerceIn(0.0, 1.0) * (table.size - 1))
            val i0 = f.toInt().coerceAtMost(table.size - 2)
            val t = f - i0
            return table[i0] * (1 - t) + table[i0 + 1] * t
        }
    }

    /** Etirement lineaire simple entre deux bornes. */
    fun rescale(img: FloatImage, lo: Float, hi: Float): FloatImage {
        val out = img.copy()
        val span = (hi - lo).coerceAtLeast(1e-9f)
        for (i in out.data.indices) out.data[i] = ((img.data[i] - lo) / span).coerceIn(0f, 1f)
        return out
    }

    /** Normalisation automatique sur les percentiles : utile en previsualisation. */
    fun autoRescale(img: FloatImage, loPercentile: Double = 0.001, hiPercentile: Double = 0.9995): FloatImage {
        val s = Stats.sampleChannel(img, 0)
        val lo = Stats.percentile(s, loPercentile)
        val hi = Stats.percentile(s, hiPercentile)
        return rescale(img, lo, hi)
    }

    /**
     * Courbe de transfert definie par points de controle, interpolee par
     * spline cubique monotone (Fritsch-Carlson) : garantit l'absence
     * d'inversion de contraste, contrairement a une spline naturelle.
     */
    fun curve(img: FloatImage, points: List<Pair<Float, Float>>): FloatImage {
        if (points.size < 2) return img.copy()
        val pts = points.sortedBy { it.first }
        val n = pts.size
        val xs = DoubleArray(n) { pts[it].first.toDouble() }
        val ys = DoubleArray(n) { pts[it].second.toDouble() }
        val m = monotoneSlopes(xs, ys)

        val table = FloatArray(1024)
        for (i in table.indices) {
            val x = i / (table.size - 1.0)
            table[i] = evalHermite(xs, ys, m, x).toFloat().coerceIn(0f, 1f)
        }
        val out = img.copy()
        for (i in out.data.indices) {
            val f = img.data[i].coerceIn(0f, 1f) * (table.size - 1)
            val i0 = f.toInt().coerceAtMost(table.size - 2)
            val t = f - i0
            out.data[i] = table[i0] * (1 - t) + table[i0 + 1] * t
        }
        return out
    }

    private fun monotoneSlopes(xs: DoubleArray, ys: DoubleArray): DoubleArray {
        val n = xs.size
        val delta = DoubleArray(n - 1)
        for (i in 0 until n - 1) {
            val dx = (xs[i + 1] - xs[i]).coerceAtLeast(1e-9)
            delta[i] = (ys[i + 1] - ys[i]) / dx
        }
        val m = DoubleArray(n)
        m[0] = delta[0]
        m[n - 1] = delta[n - 2]
        for (i in 1 until n - 1) m[i] = 0.5 * (delta[i - 1] + delta[i])
        for (i in 0 until n - 1) {
            if (abs(delta[i]) < 1e-12) { m[i] = 0.0; m[i + 1] = 0.0; continue }
            val a = m[i] / delta[i]
            val bb = m[i + 1] / delta[i]
            val s = a * a + bb * bb
            if (s > 9.0) {
                val t = 3.0 / kotlin.math.sqrt(s)
                m[i] = t * a * delta[i]
                m[i + 1] = t * bb * delta[i]
            }
        }
        return m
    }

    private fun evalHermite(xs: DoubleArray, ys: DoubleArray, m: DoubleArray, x: Double): Double {
        val n = xs.size
        if (x <= xs[0]) return ys[0]
        if (x >= xs[n - 1]) return ys[n - 1]
        var i = 0
        while (i < n - 2 && x > xs[i + 1]) i++
        val h = (xs[i + 1] - xs[i]).coerceAtLeast(1e-9)
        val t = (x - xs[i]) / h
        val t2 = t * t
        val t3 = t2 * t
        return (2 * t3 - 3 * t2 + 1) * ys[i] +
            (t3 - 2 * t2 + t) * h * m[i] +
            (-2 * t3 + 3 * t2) * ys[i + 1] +
            (t3 - t2) * h * m[i + 1]
    }

    /** Inverse d'un etirement asinh : retour approximatif au lineaire. */
    fun inverseAsinh(img: FloatImage, beta: Float): FloatImage {
        val out = img.copy()
        val norm = asinh(beta.toDouble())
        for (i in out.data.indices) {
            out.data[i] = (sinh(img.data[i] * norm) / beta).toFloat()
        }
        return out
    }

    /** Position du pic de l'histogramme : indicateur du niveau de fond apres etirement. */
    fun histogramPeak(img: FloatImage, channel: Int = 0, bins: Int = 512): Float {
        val hist = Stats.histogram(img, channel, bins)
        var best = 0
        var bestIdx = 0
        for (i in hist.indices) if (hist[i] > best) { best = hist[i]; bestIdx = i }
        return bestIdx.toFloat() / (bins - 1)
    }

    internal fun clamp01(v: Float) = max(0f, min(1f, v))
}
