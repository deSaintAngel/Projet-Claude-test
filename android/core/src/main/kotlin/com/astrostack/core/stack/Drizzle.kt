package com.astrostack.core.stack

import com.astrostack.core.calib.Debayer
import com.astrostack.core.image.BayerPattern
import com.astrostack.core.image.FloatImage
import com.astrostack.core.registration.Transform2D
import kotlin.math.max
import kotlin.math.min

/**
 * Drizzle (variable-pixel linear reconstruction), d'apres Fruchter & Hook
 * (2002), developpe a l'origine pour les champs profonds de Hubble.
 *
 * Principe : au lieu d'interpoler, chaque pixel d'entree est traite comme
 * une « goutte » (drop) de taille reduite (`pixfrac`) projetee sur une
 * grille de sortie plus fine ; le flux est reparti au prorata des surfaces
 * de recouvrement. On evite ainsi le lissage de l'interpolation et l'on
 * recupere de la resolution *a condition* que la sequence soit sous-
 * echantillonnee et que les poses soient decalees aleatoirement (dithering).
 *
 * Cas d'usage direct ici : le Seestar S30/S50 est notablement sous-
 * echantillonne (2,9 µm a 150/250 mm de focale, soit ~4,0"/px pour le S30 et
 * ~2,4"/px pour le S50), et la rotation de champ d'une monture azimutale
 * fournit gratuitement le dithering. Un drizzle x2 y apporte un gain reel.
 *
 * Le mode [drizzleBayer] applique la meme logique *avant* dematricage :
 * chaque photosite ne contribue qu'a son propre canal, ce qui evite
 * l'invention de couleur propre a toute interpolation CFA.
 */
object Drizzle {

    data class Options(
        /** Facteur d'agrandissement de la grille de sortie. */
        val scale: Double = 2.0,
        /** Taille de la goutte, fraction du pixel d'entree. 0.5 a 0.8 en pratique. */
        val pixfrac: Double = 0.7,
    )

    /**
     * Accumulateur : le drizzle s'alimente pose par pose, sans jamais
     * conserver la sequence en memoire.
     */
    class Accumulator(val width: Int, val height: Int, val channels: Int) {
        val numerator = FloatArray(width * height * channels)
        val denominator = FloatArray(width * height * channels)

        fun result(): Pair<FloatImage, FloatImage> {
            val img = FloatImage(width, height, channels)
            val weight = FloatImage(width, height, channels)
            for (i in numerator.indices) {
                val d = denominator[i]
                img.data[i] = if (d > 1e-8f) numerator[i] / d else 0f
                weight.data[i] = d
            }
            return Pair(img, weight)
        }

        /** Couverture minimale : sert a rogner les bords non exposes. */
        fun coverage(): FloatImage {
            val w = FloatImage(width, height, 1)
            for (i in 0 until width * height) {
                var mn = Float.MAX_VALUE
                for (c in 0 until channels) mn = min(mn, denominator[c * width * height + i])
                w.data[i] = if (mn == Float.MAX_VALUE) 0f else mn
            }
            return w
        }
    }

    fun newAccumulator(srcWidth: Int, srcHeight: Int, channels: Int, opt: Options) =
        Accumulator((srcWidth * opt.scale).toInt(), (srcHeight * opt.scale).toInt(), channels)

    /**
     * Ajoute une pose a l'accumulateur.
     *
     * @param transform transformation pose -> reference, en coordonnees
     *   d'entree (le passage a la grille de sortie applique ensuite l'echelle).
     * @param frameWeight poids global de la pose (bruit, qualite).
     */
    fun add(
        acc: Accumulator,
        src: FloatImage,
        transform: Transform2D,
        opt: Options = Options(),
        frameWeight: Float = 1f,
    ) {
        val s = opt.scale
        val drop = (opt.pixfrac * s).coerceAtLeast(1e-3)
        val half = drop / 2.0
        // Surface de la goutte dans la grille de sortie : normalise le flux.
        val dropArea = (drop * drop).toFloat()

        for (c in 0 until src.channels) {
            val o = src.offset(c)
            val ao = c * acc.width * acc.height
            for (y in 0 until src.height) {
                for (x in 0 until src.width) {
                    val v = src.data[o + y * src.width + x]
                    if (v == 0f) continue
                    val cx = transform.applyX(x.toDouble(), y.toDouble()) * s
                    val cy = transform.applyY(x.toDouble(), y.toDouble()) * s
                    splat(acc, ao, cx, cy, half, v, frameWeight, dropArea)
                }
            }
        }
    }

    private fun splat(
        acc: Accumulator, channelOffset: Int,
        cx: Double, cy: Double, half: Double,
        value: Float, weight: Float, dropArea: Float,
    ) {
        val x0 = max(0, kotlin.math.floor(cx - half).toInt())
        val x1 = min(acc.width - 1, kotlin.math.ceil(cx + half).toInt())
        val y0 = max(0, kotlin.math.floor(cy - half).toInt())
        val y1 = min(acc.height - 1, kotlin.math.ceil(cy + half).toInt())
        if (x1 < x0 || y1 < y0) return
        for (py in y0..y1) {
            val oy = overlap(cy - half, cy + half, py.toDouble(), py + 1.0)
            if (oy <= 0.0) continue
            for (px in x0..x1) {
                val ox = overlap(cx - half, cx + half, px.toDouble(), px + 1.0)
                if (ox <= 0.0) continue
                val area = (ox * oy).toFloat() / dropArea
                val wgt = area * weight
                val i = channelOffset + py * acc.width + px
                acc.numerator[i] += value * wgt
                acc.denominator[i] += wgt
            }
        }
    }

    private fun overlap(a0: Double, a1: Double, b0: Double, b1: Double): Double {
        val lo = max(a0, b0)
        val hi = min(a1, b1)
        return if (hi > lo) hi - lo else 0.0
    }

    /**
     * Drizzle Bayer : la pose est fournie *non dematricee*, chaque photosite
     * n'alimentant que son canal.
     *
     * Le gain est double : pas d'interpolation chromatique, et un volume de
     * donnees intermediaires divise par trois.
     */
    fun addBayer(
        acc: Accumulator,
        cfa: FloatImage,
        pattern: BayerPattern,
        transform: Transform2D,
        opt: Options = Options(),
        frameWeight: Float = 1f,
        offX: Int = 0,
        offY: Int = 0,
    ) {
        require(cfa.channels == 1) { "Le drizzle Bayer attend une image CFA monocanal" }
        require(acc.channels == 3) { "L'accumulateur doit avoir trois canaux" }
        val s = opt.scale
        val drop = (opt.pixfrac * s).coerceAtLeast(1e-3)
        val half = drop / 2.0
        val dropArea = (drop * drop).toFloat()
        val plane = acc.width * acc.height

        for (y in 0 until cfa.height) {
            for (x in 0 until cfa.width) {
                val v = cfa.data[y * cfa.width + x]
                if (v == 0f) continue
                val c = Debayer.colorAt(pattern, x, y, offX, offY)
                val cx = transform.applyX(x.toDouble(), y.toDouble()) * s
                val cy = transform.applyY(x.toDouble(), y.toDouble()) * s
                splat(acc, c * plane, cx, cy, half, v, frameWeight, dropArea)
            }
        }
    }

    /**
     * Verifie que la sequence justifie un drizzle : il faut du dithering.
     * Sans decalages sous-pixel varies, le drizzle n'apporte rien et
     * introduit meme un motif fixe.
     *
     * @return ecart-type des parties fractionnaires des decalages, en pixel.
     *   Au-dela de ~0,2 le drizzle est pertinent.
     */
    fun ditherQuality(transforms: List<Transform2D>, refX: Double, refY: Double): Double {
        if (transforms.size < 4) return 0.0
        val fx = DoubleArray(transforms.size)
        val fy = DoubleArray(transforms.size)
        for (i in transforms.indices) {
            val x = transforms[i].applyX(refX, refY)
            val y = transforms[i].applyY(refX, refY)
            fx[i] = x - kotlin.math.floor(x)
            fy[i] = y - kotlin.math.floor(y)
        }
        return 0.5 * (stdDev(fx) + stdDev(fy))
    }

    private fun stdDev(v: DoubleArray): Double {
        var m = 0.0
        for (x in v) m += x
        m /= v.size
        var s = 0.0
        for (x in v) { val d = x - m; s += d * d }
        return kotlin.math.sqrt(s / v.size)
    }
}
