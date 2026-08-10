package com.astrostack.core.registration

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Alignement multi-points (MAP), equivalent des « alignment points » d'
 * AutoStakkert.
 *
 * Motivation physique : la turbulence atmospherique ne deforme pas l'image
 * de facon uniforme. Sur un champ large (Lune, Soleil) et meme sur Jupiter,
 * chaque zone isoplanetique subit un decalage propre. Un recalage global
 * fige la moyenne de ces decalages et laisse un flou residuel. Le MAP
 * decoupe l'image en zones, aligne chacune independamment par correlation
 * de phase, puis reconstruit un champ de deplacement continu.
 *
 * Le champ de deplacement est lisse (mediane + interpolation bilineaire sur
 * la grille) pour eviter les discontinuites qui produiraient un effet de
 * mosaique visible.
 */
object MultiPointAlign {

    data class Options(
        /** Cote du patch d'analyse, en pixels. Doit couvrir plusieurs zones isoplanetiques. */
        val patchSize: Int = 64,
        /** Espacement de la grille : patchSize/2 donne un recouvrement de 50 %. */
        val spacing: Int = 32,
        /** Deplacement local maximal accepte, en pixels. */
        val maxShift: Int = 12,
        /** Confiance minimale du pic de correlation (en sigma). */
        val minConfidence: Float = 4f,
        /** Contraste minimal du patch de reference : ignore le ciel vide. */
        val minPatchContrast: Float = 0.002f,
        /** Lissage median de la grille de deplacements (rayon en cellules). */
        val medianRadius: Int = 1,
    )

    /** Champ de deplacement echantillonne sur une grille reguliere. */
    class DisplacementField(
        val cols: Int,
        val rows: Int,
        val originX: Int,
        val originY: Int,
        val spacing: Int,
        val dx: FloatArray,
        val dy: FloatArray,
        val valid: BooleanArray,
    ) {
        /** Deplacement interpole au pixel (x, y). */
        fun sample(x: Float, y: Float, outDx: FloatArray) {
            val gx = ((x - originX) / spacing).coerceIn(0f, (cols - 1).toFloat())
            val gy = ((y - originY) / spacing).coerceIn(0f, (rows - 1).toFloat())
            val i0 = gx.toInt().coerceAtMost(max(0, cols - 2))
            val j0 = gy.toInt().coerceAtMost(max(0, rows - 2))
            val i1 = min(i0 + 1, cols - 1)
            val j1 = min(j0 + 1, rows - 1)
            val fx = gx - i0
            val fy = gy - j0
            val a = j0 * cols + i0
            val b = j0 * cols + i1
            val c = j1 * cols + i0
            val d = j1 * cols + i1
            outDx[0] = (1 - fy) * ((1 - fx) * dx[a] + fx * dx[b]) + fy * ((1 - fx) * dx[c] + fx * dx[d])
            outDx[1] = (1 - fy) * ((1 - fx) * dy[a] + fx * dy[b]) + fy * ((1 - fx) * dy[c] + fx * dy[d])
        }

        val validCount: Int get() = valid.count { it }
    }

    /**
     * Calcule le champ de deplacement local entre [reference] et [moving].
     * Les deux images doivent deja etre grossierement alignees globalement.
     */
    fun computeField(reference: FloatImage, moving: FloatImage, opt: Options = Options()): DisplacementField {
        val refMono = if (reference.channels == 1) reference else reference.meanChannel()
        val movMono = if (moving.channels == 1) moving else moving.meanChannel()
        val half = opt.patchSize / 2
        val w = refMono.width
        val h = refMono.height

        val originX = half
        val originY = half
        val cols = max(2, (w - opt.patchSize) / opt.spacing + 1)
        val rows = max(2, (h - opt.patchSize) / opt.spacing + 1)
        val dx = FloatArray(cols * rows)
        val dy = FloatArray(cols * rows)
        val valid = BooleanArray(cols * rows)

        for (j in 0 until rows) {
            for (i in 0 until cols) {
                val cx = originX + i * opt.spacing
                val cy = originY + j * opt.spacing
                val x0 = (cx - half).coerceIn(0, w - opt.patchSize)
                val y0 = (cy - half).coerceIn(0, h - opt.patchSize)
                val refPatch = refMono.crop(x0, y0, opt.patchSize, opt.patchSize)
                if (patchContrast(refPatch) < opt.minPatchContrast) continue
                val movPatch = movMono.crop(x0, y0, opt.patchSize, opt.patchSize)
                val s = PhaseCorrelation.estimate(refPatch, movPatch, maxShift = opt.maxShift)
                if (s.confidence < opt.minConfidence) continue
                if (abs(s.dx) > opt.maxShift || abs(s.dy) > opt.maxShift) continue
                val k = j * cols + i
                dx[k] = s.dx.toFloat()
                dy[k] = s.dy.toFloat()
                valid[k] = true
            }
        }

        fillHoles(dx, dy, valid, cols, rows)
        if (opt.medianRadius > 0) medianSmooth(dx, dy, cols, rows, opt.medianRadius)
        return DisplacementField(cols, rows, originX, originY, opt.spacing, dx, dy, valid)
    }

    private fun patchContrast(patch: FloatImage): Float {
        val s = Stats.clipped(patch.data, 3f, 3f, 2)
        return s.sigma
    }

    /**
     * Comble les cellules sans mesure par diffusion depuis les voisines
     * valides. Sans cela, une zone de ciel vide imposerait un deplacement
     * nul et deformerait le voisinage.
     */
    private fun fillHoles(dx: FloatArray, dy: FloatArray, valid: BooleanArray, cols: Int, rows: Int) {
        val filled = valid.copyOf()
        repeat(cols + rows) {
            var changed = false
            for (j in 0 until rows) for (i in 0 until cols) {
                val k = j * cols + i
                if (filled[k]) continue
                var sx = 0f; var sy = 0f; var n = 0
                for (dj in -1..1) for (di in -1..1) {
                    val jj = j + dj; val ii = i + di
                    if (ii < 0 || jj < 0 || ii >= cols || jj >= rows) continue
                    val q = jj * cols + ii
                    if (!filled[q]) continue
                    sx += dx[q]; sy += dy[q]; n++
                }
                if (n > 0) { dx[k] = sx / n; dy[k] = sy / n; filled[k] = true; changed = true }
            }
            if (!changed) return
        }
    }

    private fun medianSmooth(dx: FloatArray, dy: FloatArray, cols: Int, rows: Int, r: Int) {
        val ox = dx.copyOf()
        val oy = dy.copyOf()
        val buf = FloatArray((2 * r + 1) * (2 * r + 1))
        for (j in 0 until rows) for (i in 0 until cols) {
            var n = 0
            for (dj in -r..r) for (di in -r..r) {
                val jj = j + dj; val ii = i + di
                if (ii < 0 || jj < 0 || ii >= cols || jj >= rows) continue
                buf[n++] = ox[jj * cols + ii]
            }
            dx[j * cols + i] = Stats.medianInPlace(buf, 0, n)
            n = 0
            for (dj in -r..r) for (di in -r..r) {
                val jj = j + dj; val ii = i + di
                if (ii < 0 || jj < 0 || ii >= cols || jj >= rows) continue
                buf[n++] = oy[jj * cols + ii]
            }
            dy[j * cols + i] = Stats.medianInPlace(buf, 0, n)
        }
    }

    /** Applique le champ de deplacement (echantillonnage inverse bicubique). */
    fun warp(src: FloatImage, field: DisplacementField): FloatImage {
        val out = FloatImage(src.width, src.height, src.channels)
        val tmp = FloatArray(2)
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                field.sample(x.toFloat(), y.toFloat(), tmp)
                val sx = x - tmp[0]
                val sy = y - tmp[1]
                for (c in 0 until src.channels) out[c, x, y] = src.sampleBicubic(c, sx, sy)
            }
        }
        return out
    }

    /** Amplitude RMS du champ : diagnostic de la turbulence sur la sequence. */
    fun rmsAmplitude(field: DisplacementField): Double {
        var s = 0.0
        for (i in field.dx.indices) s += field.dx[i].toDouble() * field.dx[i] + field.dy[i].toDouble() * field.dy[i]
        return sqrt(s / field.dx.size)
    }
}
