package com.astrostack.core.calib

import com.astrostack.core.image.AstroImage
import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats

/**
 * Calibration classique : `(brut - offset - k.dark) / flat_normalise`.
 *
 * Les Seestar ne fournissent pas de brutes de calibration exploitables en
 * mode « telescope intelligent » (les FITS sont deja partiellement traites),
 * d'ou l'importance de rendre chaque etape optionnelle : le pipeline doit
 * fonctionner avec zero image de calibration, en s'appuyant alors sur la
 * correction cosmetique et l'extraction de fond.
 */
object Calibration {

    data class Masters(
        val bias: FloatImage? = null,
        val dark: FloatImage? = null,
        val flat: FloatImage? = null,
        val darkFlat: FloatImage? = null,
    ) {
        val isEmpty: Boolean get() = bias == null && dark == null && flat == null
    }

    data class Options(
        /**
         * Optimisation du dark : recherche du facteur k minimisant le bruit
         * de `brut - k.dark`. Indispensable quand la temperature du capteur
         * n'est pas regulee, ce qui est le cas de tous les capteurs mobiles.
         */
        val optimizeDark: Boolean = true,
        val darkScaleMin: Float = 0.2f,
        val darkScaleMax: Float = 3.0f,
        val flatFloor: Float = 1e-3f,
    )

    /** Empilement median simple, pour la construction des masters. */
    fun buildMaster(frames: List<FloatImage>): FloatImage {
        require(frames.isNotEmpty()) { "Aucune image pour construire le master" }
        val ref = frames[0]
        val out = FloatImage(ref.width, ref.height, ref.channels)
        val n = frames.size
        val buf = FloatArray(n)
        for (i in out.data.indices) {
            for (k in 0 until n) buf[k] = frames[k].data[i]
            out.data[i] = Stats.medianInPlace(buf, 0, n)
        }
        return out
    }

    /** Master dark utilisable : offset deja soustrait si un bias est fourni. */
    fun prepareMasterDark(dark: FloatImage, bias: FloatImage?): FloatImage {
        if (bias == null) return dark
        val out = dark.copy()
        for (i in out.data.indices) out.data[i] -= bias.data[i]
        return out
    }

    /** Master flat normalise a une moyenne de 1. */
    fun prepareMasterFlat(flat: FloatImage, biasOrDarkFlat: FloatImage?): FloatImage {
        val out = flat.copy()
        if (biasOrDarkFlat != null) for (i in out.data.indices) out.data[i] -= biasOrDarkFlat.data[i]
        for (c in 0 until out.channels) {
            val stats = Stats.clipped(Stats.sampleChannel(out, c))
            val m = if (stats.median > 1e-6f) stats.median else 1f
            val o = out.offset(c)
            for (i in 0 until out.pixelsPerChannel) out.data[o + i] /= m
        }
        return out
    }

    fun apply(frame: AstroImage, masters: Masters, opt: Options = Options()): AstroImage {
        if (masters.isEmpty) return frame
        val img = frame.image.copy()

        masters.bias?.let { b ->
            require(b.data.size == img.data.size) { "Master bias de geometrie incompatible" }
            for (i in img.data.indices) img.data[i] -= b.data[i]
        }

        masters.dark?.let { d ->
            require(d.data.size == img.data.size) { "Master dark de geometrie incompatible" }
            val k = if (opt.optimizeDark) darkScale(img, d, opt) else 1f
            for (i in img.data.indices) img.data[i] -= k * d.data[i]
        }

        masters.flat?.let { f ->
            require(f.data.size == img.data.size) { "Master flat de geometrie incompatible" }
            for (i in img.data.indices) {
                val fv = f.data[i]
                img.data[i] = if (fv > opt.flatFloor) img.data[i] / fv else img.data[i]
            }
        }

        for (i in img.data.indices) if (img.data[i] < 0f) img.data[i] = 0f
        return AstroImage(img, frame.meta)
    }

    /**
     * Facteur d'echelle optimal du dark.
     *
     * On minimise le bruit residuel de `brut - k.dark` mesure par MAD du
     * laplacien : c'est l'approche de Siril/PixInsight, plus stable qu'un
     * ajustement par moindres carres qui serait domine par le signal.
     * Recherche par section doree, ~20 evaluations sur une image sous-
     * echantillonnee pour rester rapide sur mobile.
     */
    fun darkScale(light: FloatImage, dark: FloatImage, opt: Options = Options()): Float {
        val bin = maxOf(1, minOf(light.width, light.height) / 512)
        val l = if (bin > 1) light.binned(bin) else light
        val d = if (bin > 1) dark.binned(bin) else dark
        val tmp = FloatImage(l.width, l.height, l.channels)

        fun cost(k: Float): Float {
            for (i in tmp.data.indices) tmp.data[i] = l.data[i] - k * d.data[i]
            var s = 0f
            for (c in 0 until tmp.channels) s += Stats.noiseEstimate(tmp, c)
            return s
        }

        var a = opt.darkScaleMin
        var b = opt.darkScaleMax
        val phi = 0.6180339887f
        var c1 = b - phi * (b - a)
        var c2 = a + phi * (b - a)
        var f1 = cost(c1)
        var f2 = cost(c2)
        repeat(18) {
            if (f1 < f2) {
                b = c2; c2 = c1; f2 = f1
                c1 = b - phi * (b - a); f1 = cost(c1)
            } else {
                a = c1; c1 = c2; f1 = f2
                c2 = a + phi * (b - a); f2 = cost(c2)
            }
        }
        return ((a + b) / 2f).coerceIn(opt.darkScaleMin, opt.darkScaleMax)
    }
}
