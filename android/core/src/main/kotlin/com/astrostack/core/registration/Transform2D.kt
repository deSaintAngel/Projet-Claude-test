package com.astrostack.core.registration

import com.astrostack.core.image.FloatImage
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Degre de liberte du modele geometrique ajuste entre deux poses. */
enum class TransformModel(val minPairs: Int) {
    /** Translation pure : suivi motorise correct, pas de rotation de champ. */
    SHIFT(1),

    /** Translation + rotation + echelle uniforme : monture azimutale (Seestar). */
    SIMILARITY(2),

    /** Ajoute cisaillement et anisotropie : derive differentielle, refraction. */
    AFFINE(3),

    /** Projection complete : mosaiques, champs tres larges. */
    HOMOGRAPHY(4),
}

/**
 * Transformation projective 2D `dst = H . src`, en coordonnees homogenes.
 *
 * Convention retenue dans tout le moteur : la matrice envoie les
 * coordonnees de l'image *courante* vers celles de l'image *de reference*.
 * Le warp utilise donc l'inverse.
 */
class Transform2D(val m: DoubleArray) {

    init { require(m.size == 9) { "Une homographie tient en 9 coefficients" } }

    fun applyX(x: Double, y: Double): Double {
        val wgt = m[6] * x + m[7] * y + m[8]
        return (m[0] * x + m[1] * y + m[2]) / (if (abs(wgt) < 1e-12) 1e-12 else wgt)
    }

    fun applyY(x: Double, y: Double): Double {
        val wgt = m[6] * x + m[7] * y + m[8]
        return (m[3] * x + m[4] * y + m[5]) / (if (abs(wgt) < 1e-12) 1e-12 else wgt)
    }

    fun compose(other: Transform2D): Transform2D {
        val r = DoubleArray(9)
        for (i in 0 until 3) for (j in 0 until 3) {
            var s = 0.0
            for (k in 0 until 3) s += m[i * 3 + k] * other.m[k * 3 + j]
            r[i * 3 + j] = s
        }
        return Transform2D(r)
    }

    fun invert(): Transform2D {
        val a = m
        val c = DoubleArray(9)
        c[0] = a[4] * a[8] - a[5] * a[7]
        c[1] = a[2] * a[7] - a[1] * a[8]
        c[2] = a[1] * a[5] - a[2] * a[4]
        c[3] = a[5] * a[6] - a[3] * a[8]
        c[4] = a[0] * a[8] - a[2] * a[6]
        c[5] = a[2] * a[3] - a[0] * a[5]
        c[6] = a[3] * a[7] - a[4] * a[6]
        c[7] = a[1] * a[6] - a[0] * a[7]
        c[8] = a[0] * a[4] - a[1] * a[3]
        val det = a[0] * c[0] + a[1] * c[3] + a[2] * c[6]
        require(abs(det) > 1e-14) { "Transformation non inversible" }
        val inv = 1.0 / det
        for (i in 0 until 9) c[i] *= inv
        return Transform2D(c)
    }

    /** Deplacement induit au centre de l'image : diagnostic de derive. */
    fun shiftAt(x: Double, y: Double): Pair<Double, Double> = Pair(applyX(x, y) - x, applyY(x, y) - y)

    /** Angle de rotation (rad) et facteur d'echelle extraits de la partie lineaire. */
    fun rotationScale(): Pair<Double, Double> =
        Pair(atan2(m[3], m[0]), hypot(m[0], m[3]))

    val isIdentity: Boolean
        get() = abs(m[0] - 1) < 1e-9 && abs(m[4] - 1) < 1e-9 && abs(m[8] - 1) < 1e-9 &&
            abs(m[1]) < 1e-9 && abs(m[2]) < 1e-9 && abs(m[3]) < 1e-9 &&
            abs(m[5]) < 1e-9 && abs(m[6]) < 1e-12 && abs(m[7]) < 1e-12

    override fun toString(): String {
        val (rot, sc) = rotationScale()
        val (dx, dy) = Pair(m[2], m[5])
        return "Transform(dx=%.2f dy=%.2f rot=%.3f° scale=%.5f)".format(dx, dy, Math.toDegrees(rot), sc)
    }

    companion object {
        fun identity() = Transform2D(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0))

        fun translation(dx: Double, dy: Double) =
            Transform2D(doubleArrayOf(1.0, 0.0, dx, 0.0, 1.0, dy, 0.0, 0.0, 1.0))

        fun similarity(a: Double, b: Double, tx: Double, ty: Double) =
            Transform2D(doubleArrayOf(a, -b, tx, b, a, ty, 0.0, 0.0, 1.0))

        fun affine(a: DoubleArray): Transform2D {
            require(a.size == 6)
            return Transform2D(doubleArrayOf(a[0], a[1], a[2], a[3], a[4], a[5], 0.0, 0.0, 1.0))
        }

        /** Rotation d'angle [theta] (rad) autour de (cx, cy). */
        fun rotationAbout(theta: Double, cx: Double, cy: Double): Transform2D {
            val c = kotlin.math.cos(theta)
            val s = kotlin.math.sin(theta)
            return Transform2D(
                doubleArrayOf(
                    c, -s, cx - c * cx + s * cy,
                    s, c, cy - s * cx - c * cy,
                    0.0, 0.0, 1.0,
                ),
            )
        }
    }
}

/** Interpolateur utilise lors du reechantillonnage. */
enum class Interpolation { NEAREST, BILINEAR, BICUBIC }

object Warp {

    /**
     * Applique [t] (source -> reference) a [src] et rend une image aux
     * dimensions [outW]x[outH] dans le repere de reference.
     *
     * L'interpolation bicubique est le defaut : le bilineaire coute environ
     * 5 a 10 % de FWHM a chaque reechantillonnage, ce qui est visible sur un
     * empilement de plusieurs centaines de poses.
     */
    fun apply(
        src: FloatImage,
        t: Transform2D,
        outW: Int = src.width,
        outH: Int = src.height,
        interpolation: Interpolation = Interpolation.BICUBIC,
        scale: Double = 1.0,
    ): FloatImage {
        val out = FloatImage(outW, outH, src.channels)
        val inv = t.invert()
        for (y in 0 until outH) {
            val yr = y / scale
            for (x in 0 until outW) {
                val xr = x / scale
                val sx = inv.applyX(xr, yr)
                val sy = inv.applyY(xr, yr)
                if (sx < -1 || sy < -1 || sx > src.width || sy > src.height) continue
                for (c in 0 until src.channels) {
                    out[c, x, y] = when (interpolation) {
                        Interpolation.NEAREST -> {
                            val ix = (sx + 0.5).toInt().coerceIn(0, src.width - 1)
                            val iy = (sy + 0.5).toInt().coerceIn(0, src.height - 1)
                            src[c, ix, iy]
                        }
                        Interpolation.BILINEAR -> src.sampleBilinear(c, sx.toFloat(), sy.toFloat())
                        Interpolation.BICUBIC -> src.sampleBicubic(c, sx.toFloat(), sy.toFloat())
                    }
                }
            }
        }
        return out
    }

    /**
     * Carte de couverture : 1 la ou la pose recalee apporte du signal.
     * Sert a normaliser les bords quand le champ derive (rotation de champ
     * d'une monture azimutale : les coins ne sont pas couverts par toutes
     * les poses).
     */
    fun coverage(t: Transform2D, srcW: Int, srcH: Int, outW: Int, outH: Int, scale: Double = 1.0): FloatImage {
        val out = FloatImage(outW, outH, 1)
        val inv = t.invert()
        for (y in 0 until outH) {
            val yr = y / scale
            for (x in 0 until outW) {
                val xr = x / scale
                val sx = inv.applyX(xr, yr)
                val sy = inv.applyY(xr, yr)
                if (sx >= 0 && sy >= 0 && sx <= srcW - 1 && sy <= srcH - 1) out[0, x, y] = 1f
            }
        }
        return out
    }
}
