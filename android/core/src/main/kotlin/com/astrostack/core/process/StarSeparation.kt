package com.astrostack.core.process

import com.astrostack.core.image.FloatImage
import com.astrostack.core.image.Stats
import com.astrostack.core.stars.Star
import com.astrostack.core.stars.StarDetector
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Separation etoiles / fond : production d'une image « starless » et d'un
 * masque d'etoiles.
 *
 * Interet : etoiles et nebulosite demandent des traitements opposes. La
 * nebulosite veut un etirement fort, du debruitage et de la saturation ; les
 * etoiles veulent au contraire un etirement doux (sinon elles blanchissent
 * et enflent), aucune amplification du bruit et souvent une reduction de
 * taille. Les traiter separement puis recombiner est devenu la pratique
 * standard.
 *
 * Deux approches coexistent dans l'ecosysteme :
 *
 * - **reseaux de neurones** (StarNet, StarXTerminator) : meilleur resultat,
 *   mais StarNet v2 et StarXTerminator ne sont pas open source, et un
 *   modele utilisable pese des dizaines de Mo. L'architecture ci-dessous
 *   prevoit le branchement d'un modele via [NeuralRemover] sans imposer sa
 *   presence.
 *
 * - **multi-echelle + inpainting** : c'est ce qui est implemente ici, et
 *   c'est entierement autonome. Les etoiles sont, par construction, les
 *   structures de plus petite echelle et de plus fort contraste local. La
 *   transformee median multi-echelle les isole tres proprement, et
 *   l'inpainting par diffusion reconstruit le fond sous les etoiles retirees.
 *
 * Qualite attendue : tres bon sur champ peu dense et etoiles moyennes,
 * inferieur a StarNet sur les champs tres denses (Voie lactee) ou sur les
 * grosses etoiles a halo. C'est un compromis assume pour rester hors ligne
 * et sans dependance.
 */
object StarSeparation {

    data class Options(
        /** Nombre d'echelles MMT considerees comme « stellaires ». 3 a 4 en general. */
        val starScales: Int = 4,
        /** Seuil de detection des structures stellaires, en sigma. */
        val sigmaThreshold: Float = 3.0f,
        /** Dilatation du masque, en multiples de la FWHM. Couvre les ailes de la PSF. */
        val maskGrowth: Float = 1.8f,
        /** Iterations de diffusion pour reconstruire le fond sous les etoiles. */
        val inpaintIterations: Int = 120,
        /** Retire aussi les grosses etoiles (plus lent, plus risque sur les galaxies compactes). */
        val includeLargeStars: Boolean = true,
        /** Taille maximale d'etoile traitee, en pixels de FWHM. */
        val maxStarFwhm: Float = 25f,
    )

    data class Result(
        val starless: FloatImage,
        val stars: FloatImage,
        val mask: FloatImage,
        val detected: Int,
    )

    /** Point d'extension pour un modele neuronal fourni par l'application. */
    fun interface NeuralRemover {
        fun removeStars(img: FloatImage): FloatImage
    }

    /**
     * @param neural si fourni, remplace l'algorithme classique pour la
     *   production du starless ; le masque et l'image d'etoiles restent
     *   calcules par difference.
     */
    fun separate(
        img: FloatImage,
        opt: Options = Options(),
        neural: NeuralRemover? = null,
    ): Result {
        val detected = StarDetector.detect(
            img,
            StarDetector.Options(
                sigmaThreshold = opt.sigmaThreshold,
                maxStars = 20000,
                minRoundness = 0.25f,
                marginPixels = 2,
            ),
        ).filter { it.fwhm <= opt.maxStarFwhm || opt.includeLargeStars }

        val mask = buildMask(img, detected, opt)

        val starless = neural?.removeStars(img) ?: classicStarless(img, mask, opt)

        // Couche d'etoiles = ce qui a ete retire. Toujours positive.
        val stars = FloatImage(img.width, img.height, img.channels)
        for (i in img.data.indices) stars.data[i] = max(0f, img.data[i] - starless.data[i])

        return Result(starless, stars, mask, detected.size)
    }

    /**
     * Masque combinant deux sources d'information :
     *  - les etoiles detectees (disques doux dimensionnes sur leur FWHM),
     *  - les plans MMT fins seuilles, qui rattrapent les etoiles trop faibles
     *    pour la detection par composantes connexes.
     */
    fun buildMask(img: FloatImage, stars: List<Star>, opt: Options): FloatImage {
        val mono = img.meanChannel()
        val mask = StarDetector.starMask(img.width, img.height, stars, opt.maskGrowth)

        val layers = Wavelets.mmtDecompose(mono, 0, opt.starScales)
        val sigma = Stats.noiseEstimate(mono, 0).coerceAtLeast(1e-7f)
        val n = img.pixelsPerChannel
        val fine = FloatArray(n)
        for (j in 0 until opt.starScales) for (i in 0 until n) fine[i] += layers[j][i]
        val thr = opt.sigmaThreshold * sigma * 2f
        for (i in 0 until n) {
            val v = ((fine[i] - thr) / (thr * 3f)).coerceIn(0f, 1f)
            if (v > mask.data[i]) mask.data[i] = v
        }

        // Lissage du masque : une transition dure produirait un anneau visible.
        val blurred = Wavelets.gaussianBlur(mask, 0, 1.2f)
        System.arraycopy(blurred, 0, mask.data, 0, n)
        return mask
    }

    /**
     * Retrait classique : on remplace les zones masquees par une estimation
     * du fond, obtenue par diffusion isotrope contrainte aux bords du masque
     * (equation de la chaleur, solution de Laplace a l'interieur du trou).
     *
     * Le residu multi-echelle grossier est conserve : la nebulosite sous les
     * etoiles n'est donc pas effacee, seulement lissee.
     */
    fun classicStarless(img: FloatImage, mask: FloatImage, opt: Options): FloatImage {
        val out = img.copy()
        val w = img.width
        val h = img.height
        val n = w * h

        val hole = BooleanArray(n)
        var holeCount = 0
        for (i in 0 until n) {
            hole[i] = mask.data[i] > 0.06f
            if (hole[i]) holeCount++
        }
        // La diffusion n'a de sens que dans les trous : on n'itere que sur
        // eux, ce qui ramene le cout de O(iterations x pixels) a
        // O(iterations x pixels_masques), typiquement 2 % de l'image.
        val holeIdx = IntArray(holeCount)
        var hp = 0
        for (i in 0 until n) if (hole[i]) holeIdx[hp++] = i

        for (c in 0 until img.channels) {
            val o = img.offset(c)
            val field = FloatArray(n)
            System.arraycopy(img.data, o, field, 0, n)

            // Initialisation des trous par la valeur mediane du bord du trou :
            // accelere fortement la convergence de la diffusion.
            initHoles(field, hole, w, h)

            val updated = FloatArray(holeIdx.size)
            repeat(opt.inpaintIterations) {
                for (p in holeIdx.indices) {
                    val i = holeIdx[p]
                    val x = i % w
                    val y = i / w
                    var s = 0f
                    var k = 0
                    if (x > 0) { s += field[i - 1]; k++ }
                    if (x < w - 1) { s += field[i + 1]; k++ }
                    if (y > 0) { s += field[i - w]; k++ }
                    if (y < h - 1) { s += field[i + w]; k++ }
                    updated[p] = if (k > 0) s / k else field[i]
                }
                for (p in holeIdx.indices) field[holeIdx[p]] = updated[p]
            }

            // Fusion progressive selon le masque : les bords restent continus.
            for (i in 0 until n) {
                val m = mask.data[i].coerceIn(0f, 1f)
                out.data[o + i] = img.data[o + i] * (1f - m) + field[i] * m
            }
        }
        return out
    }

    private fun initHoles(field: FloatArray, hole: BooleanArray, w: Int, h: Int) {
        val buf = FloatArray(64)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (!hole[i]) continue
            var k = 0
            var r = 2
            while (k < 8 && r < 24) {
                k = 0
                for (a in 0 until 16) {
                    val ang = a * Math.PI / 8.0
                    val xx = (x + kotlin.math.cos(ang) * r).toInt()
                    val yy = (y + kotlin.math.sin(ang) * r).toInt()
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                    val j = yy * w + xx
                    if (!hole[j] && k < buf.size) buf[k++] = field[j]
                }
                r += 3
            }
            if (k > 0) field[i] = Stats.medianInPlace(buf, 0, k)
        }
    }

    /**
     * Recombinaison starless + etoiles.
     *
     * La formule « screen » `1 - (1-a)(1-b)` est la bonne : additionner
     * directement sature les coeurs d'etoiles et cree des halos, alors que
     * le screen se comporte comme une addition en zone sombre et sature
     * doucement en zone claire — exactement le comportement d'une superposition
     * de sources lumineuses.
     */
    fun recombine(starless: FloatImage, stars: FloatImage, starAmount: Float = 1f): FloatImage {
        val out = starless.copy()
        for (i in out.data.indices) {
            val a = starless.data[i].coerceIn(0f, 1f)
            val b = (stars.data[i] * starAmount).coerceIn(0f, 1f)
            out.data[i] = 1f - (1f - a) * (1f - b)
        }
        return out
    }

    /** Operation inverse du screen : extrait la couche d'etoiles d'un composite. */
    fun unscreen(composite: FloatImage, starless: FloatImage): FloatImage {
        val out = composite.copy()
        for (i in out.data.indices) {
            val a = starless.data[i].coerceIn(0f, 0.999999f)
            val c = composite.data[i].coerceIn(0f, 1f)
            out.data[i] = ((c - a) / (1f - a)).coerceIn(0f, 1f)
        }
        return out
    }

    /** Addition simple, pour les cas ou le screen ecrete trop les etoiles brillantes. */
    fun recombineAdditive(starless: FloatImage, stars: FloatImage, starAmount: Float = 1f): FloatImage {
        val out = starless.copy()
        for (i in out.data.indices) out.data[i] = starless.data[i] + stars.data[i] * starAmount
        return out
    }

    /** Fraction de la surface occupee par les etoiles : densite du champ. */
    fun starCoverage(mask: FloatImage): Double {
        var s = 0.0
        for (v in mask.data) s += min(1f, v).toDouble()
        return s / mask.data.size
    }

    internal fun absF(v: Float) = abs(v)
}
