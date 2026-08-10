package com.astrostack.core.stack

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats

/**
 * Normalisation inter-poses avant integration.
 *
 * Sans elle, le rejet statistique devient contre-productif : une pose prise
 * plus tard dans la nuit, avec un fond de ciel plus clair (lune levante,
 * pollution lumineuse, crepuscule), verrait la totalite de ses pixels
 * classee comme aberrante. On ramene donc chaque pose sur la meme
 * localisation (fond de ciel) et la meme dispersion (bruit) que la
 * reference avant toute comparaison.
 *
 * Modele : `v' = (v - b_i) * (s_ref / s_i) + b_ref`
 * ou `b` est la mediane robuste du fond et `s` sa dispersion (MAD mise a
 * l'echelle). C'est la normalisation « additive + multiplicative » de
 * PixInsight et de Siril.
 */
object Normalization {

    enum class Mode {
        /** Aucune correction : uniquement si les poses sont deja homogenes. */
        NONE,

        /** Recentrage du fond seul. Suffisant si la transparence est stable. */
        ADDITIVE,

        /** Fond + dispersion. Le defaut, et le seul choix correct avec rejet. */
        ADDITIVE_MULTIPLICATIVE,

        /** Multiplicatif seul : adapte aux flats et aux images en division. */
        MULTIPLICATIVE,
    }

    data class Coefficients(val offset: FloatArray, val gain: FloatArray, val target: FloatArray) {
        override fun equals(other: Any?): Boolean =
            other is Coefficients && offset.contentEquals(other.offset) &&
                gain.contentEquals(other.gain) && target.contentEquals(other.target)

        override fun hashCode(): Int =
            offset.contentHashCode() * 31 + gain.contentHashCode() * 31 + target.contentHashCode()
    }

    /** Statistiques de reference (fond et dispersion par canal). */
    fun reference(img: FloatImage): Pair<FloatArray, FloatArray> {
        val bg = FloatArray(img.channels)
        val sigma = FloatArray(img.channels)
        for (c in 0 until img.channels) {
            val s = Stats.clipped(Stats.sampleChannel(img, c))
            bg[c] = s.median
            sigma[c] = if (s.sigma > 1e-9f) s.sigma else 1f
        }
        return Pair(bg, sigma)
    }

    fun compute(
        img: FloatImage,
        refBg: FloatArray,
        refSigma: FloatArray,
        mode: Mode = Mode.ADDITIVE_MULTIPLICATIVE,
    ): Coefficients {
        val n = img.channels
        val offset = FloatArray(n)
        val gain = FloatArray(n) { 1f }
        val target = FloatArray(n)
        if (mode == Mode.NONE) return Coefficients(offset, gain, target)
        for (c in 0 until n) {
            val s = Stats.clipped(Stats.sampleChannel(img, c))
            val sig = if (s.sigma > 1e-9f) s.sigma else 1f
            when (mode) {
                Mode.ADDITIVE -> { offset[c] = s.median; gain[c] = 1f; target[c] = refBg[c] }
                Mode.ADDITIVE_MULTIPLICATIVE -> {
                    offset[c] = s.median
                    gain[c] = (refSigma[c] / sig).coerceIn(0.2f, 5f)
                    target[c] = refBg[c]
                }
                Mode.MULTIPLICATIVE -> {
                    offset[c] = 0f
                    gain[c] = if (s.median > 1e-9f) (refBg[c] / s.median).coerceIn(0.2f, 5f) else 1f
                    target[c] = 0f
                }
                Mode.NONE -> {}
            }
        }
        return Coefficients(offset, gain, target)
    }

    /** Applique les coefficients a une pose complete (previsualisation). */
    fun apply(img: FloatImage, c: Coefficients): FloatImage {
        val out = img.copy()
        for (ch in 0 until img.channels) {
            val o = img.offset(ch)
            val off = c.offset[ch]
            val g = c.gain[ch]
            val t = c.target[ch]
            for (i in 0 until img.pixelsPerChannel) out.data[o + i] = (img.data[o + i] - off) * g + t
        }
        return out
    }
}
