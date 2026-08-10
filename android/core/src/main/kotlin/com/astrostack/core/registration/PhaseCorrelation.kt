package com.astrostack.core.registration

import com.astrostack.core.image.FloatImage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Correlation de phase : estimation de translation pure, robuste aux
 * differences d'illumination.
 *
 * C'est la methode de reference pour le planetaire, le lunaire et le
 * solaire, ou il n'y a pas d'etoiles a apparier mais un motif contraste
 * (limbe, cratere, tache, granulation). La precision sous-pixel est
 * obtenue par ajustement parabolique du pic de correlation, ce qui suffit
 * largement en imagerie chanceuse ou l'on empile des centaines de trames.
 */
object PhaseCorrelation {

    data class Shift(val dx: Double, val dy: Double, val peak: Float, val confidence: Float)

    /**
     * @param window applique une fenetre de Hann. Indispensable : sans elle,
     *   la discontinuite aux bords cree une croix parasite dans le spectre
     *   qui domine le pic reel.
     * @param highPass attenue les tres basses frequences (gradient de fond),
     *   qui autrement pesent plus que la structure a aligner.
     */
    fun estimate(
        reference: FloatImage,
        moving: FloatImage,
        window: Boolean = true,
        highPass: Boolean = true,
        maxShift: Int = 0,
    ): Shift {
        require(reference.width == moving.width && reference.height == moving.height) {
            "La correlation de phase exige deux imagettes de meme taille"
        }
        val w = Fft.nextPowerOfTwo(reference.width)
        val h = Fft.nextPowerOfTwo(reference.height)
        val n = w * h

        val aR = FloatArray(n); val aI = FloatArray(n)
        val bR = FloatArray(n); val bI = FloatArray(n)
        fill(reference, aR, w, h, window)
        fill(moving, bR, w, h, window)

        Fft.transform2D(aR, aI, w, h, false)
        Fft.transform2D(bR, bI, w, h, false)

        // Spectre de puissance croise normalise : R = A . conj(B) / |A . conj(B)|
        for (i in 0 until n) {
            val cr = aR[i] * bR[i] + aI[i] * bI[i]
            val ci = aI[i] * bR[i] - aR[i] * bI[i]
            val mag = sqrt(cr * cr + ci * ci)
            if (mag > 1e-12f) { aR[i] = cr / mag; aI[i] = ci / mag } else { aR[i] = 0f; aI[i] = 0f }
        }

        if (highPass) applyHighPass(aR, aI, w, h)

        Fft.transform2D(aR, aI, w, h, true)

        var best = -Float.MAX_VALUE
        var bx = 0
        var by = 0
        var sum = 0.0
        var sum2 = 0.0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val v = aR[y * w + x]
                sum += v; sum2 += v.toDouble() * v
                if (maxShift > 0) {
                    val sx = if (x > w / 2) x - w else x
                    val sy = if (y > h / 2) y - h else y
                    if (abs(sx) > maxShift || abs(sy) > maxShift) continue
                }
                if (v > best) { best = v; bx = x; by = y }
            }
        }
        val mean = sum / n
        val sd = sqrt((sum2 / n - mean * mean).coerceAtLeast(1e-24))
        val confidence = ((best - mean) / sd).toFloat()

        // Interpolation parabolique sur les trois echantillons entourant le pic.
        val sx = subPixel(aR, w, h, bx, by, true)
        val sy = subPixel(aR, w, h, bx, by, false)
        var dx = (if (bx > w / 2) bx - w else bx) + sx
        var dy = (if (by > h / 2) by - h else by) + sy
        // Le pic donne le decalage de `moving` vers `reference`.
        dx = -dx
        dy = -dy
        return Shift(dx, dy, best, confidence)
    }

    private fun fill(img: FloatImage, dst: FloatArray, w: Int, h: Int, window: Boolean) {
        val src = if (img.channels == 1) img else img.meanChannel()
        var mean = 0.0
        for (v in src.data) mean += v
        mean /= src.data.size
        for (y in 0 until minOf(h, src.height)) {
            val wy = if (window) hann(y, src.height) else 1f
            for (x in 0 until minOf(w, src.width)) {
                val wx = if (window) hann(x, src.width) else 1f
                dst[y * w + x] = ((src[0, x, y] - mean).toFloat()) * wx * wy
            }
        }
    }

    private fun hann(i: Int, n: Int): Float =
        (0.5 * (1.0 - cos(2.0 * PI * i / (n - 1).coerceAtLeast(1)))).toFloat()

    /** Filtre de Butterworth passe-haut d'ordre 2, coupure a 3 % de Nyquist. */
    private fun applyHighPass(re: FloatArray, im: FloatArray, w: Int, h: Int) {
        val cut = 0.03
        for (y in 0 until h) {
            val fy = (if (y > h / 2) y - h else y).toDouble() / h
            for (x in 0 until w) {
                val fx = (if (x > w / 2) x - w else x).toDouble() / w
                val r = sqrt(fx * fx + fy * fy)
                val g = if (r < 1e-9) 0.0 else 1.0 / (1.0 + Math.pow(cut / r, 4.0))
                val i = y * w + x
                re[i] = (re[i] * g).toFloat()
                im[i] = (im[i] * g).toFloat()
            }
        }
    }

    private fun subPixel(c: FloatArray, w: Int, h: Int, px: Int, py: Int, horizontal: Boolean): Double {
        val idx = { x: Int, y: Int -> ((y + h) % h) * w + ((x + w) % w) }
        val cm = if (horizontal) c[idx(px - 1, py)] else c[idx(px, py - 1)]
        val c0 = c[idx(px, py)]
        val cp = if (horizontal) c[idx(px + 1, py)] else c[idx(px, py + 1)]
        val denom = 2f * c0 - cm - cp
        if (abs(denom) < 1e-12f) return 0.0
        val d = (0.5f * (cp - cm) / denom).toDouble()
        return if (abs(d) > 1.0) 0.0 else d
    }

    /**
     * Extension log-polaire : estime aussi rotation et echelle.
     *
     * Le module du spectre est invariant par translation ; en coordonnees
     * log-polaires, une rotation devient une translation en angle et une
     * homothetie une translation en log-rayon. Une seconde correlation de
     * phase donne donc les deux, avant de revenir a la translation.
     * Utile pour un premier alignement grossier quand il n'y a pas
     * d'etoiles exploitables mais que le champ tourne (lunaire en azimutal).
     */
    fun estimateRotationScale(reference: FloatImage, moving: FloatImage): Pair<Double, Double> {
        val size = Fft.nextPowerOfTwo(minOf(reference.width, reference.height)).coerceAtMost(512)
        val a = logPolarSpectrum(reference, size)
        val b = logPolarSpectrum(moving, size)
        val s = estimate(a, b, window = false, highPass = false)
        val angle = -s.dy * PI / size            // 180 deg sur toute la hauteur
        val logBase = ln(size / 2.0) / size
        val scale = Math.exp(-s.dx * logBase)
        return Pair(angle, scale)
    }

    private fun logPolarSpectrum(img: FloatImage, size: Int): FloatImage {
        val w = Fft.nextPowerOfTwo(img.width)
        val h = Fft.nextPowerOfTwo(img.height)
        val re = FloatArray(w * h)
        val im = FloatArray(w * h)
        fill(img, re, w, h, true)
        Fft.transform2D(re, im, w, h, false)
        val mag = FloatArray(w * h)
        for (i in mag.indices) mag[i] = ln(1f + sqrt(re[i] * re[i] + im[i] * im[i]))

        val out = FloatImage(size, size, 1)
        val maxR = minOf(w, h) / 2.0
        val logBase = ln(maxR) / size
        for (t in 0 until size) {
            val theta = PI * t / size
            val ct = cos(theta)
            val st = kotlin.math.sin(theta)
            for (r in 0 until size) {
                val rho = Math.exp(r * logBase)
                val fx = rho * ct
                val fy = rho * st
                val x = ((fx.toInt() + w) % w)
                val y = ((fy.toInt() + h) % h)
                out[0, r, t] = mag[y * w + x]
            }
        }
        return out
    }
}
