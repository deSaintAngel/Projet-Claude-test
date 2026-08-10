package com.astrostack.core.registration

import com.astrostack.core.image.FloatImage
import com.astrostack.core.stars.Star
import com.astrostack.core.stars.StarDetector

/** Strategie de recalage. Le choix depend entierement du sujet image. */
enum class RegistrationMode {
    /** Aucun recalage : poses deja alignees (sorties « stacked » du Seestar). */
    NONE,

    /** Appariement d'etoiles par triangles + RANSAC. Ciel profond, champ stellaire. */
    STARS,

    /** Correlation de phase globale. Nebuleuse sans etoiles exploitables, nightscape. */
    PHASE_GLOBAL,

    /** Correlation de phase sur une zone choisie par l'utilisateur. Planetaire, detail lunaire. */
    PHASE_ZONE,

    /** Centre du disque solaire ou lunaire. Le mode a utiliser pour un transit ou une eclipse. */
    DISC,

    /** Disque + alignement multi-points. Lune/Soleil plein champ en imagerie chanceuse. */
    DISC_MULTIPOINT,

    /** Correlation de phase globale + multi-points. Planetaire haute resolution. */
    PHASE_MULTIPOINT,

    /**
     * Recalage sur etoiles puis derive lineaire imposee : mode cometaire.
     * Le noyau reste fixe, les etoiles filent.
     */
    COMET,
}

/** Resultat du recalage d'une pose. */
data class FrameRegistration(
    val index: Int,
    val name: String,
    val transform: Transform2D?,
    val field: MultiPointAlign.DisplacementField? = null,
    val stars: Int = 0,
    val fwhm: Float = Float.NaN,
    val eccentricity: Float = Float.NaN,
    val quality: Double = 0.0,
    val background: Double = 0.0,
    val rms: Double = Double.NaN,
    val accepted: Boolean = true,
    val reason: String? = null,
) {
    val isReference: Boolean get() = transform?.isIdentity == true
}

/**
 * Orchestre le recalage d'une sequence par rapport a une pose de reference.
 *
 * L'objet est *statefull* : la reference est preparee une fois (detection
 * d'etoiles, disque, imagette de zone), puis chaque pose est traitee
 * independamment. Cela permet de traiter une sequence en flux, sans jamais
 * charger plus de deux images en memoire — contrainte determinante sur
 * mobile.
 */
class Registrar(
    val mode: RegistrationMode,
    val starOptions: StarDetector.Options = StarDetector.Options(),
    val matchOptions: StarMatcher.Options = StarMatcher.Options(),
    val mapOptions: MultiPointAlign.Options = MultiPointAlign.Options(),
    /** Zone d'interet pour [RegistrationMode.PHASE_ZONE] : (x, y, largeur, hauteur). */
    val zone: IntArray? = null,
    /** Derive du noyau cometaire, en pixels par seconde, dans le repere de la reference. */
    val cometDriftX: Double = 0.0,
    val cometDriftY: Double = 0.0,
    val qualityMetric: QualityMetrics.Metric = QualityMetrics.Metric.GRADIENT,
) {

    private var refImage: FloatImage? = null
    private var refStars: List<Star> = emptyList()
    private var refDisc: DiscDetector.Disc? = null
    private var refZonePatch: FloatImage? = null
    private var refTimeSeconds: Double = 0.0

    var referenceStars: List<Star> = emptyList()
        private set

    /** Prepare la reference. A appeler une seule fois, avant [register]. */
    fun setReference(img: FloatImage, timeSeconds: Double = 0.0) {
        refImage = img
        refTimeSeconds = timeSeconds
        when (mode) {
            RegistrationMode.STARS, RegistrationMode.COMET -> {
                refStars = StarDetector.detect(img, starOptions)
                referenceStars = refStars
            }
            RegistrationMode.DISC, RegistrationMode.DISC_MULTIPOINT -> {
                refDisc = DiscDetector.detect(img)
            }
            RegistrationMode.PHASE_ZONE -> {
                refZonePatch = extractZone(img)
            }
            else -> {}
        }
    }

    private fun extractZone(img: FloatImage): FloatImage {
        val z = zone ?: intArrayOf(
            img.width / 4, img.height / 4, img.width / 2, img.height / 2,
        )
        val size = Fft.nextPowerOfTwo(minOf(z[2], z[3]).coerceAtLeast(32)).coerceAtMost(512)
        val x0 = (z[0] + z[2] / 2 - size / 2).coerceIn(0, maxOf(0, img.width - size))
        val y0 = (z[1] + z[3] / 2 - size / 2).coerceIn(0, maxOf(0, img.height - size))
        val w = minOf(size, img.width - x0)
        val h = minOf(size, img.height - y0)
        return img.crop(x0, y0, w, h)
    }

    /** Recale une pose sur la reference. */
    fun register(index: Int, name: String, img: FloatImage, timeSeconds: Double = 0.0): FrameRegistration {
        val ref = refImage ?: return FrameRegistration(index, name, null, accepted = false, reason = "Aucune reference")
        val quality = QualityMetrics.sharpness(img, qualityMetric)
        val background = QualityMetrics.backgroundLevel(img)

        return when (mode) {
            RegistrationMode.NONE ->
                FrameRegistration(index, name, Transform2D.identity(), quality = quality, background = background)

            RegistrationMode.STARS -> registerStars(index, name, img, quality, background, null)

            RegistrationMode.COMET -> {
                val dt = timeSeconds - refTimeSeconds
                val drift = Transform2D.translation(-cometDriftX * dt, -cometDriftY * dt)
                registerStars(index, name, img, quality, background, drift)
            }

            RegistrationMode.PHASE_GLOBAL, RegistrationMode.PHASE_MULTIPOINT -> {
                val bin = phaseScaleFactor(ref)
                val s = PhaseCorrelation.estimate(prepareForPhase(ref), prepareForPhase(img))
                if (s.confidence < 3f) {
                    FrameRegistration(
                        index, name, null, quality = quality, background = background,
                        accepted = false, reason = "Correlation de phase peu fiable (%.1f sigma)".format(s.confidence),
                    )
                } else {
                    // Le decalage a ete mesure sur l'image binnee.
                    val t = Transform2D.translation(s.dx * bin, s.dy * bin)
                    val field = if (mode == RegistrationMode.PHASE_MULTIPOINT) {
                        MultiPointAlign.computeField(ref, Warp.apply(img, t), mapOptions)
                    } else null
                    FrameRegistration(index, name, t, field, quality = quality, background = background)
                }
            }

            RegistrationMode.PHASE_ZONE -> {
                val refPatch = refZonePatch!!
                val patch = extractZoneLike(img, refPatch)
                val s = PhaseCorrelation.estimate(refPatch, patch)
                if (s.confidence < 3f) {
                    FrameRegistration(
                        index, name, null, quality = quality, background = background,
                        accepted = false, reason = "Zone de reference non retrouvee",
                    )
                } else {
                    FrameRegistration(
                        index, name, Transform2D.translation(s.dx, s.dy),
                        quality = quality, background = background,
                    )
                }
            }

            RegistrationMode.DISC, RegistrationMode.DISC_MULTIPOINT -> {
                val rd = refDisc
                val d = DiscDetector.detect(img)
                if (rd == null || d == null) {
                    FrameRegistration(
                        index, name, null, quality = quality, background = background,
                        accepted = false, reason = "Disque non detecte",
                    )
                } else {
                    val t = DiscDetector.align(rd, d)
                    val field = if (mode == RegistrationMode.DISC_MULTIPOINT) {
                        MultiPointAlign.computeField(ref, Warp.apply(img, t), mapOptions)
                    } else null
                    FrameRegistration(index, name, t, field, quality = quality, background = background)
                }
            }
        }
    }

    private fun registerStars(
        index: Int,
        name: String,
        img: FloatImage,
        quality: Double,
        background: Double,
        extra: Transform2D?,
    ): FrameRegistration {
        val stars = StarDetector.detect(img, starOptions)
        val fwhm = StarDetector.medianFwhm(stars)
        val ecc = StarDetector.medianEccentricity(stars)
        if (stars.size < 5) {
            return FrameRegistration(
                index, name, null, stars = stars.size, fwhm = fwhm, eccentricity = ecc,
                quality = quality, background = background,
                accepted = false, reason = "Seulement ${stars.size} etoile(s) detectee(s)",
            )
        }
        val result = StarMatcher.match(stars, refStars, matchOptions)
            ?: return FrameRegistration(
                index, name, null, stars = stars.size, fwhm = fwhm, eccentricity = ecc,
                quality = quality, background = background,
                accepted = false, reason = "Appariement stellaire echoue",
            )

        // Deuxieme passe : on reapparie au plus proche voisin avec la solution
        // grossiere, ce qui ramene bien plus de paires que les triangles seuls
        // et abaisse nettement l'erreur residuelle.
        val refined = StarMatcher.matchNearest(stars, refStars, result.transform, 4.0)
        var t = result.transform
        var rms = result.rms
        if (refined.size >= result.pairs.size) {
            val better = StarMatcher.ransac(refined, matchOptions)
            if (better != null && better.inliers >= result.inliers) {
                t = better.transform
                rms = better.rms
            }
        }
        if (extra != null) t = extra.compose(t)

        return FrameRegistration(
            index, name, t, stars = stars.size, fwhm = fwhm, eccentricity = ecc,
            quality = quality, background = background, rms = rms,
        )
    }

    /**
     * Prepare une image pour la correlation de phase : reduction a une
     * puissance de deux raisonnable pour tenir dans la memoire d'un mobile
     * tout en gardant assez de details.
     */
    private fun prepareForPhase(img: FloatImage): FloatImage {
        val target = 1024
        val m = minOf(img.width, img.height)
        val bin = maxOf(1, m / target)
        val small = if (bin > 1) img.binned(bin) else img
        // Plus grande puissance de deux tenant dans l'image : on garde le
        // maximum de champ, la FFT exigeant une taille radix-2.
        var size = Fft.nextPowerOfTwo(minOf(small.width, small.height))
        if (size > minOf(small.width, small.height)) size /= 2
        val s = size.coerceAtLeast(64)
        val x0 = (small.width - s) / 2
        val y0 = (small.height - s) / 2
        return small.crop(x0.coerceAtLeast(0), y0.coerceAtLeast(0), s.coerceAtMost(small.width), s.coerceAtMost(small.height))
    }

    private fun extractZoneLike(img: FloatImage, refPatch: FloatImage): FloatImage {
        val z = zone ?: intArrayOf(img.width / 4, img.height / 4, img.width / 2, img.height / 2)
        val w = refPatch.width
        val h = refPatch.height
        val x0 = (z[0] + z[2] / 2 - w / 2).coerceIn(0, maxOf(0, img.width - w))
        val y0 = (z[1] + z[3] / 2 - h / 2).coerceIn(0, maxOf(0, img.height - h))
        return img.crop(x0, y0, minOf(w, img.width - x0), minOf(h, img.height - y0))
    }

    /**
     * Le facteur d'echelle utile pour la correlation de phase quand on a
     * sous-echantillonne : les decalages mesures doivent etre remis a
     * l'echelle de l'image d'origine.
     */
    fun phaseScaleFactor(img: FloatImage): Int {
        val target = 1024
        val m = minOf(img.width, img.height)
        return maxOf(1, m / target)
    }
}
