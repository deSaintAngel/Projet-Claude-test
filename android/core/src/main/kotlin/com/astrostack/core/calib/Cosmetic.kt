package com.astrostack.core.calib

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import kotlin.math.abs

/**
 * Corrections cosmetiques appliquees image par image, avant recalage.
 *
 * Ordre important : ces defauts sont fixes dans le repere du capteur. Les
 * corriger apres recalage les etalerait sur plusieurs pixels et les rendrait
 * indetectables par le rejet statistique de l'empilement.
 */
object Cosmetic {

    /**
     * Pixels chauds/froids : ecart au median 3x3 superieur a k.sigma.
     *
     * Sur un capteur CMOS non refroidi (Seestar, telephone), les pixels
     * chauds sont la premiere source d'artefacts en forme de trainees apres
     * recalage sur les etoiles.
     */
    fun removeHotPixels(
        img: FloatImage,
        sigmaHot: Float = 3f,
        sigmaCold: Float = 3f,
        cfa: Boolean = false,
    ): FloatImage {
        val out = img.copy()
        val w = img.width
        val h = img.height
        val step = if (cfa) 2 else 1
        val neigh = FloatArray(8)
        for (c in 0 until img.channels) {
            val o = img.offset(c)
            val noise = Stats.noiseEstimate(img, c).coerceAtLeast(1e-6f)
            for (y in step until h - step) {
                for (x in step until w - step) {
                    var n = 0
                    for (dy in -1..1) for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        neigh[n++] = img.data[o + (y + dy * step) * w + (x + dx * step)]
                    }
                    val med = Stats.medianInPlace(neigh, 0, n)
                    val v = img.data[o + y * w + x]
                    val d = v - med
                    if (d > sigmaHot * noise * 3f || -d > sigmaCold * noise * 3f) {
                        out.data[o + y * w + x] = med
                    }
                }
            }
        }
        return out
    }

    /**
     * Suppression du banding (lignes/colonnes de lecture).
     *
     * Chaque ligne se voit retirer l'ecart entre sa mediane robuste et la
     * mediane globale ; la protection [protectHighlights] evite de creuser
     * une ligne traversant un objet brillant (limbe lunaire, coeur de M42).
     */
    fun removeBanding(
        img: FloatImage,
        horizontal: Boolean = true,
        amount: Float = 1f,
        protectHighlights: Boolean = true,
    ): FloatImage {
        val out = img.copy()
        val w = img.width
        val h = img.height
        for (c in 0 until img.channels) {
            val o = img.offset(c)
            val global = Stats.clipped(Stats.sampleChannel(img, c))
            val threshold = if (protectHighlights) global.median + 4f * global.sigma else Float.MAX_VALUE
            if (horizontal) {
                val buf = FloatArray(w)
                for (y in 0 until h) {
                    var n = 0
                    for (x in 0 until w) {
                        val v = img.data[o + y * w + x]
                        if (v < threshold) buf[n++] = v
                    }
                    if (n < w / 4) continue
                    val med = Stats.medianInPlace(buf, 0, n)
                    val delta = amount * (med - global.median)
                    for (x in 0 until w) out.data[o + y * w + x] -= delta
                }
            } else {
                val buf = FloatArray(h)
                for (x in 0 until w) {
                    var n = 0
                    for (y in 0 until h) {
                        val v = img.data[o + y * w + x]
                        if (v < threshold) buf[n++] = v
                    }
                    if (n < h / 4) continue
                    val med = Stats.medianInPlace(buf, 0, n)
                    val delta = amount * (med - global.median)
                    for (y in 0 until h) out.data[o + y * w + x] -= delta
                }
            }
        }
        return out
    }

    /**
     * Carte de defauts deduite d'un master dark : pixels dont la valeur
     * s'ecarte de plus de k.sigma du fond du dark. Reutilisable sur toute la
     * session, plus fiable qu'une detection image par image.
     */
    fun defectMapFromDark(dark: FloatImage, k: Float = 5f): BooleanArray {
        val map = BooleanArray(dark.data.size)
        for (c in 0 until dark.channels) {
            val s = Stats.clipped(Stats.sampleChannel(dark, c))
            val o = dark.offset(c)
            val hi = s.median + k * s.sigma
            val lo = s.median - k * s.sigma
            for (i in 0 until dark.pixelsPerChannel) {
                val v = dark.data[o + i]
                if (v > hi || v < lo) map[o + i] = true
            }
        }
        return map
    }

    /** Remplace les pixels marques par la mediane de leurs voisins valides. */
    fun applyDefectMap(img: FloatImage, map: BooleanArray): FloatImage {
        val out = img.copy()
        val w = img.width
        val h = img.height
        val neigh = FloatArray(8)
        for (c in 0 until img.channels) {
            val o = img.offset(c)
            for (y in 0 until h) for (x in 0 until w) {
                val i = o + y * w + x
                if (!map[i]) continue
                var n = 0
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                    val j = o + yy * w + xx
                    if (!map[j]) neigh[n++] = img.data[j]
                }
                if (n > 0) out.data[i] = Stats.medianInPlace(neigh, 0, n)
            }
        }
        return out
    }

    /** Nombre de pixels s'ecartant de plus de k.sigma : indicateur qualite. */
    fun defectCount(img: FloatImage, k: Float = 6f): Int {
        var count = 0
        for (c in 0 until img.channels) {
            val s = Stats.clipped(Stats.sampleChannel(img, c))
            val o = img.offset(c)
            for (i in 0 until img.pixelsPerChannel) {
                if (abs(img.data[o + i] - s.median) > k * s.sigma) count++
            }
        }
        return count
    }
}
