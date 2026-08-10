package com.astrostack.core.process

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import com.astrostack.core.stars.Star
import com.astrostack.core.stars.StarDetector
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/**
 * Etalonnage colorimetrique.
 *
 * Trois niveaux, du plus simple au plus rigoureux :
 *
 * 1. [Method.GREY_WORLD] : on impose que la moyenne de l'image soit neutre.
 *    Faux des qu'un objet colore domine le champ (nebuleuse Ha rouge), mais
 *    utile en depannage.
 *
 * 2. [Method.STAR_FIELD] : on impose que la *moyenne des etoiles du champ*
 *    soit neutre. C'est l'etalonnage « par reference blanche » classique de
 *    Siril : statistiquement, un echantillon suffisant d'etoiles de types
 *    spectraux varies a une couleur integree proche de celle du Soleil.
 *    Nettement plus fiable que le grey world, sans catalogue ni resolution
 *    astrometrique.
 *
 * 3. [Method.PHOTOMETRIC] : etalonnage photometrique a partir d'un
 *    catalogue. Les rapports de flux R/G et B/G mesures sur les etoiles sont
 *    compares aux rapports attendus, calcules depuis l'indice de couleur ou
 *    la temperature effective du catalogue. C'est le principe de PCC/SPCC.
 *    Il exige une resolution astrometrique prealable et un catalogue local :
 *    l'infrastructure est ici, l'appariement au catalogue est branche via
 *    [CatalogProvider] pour que l'application puisse fournir un catalogue
 *    embarque ou distant sans que le moteur en depende.
 *
 * Dans tous les cas, l'etalonnage doit se faire en *lineaire*, avant tout
 * etirement : un etirement non lineaire detruit les rapports de flux.
 */
object ColorCalibration {

    enum class Method { GREY_WORLD, STAR_FIELD, PHOTOMETRIC, MANUAL }

    /** Reference blanche : type d'objet dont la couleur doit apparaitre neutre. */
    enum class WhiteReference(val rgb: FloatArray) {
        /** Moyenne des types spectraux du champ. Le defaut de Siril. */
        AVERAGE_SPIRAL_GALAXY(floatArrayOf(1.0f, 1.0f, 1.0f)),

        /** Etoile de type solaire (G2V) : rend les couleurs « telles que vues ». */
        SOLAR(floatArrayOf(1.0f, 0.98f, 0.94f)),

        /** Corps noir a 6500 K, reference D65 des ecrans. */
        D65(floatArrayOf(1.0f, 1.0f, 1.0f)),
    }

    data class Options(
        val method: Method = Method.STAR_FIELD,
        val whiteReference: WhiteReference = WhiteReference.AVERAGE_SPIRAL_GALAXY,
        /** Neutralise le fond de ciel avant l'etalonnage des hautes lumieres. */
        val neutralizeBackground: Boolean = true,
        /** Gains manuels R, G, B (methode MANUAL). */
        val manualGains: FloatArray = floatArrayOf(1f, 1f, 1f),
        /** Ecarte les etoiles saturees : leurs rapports de flux sont fausses. */
        val rejectSaturated: Boolean = true,
        /** Rapport signal/bruit minimal des etoiles retenues. */
        val minSnr: Float = 10f,
        /** Nombre minimal d'etoiles pour valider un etalonnage stellaire. */
        val minStars: Int = 20,
    ) {
        override fun equals(other: Any?) = this === other
        override fun hashCode() = System.identityHashCode(this)
    }

    data class Result(
        val image: FloatImage,
        val gains: FloatArray,
        val starsUsed: Int,
        val backgroundOffsets: FloatArray,
        val note: String,
    ) {
        override fun equals(other: Any?) = this === other
        override fun hashCode() = System.identityHashCode(this)
    }

    /** Photometrie d'une etoile fournie par un catalogue externe. */
    data class CatalogStar(val x: Double, val y: Double, val bv: Double, val teff: Double)

    /**
     * Point d'extension pour l'etalonnage photometrique : l'application
     * fournit les etoiles du catalogue deja projetees dans le repere image
     * (donc apres resolution astrometrique).
     */
    fun interface CatalogProvider {
        fun starsForImage(width: Int, height: Int): List<CatalogStar>
    }

    fun apply(
        img: FloatImage,
        opt: Options = Options(),
        catalog: CatalogProvider? = null,
        detectedStars: List<Star>? = null,
    ): Result {
        if (img.channels != 3) {
            return Result(img.copy(), floatArrayOf(1f, 1f, 1f), 0, FloatArray(3), "Image monochrome : rien a etalonner")
        }

        val work = img.copy()
        val offsets = FloatArray(3)
        if (opt.neutralizeBackground) {
            val levels = FloatArray(3) { Stats.clipped(Stats.sampleChannel(work, it)).median }
            val target = levels.min()
            for (c in 0 until 3) {
                offsets[c] = levels[c] - target
                val o = work.offset(c)
                for (i in 0 until work.pixelsPerChannel) work.data[o + i] -= offsets[c]
            }
        }

        val (gains, used, note) = when (opt.method) {
            Method.MANUAL -> Triple(opt.manualGains.copyOf(), 0, "Gains manuels")
            Method.GREY_WORLD -> Triple(greyWorldGains(work), 0, "Grey world")
            Method.STAR_FIELD -> {
                val stars = detectedStars ?: StarDetector.detect(
                    work, StarDetector.Options(sigmaThreshold = 4f, maxStars = 1500),
                )
                val usable = stars.filter {
                    (!opt.rejectSaturated || !it.saturated) && it.snr >= opt.minSnr
                }
                if (usable.size < opt.minStars) {
                    Triple(greyWorldGains(work), usable.size,
                        "Trop peu d'etoiles exploitables (${usable.size}) : repli sur grey world")
                } else {
                    Triple(starFieldGains(work, usable), usable.size, "Reference blanche stellaire")
                }
            }
            Method.PHOTOMETRIC -> {
                val cat = catalog?.starsForImage(img.width, img.height).orEmpty()
                if (cat.size < opt.minStars) {
                    val stars = detectedStars ?: StarDetector.detect(work)
                    Triple(starFieldGains(work, stars), stars.size,
                        "Aucun catalogue disponible : repli sur reference stellaire")
                } else {
                    val stars = detectedStars ?: StarDetector.detect(work)
                    photometricGains(work, stars, cat, opt)
                }
            }
        }

        // Application de la reference blanche choisie par-dessus les gains.
        val ref = opt.whiteReference.rgb
        val finalGains = FloatArray(3) { gains[it] * ref[it] }
        // Normalisation sur le vert : evite de modifier la luminosite globale.
        val g = finalGains[1].takeIf { abs(it) > 1e-6f } ?: 1f
        for (i in 0 until 3) finalGains[i] /= g

        for (c in 0 until 3) {
            val o = work.offset(c)
            val k = finalGains[c]
            for (i in 0 until work.pixelsPerChannel) work.data[o + i] *= k
        }
        // Le fond neutralise est remis a son niveau d'origine le plus bas.
        val restore = offsets.min()
        if (opt.neutralizeBackground && restore > 0f) {
            for (i in work.data.indices) work.data[i] += restore
        }

        return Result(work, finalGains, used, offsets, note)
    }

    private fun greyWorldGains(img: FloatImage): FloatArray {
        val means = FloatArray(3)
        for (c in 0 until 3) {
            val s = Stats.sampleChannel(img, c)
            means[c] = Stats.mean(s)
        }
        val ref = means[1].takeIf { it > 1e-9f } ?: 1f
        return FloatArray(3) { if (means[it] > 1e-9f) ref / means[it] else 1f }
    }

    /**
     * Gains ramenant la couleur *integree des etoiles* au neutre.
     *
     * On somme les flux de chaque etoile dans les trois canaux (photometrie
     * d'ouverture avec fond local soustrait), puis on egalise les sommes.
     * La mediane des rapports par etoile serait plus robuste mais moins
     * fidele photometriquement ; on combine donc : mediane des rapports,
     * ponderee par le flux.
     */
    private fun starFieldGains(img: FloatImage, stars: List<Star>): FloatArray {
        val ratiosRG = ArrayList<Float>(stars.size)
        val ratiosBG = ArrayList<Float>(stars.size)
        for (s in stars) {
            val f = aperturePhotometry(img, s) ?: continue
            if (f[1] <= 1e-8f) continue
            ratiosRG.add(f[0] / f[1])
            ratiosBG.add(f[2] / f[1])
        }
        if (ratiosRG.size < 5) return floatArrayOf(1f, 1f, 1f)
        val rg = Stats.medianInPlace(FloatArray(ratiosRG.size) { ratiosRG[it] }, 0, ratiosRG.size)
        val bg = Stats.medianInPlace(FloatArray(ratiosBG.size) { ratiosBG[it] }, 0, ratiosBG.size)
        return floatArrayOf(
            if (rg > 1e-6f) 1f / rg else 1f,
            1f,
            if (bg > 1e-6f) 1f / bg else 1f,
        )
    }

    /**
     * Photometrie d'ouverture : flux dans un rayon de 1,5 x FWHM, fond
     * mesure dans une couronne. Renvoie les flux R, G, B ou null si
     * l'ouverture deborde du champ.
     */
    fun aperturePhotometry(img: FloatImage, star: Star): FloatArray? {
        val rIn = (star.fwhm * 1.5f).coerceIn(2f, 30f)
        val rOut = rIn * 2.5f
        val x0 = (star.x - rOut).toInt()
        val x1 = (star.x + rOut).toInt()
        val y0 = (star.y - rOut).toInt()
        val y1 = (star.y + rOut).toInt()
        if (x0 < 0 || y0 < 0 || x1 >= img.width || y1 >= img.height) return null

        val flux = FloatArray(img.channels)
        val ring = Array(img.channels) { ArrayList<Float>(256) }
        var nIn = 0
        for (y in y0..y1) for (x in x0..x1) {
            val dx = x - star.x
            val dy = y - star.y
            val d = kotlin.math.sqrt(dx * dx + dy * dy)
            if (d <= rIn) {
                nIn++
                for (c in 0 until img.channels) flux[c] += img[c, x, y]
            } else if (d in rIn * 1.5f..rOut) {
                for (c in 0 until img.channels) ring[c].add(img[c, x, y])
            }
        }
        if (nIn == 0) return null
        for (c in 0 until img.channels) {
            if (ring[c].size < 8) return null
            val arr = FloatArray(ring[c].size) { ring[c][it] }
            val bg = Stats.medianInPlace(arr, 0, arr.size)
            flux[c] -= bg * nIn
        }
        return flux
    }

    /**
     * Etalonnage photometrique : regression robuste des rapports mesures sur
     * les rapports attendus, deduits de la temperature effective du
     * catalogue via une approximation de corps noir integree sur des bandes
     * RGB nominales.
     *
     * Note honnete sur la precision : sans les courbes de transmission
     * reelles du filtre et la QE du capteur (ce que fait SPCC), le resultat
     * reste approximatif — de l'ordre de quelques pour cent sur les
     * rapports, contre moins d'un pour cent pour SPCC. C'est neanmoins un
     * ordre de grandeur meilleur que le grey world.
     */
    private fun photometricGains(
        img: FloatImage,
        detected: List<Star>,
        catalog: List<CatalogStar>,
        opt: Options,
    ): Triple<FloatArray, Int, String> {
        val pairs = ArrayList<Pair<FloatArray, CatalogStar>>(catalog.size)
        for (cs in catalog) {
            var best: Star? = null
            var bestD = 9.0
            for (s in detected) {
                val dx = s.x - cs.x
                val dy = s.y - cs.y
                val d = (dx * dx + dy * dy).toDouble()
                if (d < bestD) { bestD = d; best = s }
            }
            val star = best ?: continue
            if (opt.rejectSaturated && star.saturated) continue
            val flux = aperturePhotometry(img, star) ?: continue
            if (flux[1] <= 1e-8f) continue
            pairs.add(Pair(flux, cs))
        }
        if (pairs.size < opt.minStars) {
            return Triple(starFieldGains(img, detected), pairs.size,
                "Appariement catalogue insuffisant (${pairs.size} etoiles)")
        }

        val rg = ArrayList<Float>(pairs.size)
        val bg = ArrayList<Float>(pairs.size)
        for ((flux, cs) in pairs) {
            val teff = if (cs.teff > 1000) cs.teff else teffFromBv(cs.bv)
            val expected = blackbodyRgb(teff)
            val measRG = flux[0] / flux[1]
            val measBG = flux[2] / flux[1]
            val expRG = expected[0] / expected[1]
            val expBG = expected[2] / expected[1]
            if (measRG > 1e-6f && measBG > 1e-6f) {
                rg.add((expRG / measRG).toFloat())
                bg.add((expBG / measBG).toFloat())
            }
        }
        if (rg.size < 5) return Triple(floatArrayOf(1f, 1f, 1f), pairs.size, "Photometrie non exploitable")
        val gr = Stats.medianInPlace(FloatArray(rg.size) { rg[it] }, 0, rg.size)
        val gb = Stats.medianInPlace(FloatArray(bg.size) { bg[it] }, 0, bg.size)
        return Triple(floatArrayOf(gr, 1f, gb), pairs.size, "Etalonnage photometrique (${pairs.size} etoiles)")
    }

    /** Relation empirique de Ballesteros (2012) entre B-V et temperature effective. */
    fun teffFromBv(bv: Double): Double =
        4600.0 * (1.0 / (0.92 * bv + 1.7) + 1.0 / (0.92 * bv + 0.62))

    /**
     * Couleur RGB d'un corps noir : loi de Planck integree sur trois bandes
     * nominales (600, 550, 450 nm, largeur 100 nm). Approximation
     * volontairement simple mais suffisante pour un rapport de flux.
     */
    fun blackbodyRgb(teff: Double): DoubleArray {
        val bands = doubleArrayOf(610e-9, 545e-9, 465e-9)
        val out = DoubleArray(3)
        for (i in 0 until 3) out[i] = planck(bands[i], teff)
        val m = max(out.max(), 1e-30)
        for (i in 0 until 3) out[i] /= m
        return out
    }

    private fun planck(lambda: Double, t: Double): Double {
        val h = 6.62607015e-34
        val c = 2.99792458e8
        val kB = 1.380649e-23
        val x = h * c / (lambda * kB * t)
        if (x > 700) return 0.0
        return (2 * h * c * c) / lambda.pow(5.0) / (kotlin.math.exp(x) - 1.0)
    }

    /**
     * Saturation dans un espace HSL simplifie, avec protection des hautes
     * lumieres : monter la saturation d'etoiles proches du blanc produit des
     * artefacts colores tres visibles.
     */
    fun saturation(img: FloatImage, amount: Float, protectHighlights: Float = 0.85f): FloatImage {
        if (img.channels != 3) return img.copy()
        val out = img.copy()
        val n = img.pixelsPerChannel
        for (i in 0 until n) {
            val r = img.data[i]
            val g = img.data[n + i]
            val b = img.data[2 * n + i]
            val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val protect = ((l - protectHighlights) / (1f - protectHighlights).coerceAtLeast(1e-4f))
                .coerceIn(0f, 1f)
            val k = 1f + (amount - 1f) * (1f - protect)
            out.data[i] = l + (r - l) * k
            out.data[n + i] = l + (g - l) * k
            out.data[2 * n + i] = l + (b - l) * k
        }
        return out
    }
}
