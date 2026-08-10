package com.astrostack.core.process

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Reduction de bruit.
 *
 * Contexte : apres empilement, le bruit residuel est essentiellement du
 * bruit de photon (Poisson) sur le fond de ciel, plus du bruit de lecture
 * (gaussien). Deux consequences pratiques :
 *
 *  - la variance depend du niveau du signal, ce qui invalide un seuillage
 *    a sigma constant. D'ou la transformation stabilisatrice de variance
 *    d'Anscombe ([Method.WAVELET_VST]), qui rend le bruit approximativement
 *    gaussien d'ecart-type 1 avant traitement ;
 *  - le bruit domine dans les zones sombres, exactement la ou se trouve le
 *    signal faible. Un debruitage agressif « aplatit » donc la nebulosite
 *    tenue : d'ou la protection systematique des zones brillantes et des
 *    etoiles.
 *
 * Le debruitage doit se faire en lineaire (avant etirement) : une fois
 * l'histogramme etire, la statistique du bruit n'est plus exploitable.
 */
object Denoise {

    enum class Method {
        /** Seuillage doux des plans starlet, a k.sigma par echelle. Rapide, tres sur. */
        WAVELET,

        /** Idem, precede d'une transformation d'Anscombe : correct pour un bruit de Poisson. */
        WAVELET_VST,

        /** Transformee median multi-echelle : preserve mieux les bords que la starlet. */
        MMT,

        /** Moyennes non locales : le meilleur rendu sur les fonds, mais couteux. */
        NON_LOCAL_MEANS,

        /** Filtre bilateral : compromis rapide, preserve les contours. */
        BILATERAL,
    }

    data class Options(
        val method: Method = Method.WAVELET_VST,
        /** Seuil en sigma, par echelle croissante. La premiere echelle porte l'essentiel du bruit. */
        val thresholds: FloatArray = floatArrayOf(3.0f, 2.0f, 1.0f, 0.5f),
        /** Force globale, 0 a 1 : melange entre image d'origine et image debruitee. */
        val amount: Float = 0.8f,
        /**
         * Protection des hautes lumieres : au-dessus de ce niveau (relatif au
         * fond), l'image d'origine est conservee. Empeche de raboter les
         * etoiles et les coeurs de galaxies.
         */
        val highlightProtection: Float = 0.15f,
        /** NLM : rayon de recherche et taille du patch. */
        val nlmSearchRadius: Int = 5,
        val nlmPatchRadius: Int = 2,
        val nlmStrength: Float = 1.0f,
        /** Bilateral : sigma spatial (px) et sigma d'intensite (en unites de bruit). */
        val bilateralSpatial: Float = 2.0f,
        val bilateralRange: Float = 2.0f,
        /** Traite la chrominance separement : le bruit couleur est bien plus fort. */
        val separateChrominance: Boolean = true,
        val chrominanceBoost: Float = 2.5f,
    ) {
        override fun equals(other: Any?) = this === other
        override fun hashCode() = System.identityHashCode(this)
    }

    fun apply(img: FloatImage, opt: Options = Options()): FloatImage {
        val denoised = when (opt.method) {
            Method.WAVELET -> waveletDenoise(img, opt, vst = false)
            Method.WAVELET_VST -> waveletDenoise(img, opt, vst = true)
            Method.MMT -> mmtDenoise(img, opt)
            Method.NON_LOCAL_MEANS -> nlmDenoise(img, opt)
            Method.BILATERAL -> bilateralDenoise(img, opt)
        }
        return blendWithProtection(img, denoised, opt)
    }

    /**
     * Melange final : force globale + protection des hautes lumieres.
     * Le masque de protection est une rampe douce en fonction du niveau
     * au-dessus du fond, exprime en unites de bruit.
     */
    private fun blendWithProtection(orig: FloatImage, denoised: FloatImage, opt: Options): FloatImage {
        val out = orig.copy()
        val lum = orig.luminance()
        val bg = Stats.clipped(Stats.sampleChannel(lum, 0))
        val hi = bg.median + opt.highlightProtection
        val span = max(1e-4f, opt.highlightProtection)
        for (i in 0 until orig.pixelsPerChannel) {
            val l = lum.data[i]
            val protect = ((l - (hi - span)) / span).coerceIn(0f, 1f)
            val a = opt.amount * (1f - protect)
            if (a <= 0f) continue
            for (c in 0 until orig.channels) {
                val o = orig.offset(c)
                out.data[o + i] = orig.data[o + i] * (1f - a) + denoised.data[o + i] * a
            }
        }
        return out
    }

    /**
     * Seuillage doux des coefficients starlet.
     *
     * @param vst applique la transformation d'Anscombe generalisee. La
     *   variance d'un bruit de Poisson vaut la moyenne ; apres
     *   `2.sqrt(x + 3/8)` elle devient constante et proche de 1, ce qui rend
     *   le seuillage a k.sigma valide sur toute la dynamique.
     */
    fun waveletDenoise(img: FloatImage, opt: Options, vst: Boolean): FloatImage {
        val work = if (vst) anscombe(img) else img.copy()
        val out = work.copy()
        val scales = opt.thresholds.size
        for (c in 0 until work.channels) {
            val layers = Wavelets.starletDecompose(work, c, scales)
            val sigma = Stats.noiseEstimate(work, c).coerceAtLeast(1e-7f)
            for (j in 0 until scales) {
                val thr = opt.thresholds[j] * sigma * Wavelets.scaleSigma(j) / Wavelets.scaleSigma(0)
                val layer = layers[j]
                for (i in layer.indices) {
                    val v = layer[i]
                    val a = abs(v)
                    layer[i] = if (a <= thr) 0f else (a - thr) * (if (v < 0) -1f else 1f)
                }
            }
            val rec = Wavelets.starletReconstruct(layers, work.width, work.height)
            System.arraycopy(rec, 0, out.data, out.offset(c), rec.size)
        }
        val result = if (vst) inverseAnscombe(out) else out
        return if (opt.separateChrominance && img.channels == 3) {
            chromaDenoise(img, result, opt)
        } else result
    }

    private fun mmtDenoise(img: FloatImage, opt: Options): FloatImage {
        val out = img.copy()
        val scales = opt.thresholds.size.coerceAtMost(4)
        for (c in 0 until img.channels) {
            val layers = Wavelets.mmtDecompose(img, c, scales)
            val sigma = Stats.noiseEstimate(img, c).coerceAtLeast(1e-7f)
            for (j in 0 until scales) {
                val thr = opt.thresholds[j] * sigma
                val layer = layers[j]
                for (i in layer.indices) {
                    val v = layer[i]
                    val a = abs(v)
                    layer[i] = if (a <= thr) 0f else (a - thr) * (if (v < 0) -1f else 1f)
                }
            }
            val rec = Wavelets.starletReconstruct(layers, img.width, img.height)
            System.arraycopy(rec, 0, out.data, out.offset(c), rec.size)
        }
        return out
    }

    /**
     * Debruitage chromatique dedie.
     *
     * Sur une image couleur d'un capteur a matrice de Bayer, le bruit de
     * chrominance est nettement plus fort que celui de luminance
     * (interpolation CFA + faible flux par canal) et bien plus visible
     * (taches colorees). On debruite donc la chrominance beaucoup plus fort
     * que la luminance, en preservant celle-ci.
     */
    private fun chromaDenoise(orig: FloatImage, lumDenoised: FloatImage, opt: Options): FloatImage {
        val out = lumDenoised.copy()
        val n = orig.pixelsPerChannel
        // Separation luminance / chrominance simple (Y et differences).
        val y = FloatArray(n)
        for (i in 0 until n) {
            y[i] = 0.2126f * out.data[i] + 0.7152f * out.data[n + i] + 0.0722f * out.data[2 * n + i]
        }
        val chroma = FloatImage(orig.width, orig.height, 3)
        for (c in 0 until 3) {
            val o = c * n
            for (i in 0 until n) chroma.data[o + i] = out.data[o + i] - y[i]
        }
        val scales = opt.thresholds.size
        for (c in 0 until 3) {
            val layers = Wavelets.starletDecompose(chroma, c, scales)
            val sigma = Stats.noiseEstimate(chroma, c).coerceAtLeast(1e-7f)
            for (j in 0 until scales) {
                val thr = opt.thresholds[j] * sigma * opt.chrominanceBoost *
                    Wavelets.scaleSigma(j) / Wavelets.scaleSigma(0)
                val layer = layers[j]
                for (i in layer.indices) {
                    val v = layer[i]
                    val a = abs(v)
                    layer[i] = if (a <= thr) 0f else (a - thr) * (if (v < 0) -1f else 1f)
                }
            }
            val rec = Wavelets.starletReconstruct(layers, orig.width, orig.height)
            val o = c * n
            for (i in 0 until n) out.data[o + i] = y[i] + rec[i]
        }
        return out
    }

    /**
     * Moyennes non locales (Buades et al., 2005), avec fenetre de recherche
     * bornee. Le cout est en `O(N . (2R+1)² . (2r+1)²)` : on sous-echantillonne
     * donc l'image au-dela d'une certaine taille pour rester utilisable sur
     * mobile, avant de re-interpoler la correction.
     */
    fun nlmDenoise(img: FloatImage, opt: Options): FloatImage {
        val maxPixels = 3_000_000
        val bin = if (img.pixelsPerChannel > maxPixels) 2 else 1
        val work = if (bin > 1) img.binned(bin) else img
        val out = work.copy()
        val w = work.width
        val h = work.height
        val R = opt.nlmSearchRadius
        val r = opt.nlmPatchRadius
        val patchSize = (2 * r + 1) * (2 * r + 1)

        for (c in 0 until work.channels) {
            val src = FloatArray(w * h)
            System.arraycopy(work.data, work.offset(c), src, 0, w * h)
            val sigma = Stats.noiseEstimate(work, c).coerceAtLeast(1e-7f)
            val hParam = opt.nlmStrength * sigma
            val inv = 1f / (hParam * hParam * patchSize + 1e-12f)
            val dst = FloatArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    var acc = 0f
                    var wsum = 0f
                    for (dy in -R..R) {
                        val yy = y + dy
                        if (yy < r || yy >= h - r) continue
                        for (dx in -R..R) {
                            val xx = x + dx
                            if (xx < r || xx >= w - r) continue
                            if (y < r || y >= h - r || x < r || x >= w - r) continue
                            var d2 = 0f
                            for (py in -r..r) {
                                val a = (y + py) * w + x
                                val b = (yy + py) * w + xx
                                for (px in -r..r) {
                                    val diff = src[a + px] - src[b + px]
                                    d2 += diff * diff
                                }
                            }
                            val wgt = exp(-(d2 * inv).toDouble()).toFloat()
                            acc += wgt * src[yy * w + xx]
                            wsum += wgt
                        }
                    }
                    dst[y * w + x] = if (wsum > 1e-12f) acc / wsum else src[y * w + x]
                }
            }
            System.arraycopy(dst, 0, out.data, out.offset(c), dst.size)
        }
        return if (bin > 1) out.resize(img.width, img.height) else out
    }

    /** Filtre bilateral separable approche (deux passes 1D). */
    fun bilateralDenoise(img: FloatImage, opt: Options): FloatImage {
        val out = img.copy()
        val w = img.width
        val h = img.height
        val rs = kotlin.math.ceil(2.0 * opt.bilateralSpatial).toInt().coerceIn(1, 16)
        val spatial = FloatArray(2 * rs + 1) {
            exp(-((it - rs) * (it - rs)).toDouble() / (2.0 * opt.bilateralSpatial * opt.bilateralSpatial)).toFloat()
        }
        for (c in 0 until img.channels) {
            val sigma = Stats.noiseEstimate(img, c).coerceAtLeast(1e-7f)
            val sr = opt.bilateralRange * sigma
            val invR = 1f / (2f * sr * sr)
            val src = FloatArray(w * h)
            System.arraycopy(img.data, img.offset(c), src, 0, w * h)
            val tmp = FloatArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val v0 = src[y * w + x]
                var acc = 0f; var wsum = 0f
                for (k in -rs..rs) {
                    val xx = (x + k).coerceIn(0, w - 1)
                    val v = src[y * w + xx]
                    val d = v - v0
                    val wgt = spatial[k + rs] * exp(-(d * d * invR).toDouble()).toFloat()
                    acc += wgt * v; wsum += wgt
                }
                tmp[y * w + x] = if (wsum > 0) acc / wsum else v0
            }
            val dst = FloatArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val v0 = tmp[y * w + x]
                var acc = 0f; var wsum = 0f
                for (k in -rs..rs) {
                    val yy = (y + k).coerceIn(0, h - 1)
                    val v = tmp[yy * w + x]
                    val d = v - v0
                    val wgt = spatial[k + rs] * exp(-(d * d * invR).toDouble()).toFloat()
                    acc += wgt * v; wsum += wgt
                }
                dst[y * w + x] = if (wsum > 0) acc / wsum else v0
            }
            System.arraycopy(dst, 0, out.data, out.offset(c), dst.size)
        }
        return out
    }

    /** Transformation d'Anscombe : `2.sqrt(x + 3/8)`. */
    fun anscombe(img: FloatImage): FloatImage {
        val out = img.copy()
        for (i in out.data.indices) {
            val v = max(0f, out.data[i])
            out.data[i] = 2f * sqrt(v + 0.375f)
        }
        return out
    }

    /**
     * Inverse non biaisee (approximation fermee de Makitalo & Foi, 2011).
     * L'inverse algebrique naif `(x/2)² - 3/8` introduit un biais important
     * a faible flux, exactement dans le regime qui nous interesse.
     */
    fun inverseAnscombe(img: FloatImage): FloatImage {
        val out = img.copy()
        for (i in out.data.indices) {
            val d = max(1e-6f, out.data[i]).toDouble()
            val v = d * d / 4.0 - 0.125 +
                0.25 * sqrt(1.5) / d -
                1.375 / (d * d) +
                0.625 * sqrt(1.5) / (d * d * d)
            out.data[i] = max(0.0, v).toFloat()
        }
        return out
    }

    /** Gain de rapport signal/bruit obtenu, en dB. Utile pour objectiver un reglage. */
    fun snrGain(before: FloatImage, after: FloatImage): Double {
        val n0 = Stats.noiseEstimate(before, 0).toDouble()
        val n1 = Stats.noiseEstimate(after, 0).toDouble()
        if (n1 <= 0.0 || n0 <= 0.0) return 0.0
        return 20.0 * kotlin.math.log10(n0 / n1)
    }
}
