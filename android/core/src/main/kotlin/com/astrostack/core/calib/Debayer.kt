package com.astrostack.core.calib

import com.astrostack.core.image.BayerPattern
import com.astrostack.core.image.FloatImage

/**
 * Dematricage CFA.
 *
 * Trois algorithmes, choisis pour couvrir les cas reels de l'astro mobile :
 *
 * - [Method.SUPER_PIXEL] : un pixel RGB par quadruplet Bayer. Divise la
 *   resolution par deux mais n'invente aucune couleur : c'est le choix
 *   correct quand l'image est sur-echantillonnee et que l'on cherche un
 *   maximum de fidelite colorimetrique.
 * - [Method.BILINEAR] : rapide, mais genere du zipper sur les etoiles.
 * - [Method.MALVAR] : Malvar-He-Cutler (interpolation lineaire a correction
 *   de gradient, 5x5). Nettement superieur au bilineaire pour un cout
 *   comparable ; c'est le defaut.
 *
 * Pour le ciel profond, l'alternative superieure reste le Bayer drizzle
 * (voir `stack/Drizzle.kt`), qui evite tout dematricage avant empilement.
 */
object Debayer {

    enum class Method { SUPER_PIXEL, BILINEAR, MALVAR }

    /**
     * Renvoie l'index de couleur (0=R,1=G,2=B) du pixel (x,y) pour le motif
     * donne, en tenant compte d'un decalage d'origine (XBAYROFF/YBAYROFF).
     */
    fun colorAt(pattern: BayerPattern, x: Int, y: Int, offX: Int = 0, offY: Int = 0): Int {
        val px = (x + offX) and 1
        val py = (y + offY) and 1
        return when (pattern) {
            BayerPattern.RGGB -> if (py == 0) (if (px == 0) 0 else 1) else (if (px == 0) 1 else 2)
            BayerPattern.BGGR -> if (py == 0) (if (px == 0) 2 else 1) else (if (px == 0) 1 else 0)
            BayerPattern.GRBG -> if (py == 0) (if (px == 0) 1 else 0) else (if (px == 0) 2 else 1)
            BayerPattern.GBRG -> if (py == 0) (if (px == 0) 1 else 2) else (if (px == 0) 0 else 1)
            BayerPattern.NONE -> 1
        }
    }

    fun debayer(
        cfa: FloatImage,
        pattern: BayerPattern,
        method: Method = Method.MALVAR,
        offX: Int = 0,
        offY: Int = 0,
    ): FloatImage {
        require(cfa.channels == 1) { "Le dematricage attend une image monocanal" }
        if (pattern == BayerPattern.NONE) return cfa.copy()
        return when (method) {
            Method.SUPER_PIXEL -> superPixel(cfa, pattern, offX, offY)
            Method.BILINEAR -> bilinear(cfa, pattern, offX, offY)
            Method.MALVAR -> malvar(cfa, pattern, offX, offY)
        }
    }

    private fun superPixel(cfa: FloatImage, p: BayerPattern, offX: Int, offY: Int): FloatImage {
        val w = cfa.width / 2
        val h = cfa.height / 2
        val out = FloatImage(w, h, 3)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var r = 0f; var g = 0f; var b = 0f; var gn = 0
                for (dy in 0..1) for (dx in 0..1) {
                    val v = cfa[0, 2 * x + dx, 2 * y + dy]
                    when (colorAt(p, 2 * x + dx, 2 * y + dy, offX, offY)) {
                        0 -> r = v
                        1 -> { g += v; gn++ }
                        else -> b = v
                    }
                }
                out[0, x, y] = r
                out[1, x, y] = if (gn > 0) g / gn else 0f
                out[2, x, y] = b
            }
        }
        return out
    }

    private fun bilinear(cfa: FloatImage, p: BayerPattern, offX: Int, offY: Int): FloatImage {
        val w = cfa.width
        val h = cfa.height
        val out = FloatImage(w, h, 3)
        fun at(x: Int, y: Int) = cfa[0, x.coerceIn(0, w - 1), y.coerceIn(0, h - 1)]
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = colorAt(p, x, y, offX, offY)
                val v = at(x, y)
                val cross = 0.25f * (at(x - 1, y) + at(x + 1, y) + at(x, y - 1) + at(x, y + 1))
                val diag = 0.25f * (at(x - 1, y - 1) + at(x + 1, y - 1) + at(x - 1, y + 1) + at(x + 1, y + 1))
                when (c) {
                    1 -> {
                        // Sur un pixel vert, R et B sont sur des axes opposes
                        // selon la parite de la ligne.
                        val rowIsRed = colorAt(p, x + 1, y, offX, offY) == 0
                        val hAvg = 0.5f * (at(x - 1, y) + at(x + 1, y))
                        val vAvg = 0.5f * (at(x, y - 1) + at(x, y + 1))
                        out[0, x, y] = if (rowIsRed) hAvg else vAvg
                        out[1, x, y] = v
                        out[2, x, y] = if (rowIsRed) vAvg else hAvg
                    }
                    0 -> { out[0, x, y] = v; out[1, x, y] = cross; out[2, x, y] = diag }
                    else -> { out[2, x, y] = v; out[1, x, y] = cross; out[0, x, y] = diag }
                }
            }
        }
        return out
    }

    /**
     * Malvar-He-Cutler (ICASSP 2004) : interpolation bilineaire corrigee par
     * le laplacien du canal connu. Les coefficients sont ceux de l'article,
     * exprimes en 1/8.
     */
    private fun malvar(cfa: FloatImage, p: BayerPattern, offX: Int, offY: Int): FloatImage {
        val w = cfa.width
        val h = cfa.height
        val out = FloatImage(w, h, 3)
        fun at(x: Int, y: Int) = cfa[0, x.coerceIn(0, w - 1), y.coerceIn(0, h - 1)]

        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = colorAt(p, x, y, offX, offY)
                val v = at(x, y)
                val n1 = at(x, y - 1); val s1 = at(x, y + 1)
                val w1 = at(x - 1, y); val e1 = at(x + 1, y)
                val n2 = at(x, y - 2); val s2 = at(x, y + 2)
                val w2 = at(x - 2, y); val e2 = at(x + 2, y)
                val nw = at(x - 1, y - 1); val ne = at(x + 1, y - 1)
                val sw = at(x - 1, y + 1); val se = at(x + 1, y + 1)

                val lapCross = 4f * v - n2 - s2 - w2 - e2       // laplacien 5 points
                val sumCross = n1 + s1 + w1 + e1
                val sumDiag = nw + ne + sw + se

                when (c) {
                    1 -> {
                        val rowIsRed = colorAt(p, x + 1, y, offX, offY) == 0
                        // Noyaux Malvar « couleur sur pixel vert » : 5/8 au
                        // centre, 4/8 sur l'axe portant la couleur, -1/8 a
                        // deux pixels sur cet axe, +1/2 sur l'axe transverse
                        // et -1/8 sur les diagonales.
                        val alongH = (5f * v + 4f * (w1 + e1) - (w2 + e2) + 0.5f * (n2 + s2) - sumDiag) / 8f
                        val alongV = (5f * v + 4f * (n1 + s1) - (n2 + s2) + 0.5f * (w2 + e2) - sumDiag) / 8f
                        out[1, x, y] = v
                        out[0, x, y] = if (rowIsRed) alongH else alongV
                        out[2, x, y] = if (rowIsRed) alongV else alongH
                    }
                    0, 2 -> {
                        val g = (2f * sumCross + lapCross) / 8f
                        val other = (6f * v + 2f * sumDiag - 1.5f * (n2 + s2 + w2 + e2)) / 8f
                        if (c == 0) {
                            out[0, x, y] = v; out[1, x, y] = g; out[2, x, y] = other
                        } else {
                            out[2, x, y] = v; out[1, x, y] = g; out[0, x, y] = other
                        }
                    }
                }
            }
        }
        for (i in out.data.indices) if (out.data[i] < 0f) out.data[i] = 0f
        return out
    }

    /**
     * Separe une image CFA en 4 sous-images (R, G1, G2, B) a demi-resolution.
     * Utilise par la calibration et le drizzle Bayer.
     */
    fun splitCfa(cfa: FloatImage): Array<FloatImage> {
        val w = cfa.width / 2
        val h = cfa.height / 2
        return Array(4) { k ->
            val dx = k and 1
            val dy = k shr 1
            val out = FloatImage(w, h, 1)
            for (y in 0 until h) for (x in 0 until w) out[0, x, y] = cfa[0, 2 * x + dx, 2 * y + dy]
            out
        }
    }
}
