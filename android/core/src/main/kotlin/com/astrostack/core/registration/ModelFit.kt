package com.astrostack.core.registration

import kotlin.math.abs
import kotlin.math.sqrt

/** Paire de points appariee entre l'image courante et la reference. */
data class PointPair(val sx: Double, val sy: Double, val dx: Double, val dy: Double)

/**
 * Ajustement au sens des moindres carres des differents modeles
 * geometriques, plus les utilitaires d'algebre lineaire necessaires.
 *
 * Pas de dependance a une bibliotheque matricielle : les systemes sont au
 * plus 8x8, une elimination de Gauss avec pivot partiel suffit largement et
 * evite d'embarquer une dependance native dans l'APK.
 */
object ModelFit {

    fun fit(pairs: List<PointPair>, model: TransformModel): Transform2D? {
        if (pairs.size < model.minPairs) return null
        return when (model) {
            TransformModel.SHIFT -> fitShift(pairs)
            TransformModel.SIMILARITY -> fitSimilarity(pairs)
            TransformModel.AFFINE -> fitAffine(pairs)
            TransformModel.HOMOGRAPHY -> fitHomography(pairs)
        }
    }

    private fun fitShift(p: List<PointPair>): Transform2D {
        var dx = 0.0
        var dy = 0.0
        for (q in p) { dx += q.dx - q.sx; dy += q.dy - q.sy }
        return Transform2D.translation(dx / p.size, dy / p.size)
    }

    /**
     * Similitude directe : `dst = s.R.src + t`, resolue en forme fermee.
     * C'est le modele adapte a une monture azimutale, ou la rotation de
     * champ domine et ou aucune anisotropie n'est attendue.
     */
    private fun fitSimilarity(p: List<PointPair>): Transform2D? {
        val n = p.size
        var msx = 0.0; var msy = 0.0; var mdx = 0.0; var mdy = 0.0
        for (q in p) { msx += q.sx; msy += q.sy; mdx += q.dx; mdy += q.dy }
        msx /= n; msy /= n; mdx /= n; mdy /= n
        var sxx = 0.0
        var num1 = 0.0; var num2 = 0.0
        for (q in p) {
            val ax = q.sx - msx; val ay = q.sy - msy
            val bx = q.dx - mdx; val by = q.dy - mdy
            sxx += ax * ax + ay * ay
            num1 += ax * bx + ay * by
            num2 += ax * by - ay * bx
        }
        if (sxx < 1e-12) return null
        val a = num1 / sxx
        val b = num2 / sxx
        val tx = mdx - (a * msx - b * msy)
        val ty = mdy - (b * msx + a * msy)
        return Transform2D.similarity(a, b, tx, ty)
    }

    private fun fitAffine(p: List<PointPair>): Transform2D? {
        // Deux systemes 3x3 independants (une composante chacun).
        val ata = Array(3) { DoubleArray(3) }
        val atbx = DoubleArray(3)
        val atby = DoubleArray(3)
        for (q in p) {
            val r = doubleArrayOf(q.sx, q.sy, 1.0)
            for (i in 0 until 3) {
                for (j in 0 until 3) ata[i][j] += r[i] * r[j]
                atbx[i] += r[i] * q.dx
                atby[i] += r[i] * q.dy
            }
        }
        val cx = solve(copyOf(ata), atbx.copyOf()) ?: return null
        val cy = solve(copyOf(ata), atby.copyOf()) ?: return null
        return Transform2D.affine(doubleArrayOf(cx[0], cx[1], cx[2], cy[0], cy[1], cy[2]))
    }

    /**
     * Homographie par DLT avec normalisation isotrope de Hartley, en fixant
     * h33 = 1. Suffisant tant que la transformation n'envoie pas de point a
     * l'infini, ce qui n'arrive jamais entre deux poses du meme champ.
     */
    private fun fitHomography(p: List<PointPair>): Transform2D? {
        val (ns, ts) = normalize(p, true)
        val (nd, td) = normalize(p, false)
        val n = p.size
        val ata = Array(8) { DoubleArray(8) }
        val atb = DoubleArray(8)
        for (k in 0 until n) {
            val x = ns[2 * k]; val y = ns[2 * k + 1]
            val u = nd[2 * k]; val v = nd[2 * k + 1]
            val r1 = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y)
            val r2 = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y)
            for (i in 0 until 8) {
                for (j in 0 until 8) ata[i][j] += r1[i] * r1[j] + r2[i] * r2[j]
                atb[i] += r1[i] * u + r2[i] * v
            }
        }
        val h = solve(ata, atb) ?: return null
        val hn = Transform2D(doubleArrayOf(h[0], h[1], h[2], h[3], h[4], h[5], h[6], h[7], 1.0))
        // Denormalisation : H = Td^-1 . Hn . Ts
        return td.invert().compose(hn).compose(ts)
    }

    private fun normalize(p: List<PointPair>, source: Boolean): Pair<DoubleArray, Transform2D> {
        val n = p.size
        var mx = 0.0; var my = 0.0
        for (q in p) { mx += if (source) q.sx else q.dx; my += if (source) q.sy else q.dy }
        mx /= n; my /= n
        var d = 0.0
        for (q in p) {
            val x = (if (source) q.sx else q.dx) - mx
            val y = (if (source) q.sy else q.dy) - my
            d += sqrt(x * x + y * y)
        }
        d /= n
        val s = if (d > 1e-9) sqrt(2.0) / d else 1.0
        val out = DoubleArray(2 * n)
        for (k in 0 until n) {
            val q = p[k]
            out[2 * k] = ((if (source) q.sx else q.dx) - mx) * s
            out[2 * k + 1] = ((if (source) q.sy else q.dy) - my) * s
        }
        val t = Transform2D(doubleArrayOf(s, 0.0, -s * mx, 0.0, s, -s * my, 0.0, 0.0, 1.0))
        return Pair(out, t)
    }

    private fun copyOf(a: Array<DoubleArray>) = Array(a.size) { a[it].copyOf() }

    /** Elimination de Gauss avec pivot partiel. Renvoie null si singulier. */
    fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val n = b.size
        for (col in 0 until n) {
            var piv = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
            if (abs(a[piv][col]) < 1e-14) return null
            if (piv != col) {
                val t = a[piv]; a[piv] = a[col]; a[col] = t
                val tb = b[piv]; b[piv] = b[col]; b[col] = tb
            }
            val d = a[col][col]
            for (r in col + 1 until n) {
                val f = a[r][col] / d
                if (f == 0.0) continue
                for (c in col until n) a[r][c] -= f * a[col][c]
                b[r] -= f * b[col]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = b[r]
            for (c in r + 1 until n) s -= a[r][c] * x[c]
            x[r] = s / a[r][r]
        }
        return x
    }

    /** Erreur quadratique moyenne de reprojection, en pixels. */
    fun rmsError(pairs: List<PointPair>, t: Transform2D): Double {
        if (pairs.isEmpty()) return Double.NaN
        var s = 0.0
        for (p in pairs) {
            val ex = t.applyX(p.sx, p.sy) - p.dx
            val ey = t.applyY(p.sx, p.sy) - p.dy
            s += ex * ex + ey * ey
        }
        return sqrt(s / pairs.size)
    }
}
