package com.astrostack.core.process

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import kotlin.math.max
import kotlin.math.min

/**
 * SCNR — Subtractive Chromatic Noise Reduction : suppression de la
 * dominante verte.
 *
 * Pourquoi le vert. Sur une matrice de Bayer il y a deux photosites verts
 * pour un rouge et un bleu : le canal vert est donc le mieux echantillonne
 * et le moins bruite, mais aussi celui qui recoit le plus de flux. Apres
 * etirement, le moindre desequilibre d'etalonnage se traduit par un fond de
 * ciel et des halos verdatres — une couleur qui n'existe pratiquement pas
 * en astronomie (aucun objet du ciel profond n'emet majoritairement dans le
 * vert visible ; les raies OIII apparaissent turquoise, pas vertes).
 *
 * Principe : au lieu de desaturer, on *soustrait* l'exces de vert par
 * rapport a une reference construite sur le rouge et le bleu. La luminance
 * est donc reduite la ou l'exces existait, ce qui evite les halos magenta
 * d'une simple desaturation.
 *
 * Les quatre methodes de protection sont celles de PixInsight.
 */
object Scnr {

    enum class Protection {
        /** `min(G, (R+B)/2)` : le choix par defaut, quasi toujours correct. */
        AVERAGE_NEUTRAL,

        /** `min(G, max(R,B))` : plus doux, conserve davantage de vert. */
        MAXIMUM_NEUTRAL,

        /** Masque additif : protege les zones deja peu vertes. */
        ADDITIVE_MASK,

        /** Masque multiplicatif : le plus conservateur. */
        MAXIMUM_MASK,
    }

    data class Options(
        val protection: Protection = Protection.AVERAGE_NEUTRAL,
        /** Force, 0 a 1. Utilisee par les methodes a masque. */
        val amount: Float = 1.0f,
        /** Conserve la luminance d'origine : evite l'assombrissement global. */
        val preserveLightness: Boolean = true,
        /** Canal a neutraliser. 1 = vert (le cas courant), 2 = bleu, 0 = rouge. */
        val channel: Int = 1,
    )

    fun apply(img: FloatImage, opt: Options = Options()): FloatImage {
        if (img.channels != 3) return img.copy()
        val out = img.copy()
        val n = img.pixelsPerChannel
        val target = opt.channel.coerceIn(0, 2)
        val a = (target + 1) % 3
        val b = (target + 2) % 3
        val to = img.offset(target)
        val ao = img.offset(a)
        val bo = img.offset(b)

        for (i in 0 until n) {
            val g = img.data[to + i]
            val r = img.data[ao + i]
            val bl = img.data[bo + i]
            val newG = when (opt.protection) {
                Protection.AVERAGE_NEUTRAL -> min(g, 0.5f * (r + bl))
                Protection.MAXIMUM_NEUTRAL -> min(g, max(r, bl))
                Protection.ADDITIVE_MASK -> {
                    val m = min(1f, r + bl)
                    g * (1f - opt.amount) * (1f - m) + m * g
                }
                Protection.MAXIMUM_MASK -> {
                    val m = min(1f, max(r, bl))
                    g * (1f - opt.amount) * (1f - m) + m * g
                }
            }
            val applied = g + opt.amount * (newG - g)
            out.data[to + i] = applied

            if (opt.preserveLightness && applied < g) {
                // On redistribue la luminance perdue sur les deux autres
                // canaux, proportionnellement a leur valeur : la couleur
                // change, la clarte ne bouge pas.
                val lost = (g - applied) * luminanceWeight(target)
                val sum = r + bl
                if (sum > 1e-6f) {
                    out.data[ao + i] = r + lost * (r / sum) / luminanceWeight(a)
                    out.data[bo + i] = bl + lost * (bl / sum) / luminanceWeight(b)
                }
            }
        }
        return out
    }

    private fun luminanceWeight(c: Int): Float = when (c) {
        0 -> 0.2126f
        1 -> 0.7152f
        else -> 0.0722f
    }

    /**
     * Mesure de la dominante d'un canal sur le fond de ciel, en pourcentage.
     * Permet d'afficher a l'utilisateur si le SCNR est necessaire, et de
     * verifier l'effet obtenu.
     */
    fun colorCast(img: FloatImage, channel: Int = 1): Double {
        if (img.channels != 3) return 0.0
        val levels = DoubleArray(3) {
            Stats.clipped(Stats.sampleChannel(img, it)).median.toDouble()
        }
        val others = (levels.sum() - levels[channel]) / 2.0
        if (others <= 1e-9) return 0.0
        return 100.0 * (levels[channel] - others) / others
    }

    /**
     * Neutralisation du fond de ciel : ramene les trois canaux au meme
     * niveau median. A appliquer *avant* le SCNR ; l'ordre inverse fait
     * travailler le SCNR sur une dominante qui n'etait qu'un decalage
     * d'offset.
     */
    fun neutralizeBackground(img: FloatImage, targetLevel: Float = Float.NaN): FloatImage {
        if (img.channels != 3) return img.copy()
        val out = img.copy()
        val levels = FloatArray(3) { Stats.clipped(Stats.sampleChannel(img, it)).median }
        val target = if (targetLevel.isNaN()) levels.min() else targetLevel
        for (c in 0 until 3) {
            val o = img.offset(c)
            val d = levels[c] - target
            for (i in 0 until img.pixelsPerChannel) out.data[o + i] = img.data[o + i] - d
        }
        return out
    }
}
