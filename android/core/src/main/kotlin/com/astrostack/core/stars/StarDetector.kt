package com.astrostack.core.stars

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Etoile detectee, avec sa PSF ajustee.
 *
 * [x]/[y] sont en coordonnees pixel sous-pixelliques (centroide pondere par
 * le flux, apres soustraction du fond local).
 */
data class Star(
    val x: Float,
    val y: Float,
    val flux: Float,
    val peak: Float,
    val background: Float,
    val fwhm: Float,
    val roundness: Float,
    val angle: Float,
    val snr: Float,
    val pixels: Int,
    val saturated: Boolean,
)

/**
 * Detection d'etoiles : seuillage sur fond local + composantes connexes +
 * moments de second ordre.
 *
 * Le schema suit celui de SExtractor / `findstar` de Siril :
 *   1. estimation robuste du fond et du bruit,
 *   2. soustraction d'un fond lisse (indispensable sur nebuleuse etendue,
 *      sans quoi la nebulosite depasse le seuil et forme une composante
 *      unique geante),
 *   3. seuillage a k.sigma, composantes connexes 8-voisins,
 *   4. filtrage morphologique (taille, rondeur, saturation),
 *   5. centroide et FWHM par moments, avec option d'ajustement gaussien.
 */
object StarDetector {

    data class Options(
        val sigmaThreshold: Float = 3.0f,
        val minPixels: Int = 4,
        val maxPixels: Int = 2000,
        val maxStars: Int = 2000,
        /** Rondeur minimale : 1 = cercle parfait. Filtre les trainees et les rayons cosmiques. */
        val minRoundness: Float = 0.35f,
        val saturationLevel: Float = 0.98f,
        val rejectSaturated: Boolean = false,
        /** Taille du noyau d'estimation du fond, en pixels. 0 = desactive. */
        val backgroundBox: Int = 64,
        val marginPixels: Int = 8,
    )

    fun detect(source: FloatImage, opt: Options = Options()): List<Star> {
        val mono = if (source.channels == 1) source else source.meanChannel()
        val w = mono.width
        val h = mono.height

        val bgMap = if (opt.backgroundBox > 0) coarseBackground(mono, opt.backgroundBox) else null
        val residual = FloatArray(w * h)
        if (bgMap != null) {
            for (i in residual.indices) residual[i] = mono.data[i] - bgMap[i]
        } else {
            System.arraycopy(mono.data, 0, residual, 0, residual.size)
        }

        val res = FloatImage(w, h, 1, residual)
        val stats = Stats.clipped(Stats.sampleChannel(res, 0))
        val noise = max(stats.sigma, Stats.noiseEstimate(res, 0)).coerceAtLeast(1e-7f)
        val threshold = stats.median + opt.sigmaThreshold * noise

        val visited = BooleanArray(w * h)
        val stack = IntArray(opt.maxPixels + 8)
        val comp = IntArray(opt.maxPixels + 8)
        val stars = ArrayList<Star>(min(opt.maxStars * 2, 8192))
        val m = opt.marginPixels

        for (y in m until h - m) {
            for (x in m until w - m) {
                val idx = y * w + x
                if (visited[idx] || residual[idx] <= threshold) continue
                var sp = 0
                var np = 0
                stack[sp++] = idx
                visited[idx] = true
                var overflow = false
                while (sp > 0) {
                    val p = stack[--sp]
                    if (np >= opt.maxPixels) { overflow = true; continue }
                    comp[np++] = p
                    val px = p % w
                    val py = p / w
                    for (dy in -1..1) for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = px + dx
                        val ny = py + dy
                        if (nx < m || ny < m || nx >= w - m || ny >= h - m) continue
                        val q = ny * w + nx
                        if (visited[q] || residual[q] <= threshold) continue
                        visited[q] = true
                        if (sp < stack.size) stack[sp++] = q
                    }
                }
                if (overflow || np < opt.minPixels) continue
                val star = measure(res, mono, comp, np, bgMap, noise, opt) ?: continue
                stars.add(star)
            }
        }

        stars.sortByDescending { it.flux }
        return if (stars.size > opt.maxStars) stars.subList(0, opt.maxStars).toList() else stars
    }

    private fun measure(
        res: FloatImage,
        original: FloatImage,
        comp: IntArray,
        n: Int,
        bgMap: FloatArray?,
        noise: Float,
        opt: Options,
    ): Star? {
        val w = res.width
        var sum = 0.0
        var sx = 0.0
        var sy = 0.0
        var peak = -Float.MAX_VALUE
        var peakIdx = comp[0]
        for (k in 0 until n) {
            val p = comp[k]
            val v = res.data[p]
            if (v <= 0f) continue
            val x = (p % w).toDouble()
            val y = (p / w).toDouble()
            sum += v
            sx += v * x
            sy += v * y
            if (v > peak) { peak = v; peakIdx = p }
        }
        if (sum <= 0.0) return null
        val cx = sx / sum
        val cy = sy / sum

        var mxx = 0.0
        var myy = 0.0
        var mxy = 0.0
        for (k in 0 until n) {
            val p = comp[k]
            val v = res.data[p]
            if (v <= 0f) continue
            val dx = (p % w) - cx
            val dy = (p / w) - cy
            mxx += v * dx * dx
            myy += v * dy * dy
            mxy += v * dx * dy
        }
        mxx /= sum; myy /= sum; mxy /= sum

        val common = 0.5 * (mxx + myy)
        val diff = sqrt(max(0.0, 0.25 * (mxx - myy) * (mxx - myy) + mxy * mxy))
        val lam1 = common + diff        // grand axe
        val lam2 = max(1e-9, common - diff)
        val sigMajor = sqrt(max(1e-9, lam1))
        val sigMinor = sqrt(lam2)
        val roundness = (sigMinor / sigMajor).toFloat()
        if (roundness < opt.minRoundness) return null

        // FWHM du disque equivalent : 2*sqrt(2 ln2) ~ 2.3548
        val fwhm = (2.3548 * sqrt(sigMajor * sigMinor)).toFloat()
        if (fwhm <= 0.5f || fwhm > 40f) return null

        val angle = (0.5 * atan2(2.0 * mxy, mxx - myy)).toFloat()
        val bg = bgMap?.get(peakIdx) ?: 0f
        val saturated = original.data[peakIdx] >= opt.saturationLevel
        if (saturated && opt.rejectSaturated) return null

        val snr = (sum / (noise * sqrt(n.toDouble()))).toFloat()

        return Star(
            x = cx.toFloat(), y = cy.toFloat(),
            flux = sum.toFloat(), peak = peak, background = bg,
            fwhm = fwhm, roundness = roundness, angle = angle,
            snr = snr, pixels = n, saturated = saturated,
        )
    }

    /**
     * Fond lisse par mediane sur grille + interpolation bilineaire.
     *
     * Une simple convolution box serait biaisee par les etoiles elles-memes ;
     * la mediane par tuile est l'approche de SExtractor et reste tres peu
     * couteuse (une tuile de 64x64 sous-echantillonnee).
     */
    fun coarseBackground(mono: FloatImage, box: Int): FloatArray {
        val w = mono.width
        val h = mono.height
        val gx = max(2, (w + box - 1) / box)
        val gy = max(2, (h + box - 1) / box)
        val grid = FloatArray(gx * gy)
        val buf = FloatArray(box * box / 4 + 4)
        for (j in 0 until gy) {
            for (i in 0 until gx) {
                val x0 = i * w / gx
                val x1 = ((i + 1) * w / gx).coerceAtMost(w)
                val y0 = j * h / gy
                val y1 = ((j + 1) * h / gy).coerceAtMost(h)
                var n = 0
                var y = y0
                val stepY = max(1, (y1 - y0) / 16)
                val stepX = max(1, (x1 - x0) / 16)
                while (y < y1 && n < buf.size) {
                    var x = x0
                    while (x < x1 && n < buf.size) {
                        buf[n++] = mono.data[y * w + x]
                        x += stepX
                    }
                    y += stepY
                }
                grid[j * gx + i] = if (n > 0) Stats.clipped(buf.copyOf(n), 2.5f, 2f, 3).median else 0f
            }
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val fy = ((y + 0.5f) * gy / h - 0.5f).coerceIn(0f, (gy - 1).toFloat())
            val j0 = fy.toInt().coerceAtMost(max(0, gy - 2))
            val j1 = (j0 + 1).coerceAtMost(gy - 1)
            val wy = fy - j0
            for (x in 0 until w) {
                val fx = ((x + 0.5f) * gx / w - 0.5f).coerceIn(0f, (gx - 1).toFloat())
                val i0 = fx.toInt().coerceAtMost(max(0, gx - 2))
                val i1 = (i0 + 1).coerceAtMost(gx - 1)
                val wx = fx - i0
                val v = (1 - wy) * ((1 - wx) * grid[j0 * gx + i0] + wx * grid[j0 * gx + i1]) +
                    wy * ((1 - wx) * grid[j1 * gx + i0] + wx * grid[j1 * gx + i1])
                out[y * w + x] = v
            }
        }
        return out
    }

    /** FWHM mediane : mesure de qualite d'une pose (seeing, mise au point, suivi). */
    fun medianFwhm(stars: List<Star>): Float {
        if (stars.isEmpty()) return Float.NaN
        val arr = FloatArray(stars.size) { stars[it].fwhm }
        return Stats.medianInPlace(arr, 0, arr.size)
    }

    /** Excentricite mediane : detecte le suivi defectueux et la rotation de champ. */
    fun medianEccentricity(stars: List<Star>): Float {
        if (stars.isEmpty()) return Float.NaN
        val arr = FloatArray(stars.size) {
            val r = stars[it].roundness.coerceIn(1e-3f, 1f)
            sqrt(max(0f, 1f - r * r))
        }
        return Stats.medianInPlace(arr, 0, arr.size)
    }

    /**
     * PSF gaussienne moyenne de l'image, reutilisee comme noyau de
     * deconvolution. Renvoie sigma en pixels.
     */
    fun averagePsfSigma(stars: List<Star>): Float {
        val f = medianFwhm(stars)
        return if (f.isNaN()) Float.NaN else f / 2.3548f
    }

    /** Filtre les etoiles proches d'une autre plus brillante (paires non resolues). */
    fun rejectCrowded(stars: List<Star>, minSeparation: Float = 6f): List<Star> {
        val sorted = stars.sortedByDescending { it.flux }
        val kept = ArrayList<Star>(sorted.size)
        val d2 = minSeparation * minSeparation
        for (s in sorted) {
            var ok = true
            for (k in kept) {
                val dx = k.x - s.x
                val dy = k.y - s.y
                if (dx * dx + dy * dy < d2) { ok = false; break }
            }
            if (ok) kept.add(s)
        }
        return kept
    }

    /** Masque binaire des etoiles, dilate de [growth] pixels. */
    fun starMask(width: Int, height: Int, stars: List<Star>, growth: Float = 1.5f): FloatImage {
        val mask = FloatImage(width, height, 1)
        for (s in stars) {
            val r = (s.fwhm * growth).coerceIn(1.5f, 60f)
            val r2 = r * r
            val x0 = max(0, (s.x - r).toInt())
            val x1 = min(width - 1, (s.x + r).toInt() + 1)
            val y0 = max(0, (s.y - r).toInt())
            val y1 = min(height - 1, (s.y + r).toInt() + 1)
            for (y in y0..y1) for (x in x0..x1) {
                val dx = x - s.x
                val dy = y - s.y
                val d = dx * dx + dy * dy
                if (d <= r2) {
                    // Bord adouci : evite les transitions dures lors du melange.
                    val v = 1f - sqrt(d / r2)
                    val i = y * width + x
                    if (v > mask.data[i]) mask.data[i] = v.coerceIn(0f, 1f)
                }
            }
        }
        return mask
    }

    internal fun distance(a: Star, b: Star): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    internal fun absF(v: Float) = abs(v)
}
