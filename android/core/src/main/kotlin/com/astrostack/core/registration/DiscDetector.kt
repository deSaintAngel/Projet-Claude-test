package com.astrostack.core.registration

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Detection du disque solaire ou lunaire, et du limbe.
 *
 * Objectif : aligner sur le *centre du disque*, ce qui est le seul mode
 * correct pour un transit (ISS, Mercure, Venus, avion) ou pour une eclipse.
 * Un alignement sur motif suivrait la granulation ou les crateres et ferait
 * deriver l'objet en transit d'une trame a l'autre.
 *
 * Deux etapes :
 *  1. centroide grossier par seuillage d'Otsu sur l'image binaire,
 *  2. affinage par ajustement d'un cercle sur les points de limbe detectes
 *     radialement (transition mi-hauteur), au sens des moindres carres
 *     algebriques (Kasa) suivi d'un rejet des points aberrants.
 */
object DiscDetector {

    data class Disc(val cx: Double, val cy: Double, val radius: Double, val coverage: Double, val partial: Boolean)

    /** Seuil d'Otsu sur l'histogramme, sans hypothese sur la dynamique. */
    fun otsuThreshold(img: FloatImage, bins: Int = 256): Float {
        val mono = if (img.channels == 1) img else img.meanChannel()
        val hist = IntArray(bins)
        var mn = Float.MAX_VALUE
        var mx = -Float.MAX_VALUE
        for (v in mono.data) { if (v < mn) mn = v; if (v > mx) mx = v }
        if (mx - mn < 1e-9f) return mn
        val scale = (bins - 1) / (mx - mn)
        for (v in mono.data) hist[((v - mn) * scale).toInt().coerceIn(0, bins - 1)]++
        val total = mono.data.size
        var sum = 0.0
        for (i in 0 until bins) sum += i.toDouble() * hist[i]
        var sumB = 0.0
        var wB = 0
        var best = 0.0
        var bestT = 0
        for (i in 0 until bins) {
            wB += hist[i]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += i.toDouble() * hist[i]
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > best) { best = between; bestT = i }
        }
        return mn + bestT / scale
    }

    fun detect(img: FloatImage): Disc? {
        val mono = if (img.channels == 1) img else img.meanChannel()
        val w = mono.width
        val h = mono.height
        val thr = otsuThreshold(mono)

        var sx = 0.0
        var sy = 0.0
        var count = 0L
        for (y in 0 until h) for (x in 0 until w) {
            if (mono[0, x, y] > thr) { sx += x; sy += y; count++ }
        }
        if (count < 64) return null
        var cx = sx / count
        var cy = sy / count
        val approxR = sqrt(count / Math.PI)
        val coverage = count.toDouble() / (w.toDouble() * h)

        // Un disque qui deborde du champ (gros plan lunaire) ne peut pas etre
        // ajuste par un cercle : on se rabat sur le centroide.
        val partial = cx - approxR < 2 || cy - approxR < 2 || cx + approxR > w - 2 || cy + approxR > h - 2
        if (partial) return Disc(cx, cy, approxR, coverage, true)

        // Points de limbe : parcours radial sur 360 directions, recherche de
        // la transition a mi-hauteur entre le plateau interieur et le fond.
        val inner = interiorLevel(mono, cx, cy, approxR * 0.6)
        val outer = Stats.clipped(Stats.sampleChannel(mono, 0), 3f, 1f, 4).median
        val half = 0.5f * (inner + outer)
        val pts = ArrayList<DoubleArray>(360)
        for (a in 0 until 360) {
            val ang = a * Math.PI / 180.0
            val ca = kotlin.math.cos(ang)
            val sa = kotlin.math.sin(ang)
            var prev = inner
            var r = approxR * 0.7
            var hit = -1.0
            while (r < approxR * 1.4) {
                val x = cx + ca * r
                val y = cy + sa * r
                if (x < 1 || y < 1 || x > w - 2 || y > h - 2) break
                val v = mono.sampleBilinear(0, x.toFloat(), y.toFloat())
                if (v < half && prev >= half) {
                    val t = if (abs(prev - v) > 1e-9f) (prev - half) / (prev - v) else 0.5f
                    hit = r - 0.5 + t * 0.5
                    break
                }
                prev = v
                r += 0.5
            }
            if (hit > 0) pts.add(doubleArrayOf(cx + ca * hit, cy + sa * hit))
        }
        if (pts.size < 30) return Disc(cx, cy, approxR, coverage, false)

        var fit = fitCircle(pts) ?: return Disc(cx, cy, approxR, coverage, false)
        // Deux passes de rejet : montagnes lunaires et protuberances solaires
        // biaisent l'ajustement si on les conserve.
        repeat(2) {
            val res = DoubleArray(pts.size)
            for (i in pts.indices) {
                val dx = pts[i][0] - fit[0]
                val dy = pts[i][1] - fit[1]
                res[i] = abs(sqrt(dx * dx + dy * dy) - fit[2])
            }
            val arr = res.map { it.toFloat() }.toFloatArray()
            val med = Stats.medianInPlace(arr.copyOf(), 0, arr.size)
            val sigma = 1.4826f * Stats.mad(arr, med)
            val keep = ArrayList<DoubleArray>(pts.size)
            for (i in pts.indices) if (res[i] <= med + 2.5 * max(sigma.toDouble(), 0.2)) keep.add(pts[i])
            if (keep.size >= 20) {
                fit = fitCircle(keep) ?: fit
                pts.clear(); pts.addAll(keep)
            }
        }
        cx = fit[0]; cy = fit[1]
        return Disc(cx, cy, fit[2], coverage, false)
    }

    private fun interiorLevel(mono: FloatImage, cx: Double, cy: Double, r: Double): Float {
        val vals = ArrayList<Float>(512)
        var a = 0
        while (a < 360) {
            val ang = a * Math.PI / 180.0
            val x = (cx + kotlin.math.cos(ang) * r).toFloat()
            val y = (cy + kotlin.math.sin(ang) * r).toFloat()
            if (x >= 0 && y >= 0 && x < mono.width && y < mono.height) vals.add(mono.sampleBilinear(0, x, y))
            a += 3
        }
        if (vals.isEmpty()) return 1f
        val arr = FloatArray(vals.size) { vals[it] }
        return Stats.medianInPlace(arr, 0, arr.size)
    }

    /** Ajustement de cercle de Kasa : lineaire en (a, b, c) avec x²+y² = ax+by+c. */
    private fun fitCircle(pts: List<DoubleArray>): DoubleArray? {
        val n = pts.size
        if (n < 3) return null
        val ata = Array(3) { DoubleArray(3) }
        val atb = DoubleArray(3)
        for (p in pts) {
            val r = doubleArrayOf(p[0], p[1], 1.0)
            val z = p[0] * p[0] + p[1] * p[1]
            for (i in 0 until 3) {
                for (j in 0 until 3) ata[i][j] += r[i] * r[j]
                atb[i] += r[i] * z
            }
        }
        val s = ModelFit.solve(ata, atb) ?: return null
        val cx = s[0] / 2
        val cy = s[1] / 2
        val r2 = s[2] + cx * cx + cy * cy
        if (r2 <= 0) return null
        return doubleArrayOf(cx, cy, sqrt(r2))
    }

    /**
     * Transformation alignant le disque de [moving] sur celui de [reference].
     * Translation pure : le rayon apparent varie peu sur une session et une
     * mise a l'echelle degraderait la resolution.
     */
    fun align(reference: Disc, moving: Disc): Transform2D =
        Transform2D.translation(reference.cx - moving.cx, reference.cy - moving.cy)

    /** Masque du disque, utile pour proteger le fond de ciel lors du traitement. */
    fun discMask(width: Int, height: Int, disc: Disc, feather: Double = 3.0): FloatImage {
        val out = FloatImage(width, height, 1)
        for (y in 0 until height) for (x in 0 until width) {
            val dx = x - disc.cx
            val dy = y - disc.cy
            val d = sqrt(dx * dx + dy * dy)
            val v = ((disc.radius - d) / feather + 0.5).coerceIn(0.0, 1.0)
            out[0, x, y] = v.toFloat()
        }
        return out
    }

    /** Recadrage centre sur le disque, avec marge relative. */
    fun cropToDisc(img: FloatImage, disc: Disc, margin: Double = 1.15): FloatImage {
        val r = disc.radius * margin
        val x0 = max(0, (disc.cx - r).toInt())
        val y0 = max(0, (disc.cy - r).toInt())
        val x1 = min(img.width, (disc.cx + r).toInt())
        val y1 = min(img.height, (disc.cy + r).toInt())
        if (x1 - x0 < 8 || y1 - y0 < 8) return img.copy()
        return img.crop(x0, y0, x1 - x0, y1 - y0)
    }
}
