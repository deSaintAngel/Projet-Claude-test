package com.astrostack.core.process

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import com.astrostack.core.registration.ModelFit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Extraction et retrait du gradient de fond de ciel.
 *
 * C'est l'etape qui change le plus radicalement le rendu d'une image
 * amateur : pollution lumineuse, lune, crepuscule et vignettage residuel
 * produisent tous un fond non uniforme qui, une fois l'image etiree,
 * ecrase completement le signal faible.
 *
 * Deux familles sont implementees, comme dans GraXpert et Siril :
 *
 * - [Model.POLYNOMIAL] : ajustement global d'un polynome de degre 1 a 6.
 *   Tres stable, ne peut pas « manger » l'objet, mais incapable de suivre un
 *   gradient complexe (plusieurs sources lumineuses).
 * - [Model.RBF] : interpolation par fonctions de base radiales
 *   (multiquadrique inverse) sur les points d'echantillonnage, avec
 *   regularisation. C'est l'algorithme que les auteurs de GraXpert ont
 *   contribue au noyau de Siril. Il epouse des gradients arbitraires, au
 *   prix d'un risque de surajustement si les points tombent sur l'objet.
 *
 * Le choix des points d'echantillonnage est automatique : grille reguliere,
 * puis rejet des tuiles dont la mediane depasse le fond global de plus de
 * k.sigma (donc contenant nebuleuse, galaxie ou etoile brillante).
 */
object Background {

    enum class Model { POLYNOMIAL, RBF }

    enum class Correction {
        /** Soustraction : correction d'une lumiere parasite additive (pollution lumineuse). */
        SUBTRACTION,

        /** Division : correction d'une reponse multiplicative (vignettage, flat imparfait). */
        DIVISION,
    }

    data class Options(
        val model: Model = Model.RBF,
        val correction: Correction = Correction.SUBTRACTION,
        /** Degre du polynome (modele polynomial). */
        val degree: Int = 4,
        /** Nombre de cellules par cote pour l'echantillonnage. */
        val gridSize: Int = 16,
        /** Tolerance de rejet des tuiles contenant du signal, en sigma. */
        val tolerance: Float = 1.0f,
        /** Lissage RBF : plus la valeur est elevee, plus le fond est doux. */
        val smoothing: Double = 0.5,
        /** Fraction de pixels les plus sombres retenue dans chaque tuile. */
        val samplePercentile: Double = 0.35,
        /** Conserve le niveau median d'origine apres correction. */
        val preserveLevel: Boolean = true,
    )

    data class Sample(val x: Double, val y: Double, val value: Double, val channel: Int)

    data class Result(val corrected: FloatImage, val background: FloatImage, val samples: List<Sample>)

    fun extract(img: FloatImage, opt: Options = Options(), manualSamples: List<Sample>? = null): Result {
        val bg = FloatImage(img.width, img.height, img.channels)
        val allSamples = ArrayList<Sample>()

        for (c in 0 until img.channels) {
            // Les points poses a la main sont valables pour tous les canaux :
            // seule leur position compte, la valeur est relue par canal.
            val samples = manualSamples?.map { Sample(it.x, it.y, sampleAt(img, c, it.x, it.y), c) }
                ?: autoSamples(img, c, opt)
            if (samples.size < 8) {
                // Pas assez de fond : on se rabat sur un niveau constant.
                val level = Stats.clipped(Stats.sampleChannel(img, c)).median
                val o = bg.offset(c)
                java.util.Arrays.fill(bg.data, o, o + bg.pixelsPerChannel, level)
                allSamples.addAll(samples)
                continue
            }
            allSamples.addAll(samples)
            when (opt.model) {
                Model.POLYNOMIAL -> fillPolynomial(bg, c, samples, opt.degree, img.width, img.height)
                Model.RBF -> fillRbf(bg, c, samples, opt.smoothing, img.width, img.height)
            }
        }

        val out = img.copy()
        for (c in 0 until img.channels) {
            val o = img.offset(c)
            val level = if (opt.preserveLevel) Stats.clipped(Stats.sampleChannel(img, c)).median else 0f
            when (opt.correction) {
                Correction.SUBTRACTION ->
                    for (i in 0 until img.pixelsPerChannel) out.data[o + i] = img.data[o + i] - bg.data[o + i] + level
                Correction.DIVISION -> {
                    var mean = 0.0
                    for (i in 0 until img.pixelsPerChannel) mean += bg.data[o + i]
                    mean /= img.pixelsPerChannel
                    val m = if (abs(mean) > 1e-9) mean.toFloat() else 1f
                    for (i in 0 until img.pixelsPerChannel) {
                        val d = bg.data[o + i]
                        out.data[o + i] = if (abs(d) > 1e-6f) img.data[o + i] / d * m else img.data[o + i]
                    }
                }
            }
        }
        return Result(out, bg, allSamples)
    }

    private fun sampleAt(img: FloatImage, c: Int, x: Double, y: Double): Double {
        val box = 8
        val x0 = (x.toInt() - box).coerceIn(0, img.width - 1)
        val x1 = (x.toInt() + box).coerceIn(0, img.width - 1)
        val y0 = (y.toInt() - box).coerceIn(0, img.height - 1)
        val y1 = (y.toInt() + box).coerceIn(0, img.height - 1)
        val buf = FloatArray((x1 - x0 + 1) * (y1 - y0 + 1))
        var n = 0
        for (yy in y0..y1) for (xx in x0..x1) buf[n++] = img[c, xx, yy]
        return Stats.medianInPlace(buf, 0, n).toDouble()
    }

    /**
     * Selection automatique des points de fond.
     *
     * Dans chaque tuile on prend le percentile bas des pixels (donc du fond,
     * pas de l'objet), puis on rejette les tuiles dont ce niveau depasse la
     * mediane globale de plus de `tolerance x sigma`. Ce double filtrage
     * evite a la fois les etoiles isolees et les grandes nebulosites.
     */
    fun autoSamples(img: FloatImage, c: Int, opt: Options): List<Sample> {
        val g = opt.gridSize.coerceAtLeast(3)
        val global = Stats.clipped(Stats.sampleChannel(img, c))
        val out = ArrayList<Sample>(g * g)
        val tileW = img.width / g
        val tileH = img.height / g
        if (tileW < 4 || tileH < 4) return out
        val buf = FloatArray(tileW * tileH)
        for (j in 0 until g) {
            for (i in 0 until g) {
                val x0 = i * tileW
                val y0 = j * tileH
                var n = 0
                for (y in y0 until y0 + tileH) {
                    for (x in x0 until x0 + tileW) buf[n++] = img[c, x, y]
                }
                if (n < 8) continue
                val k = (n * opt.samplePercentile).toInt().coerceIn(0, n - 1)
                val v = Stats.select(buf.copyOf(n), 0, n, k)
                if (v > global.median + opt.tolerance * global.sigma) continue
                out.add(Sample(x0 + tileW / 2.0, y0 + tileH / 2.0, v.toDouble(), c))
            }
        }
        return out
    }

    /** Ajustement polynomial 2D par moindres carres sur les echantillons. */
    private fun fillPolynomial(
        bg: FloatImage, c: Int, samples: List<Sample>, degree: Int, w: Int, h: Int,
    ) {
        val d = degree.coerceIn(1, 6)
        val terms = (d + 1) * (d + 2) / 2
        if (samples.size < terms) {
            val o = bg.offset(c)
            val mean = samples.sumOf { it.value } / samples.size
            java.util.Arrays.fill(bg.data, o, o + bg.pixelsPerChannel, mean.toFloat())
            return
        }
        val ata = Array(terms) { DoubleArray(terms) }
        val atb = DoubleArray(terms)
        val basis = DoubleArray(terms)
        val sx = 2.0 / w
        val sy = 2.0 / h
        for (s in samples) {
            fillBasis(basis, s.x * sx - 1.0, s.y * sy - 1.0, d)
            for (i in 0 until terms) {
                for (j in 0 until terms) ata[i][j] += basis[i] * basis[j]
                atb[i] += basis[i] * s.value
            }
        }
        // Regularisation de Tikhonov : evite l'explosion aux bords quand les
        // echantillons ne couvrent pas tout le champ.
        for (i in 0 until terms) ata[i][i] += 1e-8
        val coeff = ModelFit.solve(ata, atb) ?: return
        val o = bg.offset(c)
        for (y in 0 until h) {
            val yn = y * sy - 1.0
            for (x in 0 until w) {
                fillBasis(basis, x * sx - 1.0, yn, d)
                var v = 0.0
                for (i in 0 until terms) v += coeff[i] * basis[i]
                bg.data[o + y * w + x] = v.toFloat()
            }
        }
    }

    private fun fillBasis(out: DoubleArray, x: Double, y: Double, degree: Int) {
        var k = 0
        for (i in 0..degree) {
            for (j in 0..(degree - i)) {
                out[k++] = Math.pow(x, i.toDouble()) * Math.pow(y, j.toDouble())
            }
        }
    }

    /**
     * Interpolation RBF multiquadrique inverse.
     *
     * `phi(r) = 1 / sqrt(r² + eps²)`, avec `eps` de l'ordre de l'espacement
     * des points : ce choix donne une surface tres douce, sans oscillation
     * de Runge, contrairement a une thin-plate spline sur des points
     * irregulierement repartis.
     *
     * Le systeme est resolu une fois (taille = nombre d'echantillons, soit
     * quelques centaines au plus), puis evalue sur une grille grossiere et
     * interpole bilineairement — evaluer la RBF sur chaque pixel couterait
     * `largeur x hauteur x nb_points` operations, inutilement.
     */
    private fun fillRbf(
        bg: FloatImage, c: Int, samples: List<Sample>, smoothing: Double, w: Int, h: Int,
    ) {
        val n = samples.size
        val spacing = sqrt((w.toDouble() * h) / n)
        val eps = spacing * 1.2
        val a = Array(n) { DoubleArray(n) }
        val b = DoubleArray(n)
        for (i in 0 until n) {
            b[i] = samples[i].value
            for (j in 0 until n) {
                val dx = samples[i].x - samples[j].x
                val dy = samples[i].y - samples[j].y
                a[i][j] = phi(sqrt(dx * dx + dy * dy), eps)
            }
            // Regularisation : lissage explicite du modele de fond.
            a[i][i] += smoothing * 1e-2
        }
        val coeff = ModelFit.solve(a, b) ?: run {
            val o = bg.offset(c)
            val mean = samples.sumOf { it.value } / n
            java.util.Arrays.fill(bg.data, o, o + bg.pixelsPerChannel, mean.toFloat())
            return
        }

        val gx = 64.coerceAtMost(max(4, w / 8))
        val gy = 64.coerceAtMost(max(4, h / 8))
        val grid = FloatArray(gx * gy)
        for (j in 0 until gy) {
            val y = (j + 0.5) * h / gy
            for (i in 0 until gx) {
                val x = (i + 0.5) * w / gx
                var v = 0.0
                for (k in 0 until n) {
                    val dx = x - samples[k].x
                    val dy = y - samples[k].y
                    v += coeff[k] * phi(sqrt(dx * dx + dy * dy), eps)
                }
                grid[j * gx + i] = v.toFloat()
            }
        }

        val o = bg.offset(c)
        for (y in 0 until h) {
            val fy = ((y + 0.5) * gy / h - 0.5).coerceIn(0.0, (gy - 1).toDouble())
            val j0 = fy.toInt().coerceAtMost(max(0, gy - 2))
            val j1 = (j0 + 1).coerceAtMost(gy - 1)
            val wy = (fy - j0).toFloat()
            for (x in 0 until w) {
                val fx = ((x + 0.5) * gx / w - 0.5).coerceIn(0.0, (gx - 1).toDouble())
                val i0 = fx.toInt().coerceAtMost(max(0, gx - 2))
                val i1 = (i0 + 1).coerceAtMost(gx - 1)
                val wx = (fx - i0).toFloat()
                val v = (1 - wy) * ((1 - wx) * grid[j0 * gx + i0] + wx * grid[j0 * gx + i1]) +
                    wy * ((1 - wx) * grid[j1 * gx + i0] + wx * grid[j1 * gx + i1])
                bg.data[o + y * w + x] = v
            }
        }
    }

    private fun phi(r: Double, eps: Double): Double = 1.0 / sqrt(r * r + eps * eps)

    /**
     * Retrait de gradient lineaire rapide : plan des moindres carres sur les
     * pixels de fond. Utile en previsualisation ou comme pretraitement avant
     * la detection d'etoiles.
     */
    fun removeLinearGradient(img: FloatImage): FloatImage {
        val opt = Options(model = Model.POLYNOMIAL, degree = 1, gridSize = 12)
        return extract(img, opt).corrected
    }

    /**
     * Estimation du vignettage residuel : profil radial median, exploitable
     * comme pseudo-flat quand aucune image de flat n'est disponible — cas
     * typique du Seestar.
     */
    fun radialFlat(img: FloatImage, bins: Int = 64): FloatImage {
        val out = FloatImage(img.width, img.height, img.channels)
        val cx = img.width / 2.0
        val cy = img.height / 2.0
        val maxR = sqrt(cx * cx + cy * cy)
        for (c in 0 until img.channels) {
            val sums = DoubleArray(bins)
            val counts = IntArray(bins)
            val o = img.offset(c)
            var y = 0
            val step = max(1, img.height / 512)
            while (y < img.height) {
                var x = 0
                while (x < img.width) {
                    val dx = x - cx
                    val dy = y - cy
                    val r = sqrt(dx * dx + dy * dy) / maxR
                    val b = (r * (bins - 1)).toInt().coerceIn(0, bins - 1)
                    sums[b] += img.data[o + y * img.width + x]
                    counts[b]++
                    x += step
                }
                y += step
            }
            val profile = DoubleArray(bins)
            var last = 1.0
            for (i in 0 until bins) {
                profile[i] = if (counts[i] > 0) sums[i] / counts[i] else last
                last = profile[i]
            }
            val center = profile[0].takeIf { abs(it) > 1e-9 } ?: 1.0
            for (yy in 0 until img.height) for (xx in 0 until img.width) {
                val dx = xx - cx
                val dy = yy - cy
                val r = sqrt(dx * dx + dy * dy) / maxR
                val f = r * (bins - 1)
                val i0 = f.toInt().coerceIn(0, bins - 1)
                val i1 = (i0 + 1).coerceAtMost(bins - 1)
                val t = f - i0
                val v = profile[i0] * (1 - t) + profile[i1] * t
                out.data[out.offset(c) + yy * img.width + xx] = (v / center).toFloat()
            }
        }
        return out
    }

    /** Mesure de l'inhomogeneite du fond, en pourcentage : avant/apres correction. */
    fun gradientAmplitude(img: FloatImage): Double {
        val samples = autoSamples(img, 0, Options(gridSize = 24))
        if (samples.size < 8) return 0.0
        var mn = Double.MAX_VALUE
        var mx = -Double.MAX_VALUE
        for (s in samples) { mn = kotlin.math.min(mn, s.value); mx = max(mx, s.value) }
        val med = Stats.medianInPlace(FloatArray(samples.size) { samples[it].value.toFloat() }, 0, samples.size)
        return if (abs(med) < 1e-9f) 0.0 else 100.0 * (mx - mn) / med
    }

    /** Utilitaire : conversion d'un niveau lineaire en magnitude relative. */
    fun toMagnitude(level: Double, zeroPoint: Double = 1.0): Double =
        if (level <= 0.0) Double.NaN else -2.5 * ln(level / zeroPoint) / ln(10.0)

    internal fun expSafe(x: Double) = exp(x.coerceIn(-60.0, 60.0))
}
