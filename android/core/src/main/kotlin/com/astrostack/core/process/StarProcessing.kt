package com.astrostack.core.process

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import com.astrostack.core.stars.Star
import com.astrostack.core.stars.StarDetector
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Traitements dedies aux etoiles : reduction de taille, deconvolution,
 * correction des halos et des couleurs stellaires.
 *
 * Ces traitements s'appliquent de preference sur la *couche etoiles* issue
 * de [StarSeparation], ou a travers un masque : appliques a l'image entiere,
 * ils deforment aussi les objets etendus.
 */
object StarProcessing {

    // ------------------------------------------------------ reduction d'etoiles

    enum class ReductionMethod {
        /** Erosion morphologique sous masque : la methode historique de PixInsight. */
        MORPHOLOGICAL,

        /** « Transfert » : remplace la valeur par celle d'une version plus dilatee, attenuant le pic. */
        TRANSFER,

        /** Attenuation des halos : cible les ailes de la PSF plutot que le coeur. */
        HALO,

        /** Retrait des echelles fines de la couche etoiles : reduction douce et progressive. */
        MULTISCALE,
    }

    data class ReductionOptions(
        val method: ReductionMethod = ReductionMethod.TRANSFER,
        /** Force, 0 (aucun effet) a 1 (maximum). */
        val amount: Float = 0.5f,
        /** Rayon de l'element structurant, en pixels. */
        val radius: Int = 1,
        val iterations: Int = 1,
        /** Protege les etoiles plus grosses que ce seuil (FWHM en pixels). */
        val protectLargeFwhm: Float = 12f,
    )

    /**
     * Reduit la taille apparente des etoiles.
     *
     * @param mask restreint l'effet ; si null, il est calcule a partir des
     *   etoiles detectees. Sans masque, l'erosion attaquerait aussi les
     *   details fins de la nebulosite.
     */
    fun reduceStars(
        img: FloatImage,
        opt: ReductionOptions = ReductionOptions(),
        mask: FloatImage? = null,
        stars: List<Star>? = null,
    ): FloatImage {
        val detected = stars ?: StarDetector.detect(img, StarDetector.Options(maxStars = 20000))
        val effective = detected.filter { it.fwhm <= opt.protectLargeFwhm }
        val m = mask ?: StarDetector.starMask(img.width, img.height, effective, 1.4f)

        val processed = when (opt.method) {
            ReductionMethod.MORPHOLOGICAL -> erode(img, opt.radius, opt.iterations)
            ReductionMethod.TRANSFER -> transferReduce(img, opt)
            ReductionMethod.HALO -> haloReduce(img, opt)
            ReductionMethod.MULTISCALE -> multiscaleReduce(img, opt)
        }

        val out = img.copy()
        for (i in 0 until img.pixelsPerChannel) {
            val a = (m.data[i] * opt.amount).coerceIn(0f, 1f)
            if (a <= 0f) continue
            for (c in 0 until img.channels) {
                val o = img.offset(c)
                out.data[o + i] = img.data[o + i] * (1f - a) + processed.data[o + i] * a
            }
        }
        return out
    }

    /** Erosion en niveaux de gris (minimum sur un disque de rayon [r]). */
    fun erode(img: FloatImage, r: Int, iterations: Int = 1): FloatImage {
        var cur = img.copy()
        repeat(iterations.coerceAtLeast(1)) {
            val out = cur.copy()
            val w = cur.width
            val h = cur.height
            for (c in 0 until cur.channels) {
                val o = cur.offset(c)
                for (y in 0 until h) for (x in 0 until w) {
                    var mn = Float.MAX_VALUE
                    for (dy in -r..r) for (dx in -r..r) {
                        if (dx * dx + dy * dy > r * r) continue
                        val xx = (x + dx).coerceIn(0, w - 1)
                        val yy = (y + dy).coerceIn(0, h - 1)
                        val v = cur.data[o + yy * w + xx]
                        if (v < mn) mn = v
                    }
                    out.data[o + y * w + x] = mn
                }
            }
            cur = out
        }
        return cur
    }

    /** Dilatation, symetrique de [erode]. Utile pour construire les masques. */
    fun dilate(img: FloatImage, r: Int, iterations: Int = 1): FloatImage {
        var cur = img.copy()
        repeat(iterations.coerceAtLeast(1)) {
            val out = cur.copy()
            val w = cur.width
            val h = cur.height
            for (c in 0 until cur.channels) {
                val o = cur.offset(c)
                for (y in 0 until h) for (x in 0 until w) {
                    var mx = -Float.MAX_VALUE
                    for (dy in -r..r) for (dx in -r..r) {
                        if (dx * dx + dy * dy > r * r) continue
                        val xx = (x + dx).coerceIn(0, w - 1)
                        val yy = (y + dy).coerceIn(0, h - 1)
                        val v = cur.data[o + yy * w + xx]
                        if (v > mx) mx = v
                    }
                    out.data[o + y * w + x] = mx
                }
            }
            cur = out
        }
        return cur
    }

    /**
     * Methode « transfert » : le pixel prend la valeur d'une version erodee
     * puis re-dilatee (ouverture morphologique). L'etoile perd son pic sans
     * que ses ailes ne soient tronquees, ce qui donne un rendu bien plus
     * naturel qu'une erosion seule.
     */
    private fun transferReduce(img: FloatImage, opt: ReductionOptions): FloatImage {
        val opened = dilate(erode(img, opt.radius, opt.iterations), opt.radius, opt.iterations)
        val out = img.copy()
        for (i in out.data.indices) out.data[i] = min(img.data[i], opened.data[i])
        return out
    }

    /**
     * Reduction des halos : on soustrait la difference entre l'image et une
     * version fortement floutee, restreinte aux valeurs positives. Cible les
     * ailes larges des etoiles brillantes (halos de reflexion, diffusion
     * atmospherique) sans toucher au coeur.
     */
    private fun haloReduce(img: FloatImage, opt: ReductionOptions): FloatImage {
        val out = img.copy()
        val sigma = (opt.radius * 4f).coerceAtLeast(2f)
        for (c in 0 until img.channels) {
            val blurred = Wavelets.gaussianBlur(img, c, sigma)
            val o = img.offset(c)
            for (i in 0 until img.pixelsPerChannel) {
                val halo = max(0f, img.data[o + i] - blurred[i]) * 0.5f
                out.data[o + i] = img.data[o + i] - halo
            }
        }
        return out
    }

    /** Attenuation des deux echelles starlet les plus fines. */
    private fun multiscaleReduce(img: FloatImage, opt: ReductionOptions): FloatImage {
        val gains = floatArrayOf(1f - opt.amount, 1f - opt.amount * 0.6f, 1f, 1f)
        return Wavelets.multiscaleSharpen(img, gains)
    }

    // ---------------------------------------------------------- deconvolution

    data class DeconvOptions(
        /** Iterations de Richardson-Lucy. Au-dela de ~30, les artefacts en anneaux dominent. */
        val iterations: Int = 15,
        /** Sigma de la PSF gaussienne, en pixels. NaN = mesure sur les etoiles. */
        val psfSigma: Float = Float.NaN,
        /** Utilise une PSF de Moffat, plus fidele aux ailes reelles d'une etoile. */
        val moffat: Boolean = true,
        val moffatBeta: Float = 4.0f,
        /** Regularisation : attenue les oscillations dans le fond bruite. */
        val regularization: Float = 0.02f,
        /** Restreint l'effet aux zones brillantes : protege le fond de ciel. */
        val useLuminanceMask: Boolean = true,
        val maskThreshold: Float = 0.02f,
    )

    /**
     * Deconvolution de Richardson-Lucy.
     *
     * Rappel de prudence : la deconvolution amplifie le bruit et cree des
     * anneaux autour des sources brillantes. Elle doit s'appliquer sur une
     * image *lineaire*, bien echantillonnee, avec un masque de protection du
     * fond, et un nombre d'iterations modeste. Sur une image mal
     * echantillonnee (cas frequent avec un Seestar sans drizzle), elle ne
     * peut rien restituer.
     */
    fun richardsonLucy(img: FloatImage, opt: DeconvOptions = DeconvOptions()): FloatImage {
        val sigma = if (opt.psfSigma.isNaN()) {
            val stars = StarDetector.detect(img)
            val s = StarDetector.averagePsfSigma(stars)
            if (s.isNaN() || s <= 0.3f) 1.5f else s
        } else opt.psfSigma

        val psf = if (opt.moffat) moffatKernel(sigma, opt.moffatBeta) else gaussianKernel(sigma)
        val radius = (psf.size - 1) / 2

        val mask = if (opt.useLuminanceMask) buildLuminanceMask(img, opt.maskThreshold) else null
        val out = img.copy()

        for (c in 0 until img.channels) {
            val n = img.pixelsPerChannel
            val observed = FloatArray(n)
            System.arraycopy(img.data, img.offset(c), observed, 0, n)
            val estimate = observed.copyOf()
            val blurred = FloatArray(n)
            val ratio = FloatArray(n)
            val correction = FloatArray(n)

            repeat(opt.iterations) {
                convolve(estimate, blurred, img.width, img.height, psf, radius)
                for (i in 0 until n) {
                    val b = blurred[i] + opt.regularization
                    ratio[i] = if (b > 1e-8f) observed[i] / b else 0f
                }
                convolve(ratio, correction, img.width, img.height, psf, radius)
                for (i in 0 until n) {
                    estimate[i] = max(0f, estimate[i] * correction[i])
                }
            }

            val o = img.offset(c)
            for (i in 0 until n) {
                val a = mask?.get(i) ?: 1f
                out.data[o + i] = observed[i] * (1f - a) + estimate[i] * a
            }
        }
        return out
    }

    private fun buildLuminanceMask(img: FloatImage, threshold: Float): FloatArray {
        val lum = img.luminance()
        val bg = Stats.clipped(Stats.sampleChannel(lum, 0))
        val n = img.pixelsPerChannel
        val mask = FloatArray(n)
        val span = max(1e-5f, threshold)
        for (i in 0 until n) {
            mask[i] = ((lum.data[i] - bg.median) / span).coerceIn(0f, 1f)
        }
        // Adoucissement : evite une frontiere visible entre zone deconvoluee et fond.
        val tmp = FloatImage(img.width, img.height, 1, mask)
        return Wavelets.gaussianBlur(tmp, 0, 2f)
    }

    /** Noyau gaussien normalise, tronque a 3 sigma. */
    fun gaussianKernel(sigma: Float): FloatArray {
        val r = kotlin.math.ceil(3.0 * sigma).toInt().coerceIn(1, 25)
        val size = 2 * r + 1
        val k = FloatArray(size * size)
        var sum = 0f
        for (y in -r..r) for (x in -r..r) {
            val v = exp(-((x * x + y * y).toDouble()) / (2.0 * sigma * sigma)).toFloat()
            k[(y + r) * size + (x + r)] = v
            sum += v
        }
        for (i in k.indices) k[i] /= sum
        return k
    }

    /**
     * Noyau de Moffat : `(1 + (r/alpha)²)^-beta`.
     * Ses ailes decroissent en loi de puissance et non exponentiellement,
     * ce qui reproduit bien mieux le profil reel d'une etoile a travers
     * l'atmosphere que la gaussienne.
     */
    fun moffatKernel(sigma: Float, beta: Float): FloatArray {
        val fwhm = sigma * 2.3548f
        val alpha = fwhm / (2f * sqrt(2f.pow(1f / beta) - 1f))
        val r = kotlin.math.ceil(3.0 * sigma).toInt().coerceIn(1, 25)
        val size = 2 * r + 1
        val k = FloatArray(size * size)
        var sum = 0f
        for (y in -r..r) for (x in -r..r) {
            val d2 = (x * x + y * y).toFloat() / (alpha * alpha)
            val v = (1.0 + d2).pow(-beta.toDouble()).toFloat()
            k[(y + r) * size + (x + r)] = v
            sum += v
        }
        for (i in k.indices) k[i] /= sum
        return k
    }

    private fun convolve(src: FloatArray, dst: FloatArray, w: Int, h: Int, kernel: FloatArray, r: Int) {
        val size = 2 * r + 1
        for (y in 0 until h) {
            for (x in 0 until w) {
                var s = 0f
                for (ky in -r..r) {
                    val yy = (y + ky).coerceIn(0, h - 1)
                    val row = yy * w
                    val krow = (ky + r) * size
                    for (kx in -r..r) {
                        val xx = (x + kx).coerceIn(0, w - 1)
                        s += kernel[krow + kx + r] * src[row + xx]
                    }
                }
                dst[y * w + x] = s
            }
        }
    }

    // ------------------------------------------------------- couleur stellaire

    /**
     * Restaure la saturation des etoiles.
     *
     * Les coeurs stellaires blanchissent apres etirement (les trois canaux
     * saturent). On reinjecte la teinte mesuree dans les ailes, ou le signal
     * n'est pas sature : c'est le principe des scripts de « star color
     * recovery ».
     */
    fun restoreStarColor(img: FloatImage, stars: List<Star>, amount: Float = 0.7f): FloatImage {
        if (img.channels != 3) return img.copy()
        val out = img.copy()
        val n = img.pixelsPerChannel
        for (s in stars) {
            val rIn = (s.fwhm * 0.6f).coerceIn(1f, 12f)
            val rOut = (s.fwhm * 1.6f).coerceIn(2f, 24f)
            // Teinte de reference : moyenne dans la couronne non saturee.
            val sum = FloatArray(3)
            var count = 0
            val x0 = max(0, (s.x - rOut).toInt())
            val x1 = min(img.width - 1, (s.x + rOut).toInt())
            val y0 = max(0, (s.y - rOut).toInt())
            val y1 = min(img.height - 1, (s.y + rOut).toInt())
            for (y in y0..y1) for (x in x0..x1) {
                val dx = x - s.x
                val dy = y - s.y
                val d = sqrt(dx * dx + dy * dy)
                if (d < rIn || d > rOut) continue
                var sat = false
                for (c in 0 until 3) if (img[c, x, y] > 0.97f) sat = true
                if (sat) continue
                for (c in 0 until 3) sum[c] += img[c, x, y]
                count++
            }
            if (count < 6) continue
            val lum = (0.2126f * sum[0] + 0.7152f * sum[1] + 0.0722f * sum[2])
            if (lum <= 1e-6f) continue
            val hue = FloatArray(3) { sum[it] / lum }

            for (y in y0..y1) for (x in x0..x1) {
                val dx = x - s.x
                val dy = y - s.y
                val d = sqrt(dx * dx + dy * dy)
                if (d > rIn) continue
                val i = y * img.width + x
                val l = 0.2126f * img.data[i] + 0.7152f * img.data[n + i] + 0.0722f * img.data[2 * n + i]
                for (c in 0 until 3) {
                    val target = l * hue[c]
                    val o = c * n
                    out.data[o + i] = out.data[o + i] * (1f - amount) + target * amount
                }
            }
        }
        return out
    }

    /**
     * Correction d'aberration chromatique laterale : recale les canaux R et
     * B sur le vert par correlation, en cherchant un facteur d'echelle
     * radial. Frequent sur les optiques compactes des telescopes intelligents.
     */
    fun fixLateralChromaticAberration(img: FloatImage, maxScale: Float = 1.006f): FloatImage {
        if (img.channels != 3) return img.copy()
        val out = img.copy()
        val cx = img.width / 2f
        val cy = img.height / 2f
        val green = img.channel(1)
        for (c in intArrayOf(0, 2)) {
            var bestScale = 1f
            var bestScore = -Double.MAX_VALUE
            var s = 1f - (maxScale - 1f)
            while (s <= maxScale + 1e-6f) {
                var score = 0.0
                var y = 4
                while (y < img.height - 4) {
                    var x = 4
                    while (x < img.width - 4) {
                        val sx = cx + (x - cx) / s
                        val sy = cy + (y - cy) / s
                        val v = img.sampleBilinear(c, sx, sy)
                        score += v.toDouble() * green[0, x, y]
                        x += 4
                    }
                    y += 4
                }
                if (score > bestScore) { bestScore = score; bestScale = s }
                s += (maxScale - 1f) / 8f
            }
            if (abs(bestScale - 1f) < 1e-5f) continue
            for (y in 0 until img.height) for (x in 0 until img.width) {
                val sx = cx + (x - cx) / bestScale
                val sy = cy + (y - cy) / bestScale
                out[c, x, y] = img.sampleBilinear(c, sx, sy)
            }
        }
        return out
    }

    /** Statistiques de forme des etoiles : controle qualite avant/apres traitement. */
    data class StarStats(val count: Int, val fwhm: Float, val eccentricity: Float, val medianFlux: Float)

    fun stats(img: FloatImage): StarStats {
        val stars = StarDetector.detect(img)
        val flux = FloatArray(stars.size) { stars[it].flux }
        return StarStats(
            count = stars.size,
            fwhm = StarDetector.medianFwhm(stars),
            eccentricity = StarDetector.medianEccentricity(stars),
            medianFlux = if (flux.isEmpty()) 0f else Stats.medianInPlace(flux, 0, flux.size),
        )
    }
}
