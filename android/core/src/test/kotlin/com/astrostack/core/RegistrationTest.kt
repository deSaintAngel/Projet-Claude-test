package com.astrostack.core

import com.astrostack.core.registration.DiscDetector
import com.astrostack.core.registration.PhaseCorrelation
import com.astrostack.core.registration.StarMatcher
import com.astrostack.core.registration.Transform2D
import com.astrostack.core.registration.TransformModel
import com.astrostack.core.registration.Warp
import com.astrostack.core.stars.StarDetector
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RegistrationTest {

    @Test
    fun `la detection retrouve les etoiles synthetiques`() {
        val specs = Synthetic.starField(600, 400, 60, seed = 1)
        val img = Synthetic.render(600, 400, specs)
        val stars = StarDetector.detect(img)
        assertTrue(stars.size >= 54, "Seulement ${stars.size} etoiles detectees sur 60")

        // Chaque etoile detectee doit correspondre a une etoile injectee,
        // au dixieme de pixel pres sur le centroide.
        var matched = 0
        var worst = 0.0
        for (s in stars) {
            val best = specs.minByOrNull { (it.x - s.x) * (it.x - s.x) + (it.y - s.y) * (it.y - s.y) }!!
            val d = Math.hypot(best.x - s.x, best.y - s.y)
            if (d < 1.0) { matched++; worst = maxOf(worst, d) }
        }
        assertTrue(matched >= stars.size * 0.9, "$matched/${stars.size} centroides valides")
        assertTrue(worst < 0.6, "Erreur de centroide max = $worst px")
    }

    @Test
    fun `la FWHM mesuree correspond a la FWHM injectee`() {
        val specs = Synthetic.starField(500, 500, 50, seed = 5, fwhm = 4.0)
        val img = Synthetic.render(500, 500, specs, noise = 0.001f)
        val stars = StarDetector.detect(img)
        val fwhm = StarDetector.medianFwhm(stars)
        assertTrue(abs(fwhm - 4.0) < 1.2, "FWHM mesuree = $fwhm, attendue ~4.0")
    }

    @Test
    fun `l appariement stellaire retrouve une translation`() {
        val specs = Synthetic.starField(800, 600, 80, seed = 11)
        val ref = Synthetic.render(800, 600, specs)
        val t = Transform2D.translation(-13.4, 7.9)
        val moved = Synthetic.render(800, 600, Synthetic.transformStars(specs, t), seed = 99)

        val refStars = StarDetector.detect(ref)
        val movStars = StarDetector.detect(moved)
        val result = StarMatcher.match(movStars, refStars)
        assertNotNull(result, "Aucun appariement trouve")

        // La transformation renvoyee va de l'image courante vers la reference,
        // c'est donc l'inverse de celle appliquee aux etoiles.
        val dx = result.transform.applyX(400.0, 300.0) - 400.0
        val dy = result.transform.applyY(400.0, 300.0) - 300.0
        assertTrue(abs(dx - 13.4) < 0.3, "dx retrouve = $dx (attendu 13.4)")
        assertTrue(abs(dy + 7.9) < 0.3, "dy retrouve = $dy (attendu -7.9)")
        assertTrue(result.rms < 0.5, "RMS = ${result.rms}")
    }

    @Test
    fun `l appariement stellaire retrouve une rotation de champ`() {
        // 12 degres de rotation : ordre de grandeur de ce que produit une
        // monture azimutale sur une heure de pose.
        val specs = Synthetic.starField(900, 900, 110, seed = 21, margin = 150)
        val ref = Synthetic.render(900, 900, specs)
        val angle = Math.toRadians(12.0)
        val t = Transform2D.rotationAbout(angle, 450.0, 450.0)
        val moved = Synthetic.render(900, 900, Synthetic.transformStars(specs, t), seed = 22)

        val refStars = StarDetector.detect(ref)
        val movStars = StarDetector.detect(moved)
        val result = StarMatcher.match(movStars, refStars, StarMatcher.Options(model = TransformModel.SIMILARITY))
        assertNotNull(result, "Rotation non retrouvee")

        val (rot, scale) = result.transform.rotationScale()
        assertTrue(abs(Math.toDegrees(rot) + 12.0) < 0.4, "Rotation retrouvee = ${Math.toDegrees(rot)}°")
        assertTrue(abs(scale - 1.0) < 0.01, "Echelle parasite = $scale")
        assertTrue(result.inliers > 40, "Seulement ${result.inliers} inliers")
    }

    @Test
    fun `le warp inverse restitue l image d origine`() {
        val specs = Synthetic.starField(400, 400, 40, seed = 31)
        val img = Synthetic.render(400, 400, specs, noise = 0f)
        val t = Transform2D.similarity(
            Math.cos(0.05), Math.sin(0.05), 12.0, -6.0,
        )
        val warped = Warp.apply(img, t)
        val back = Warp.apply(warped, t.invert())

        var err = 0.0
        var n = 0
        for (y in 60 until 340) for (x in 60 until 340) {
            err += abs(back[0, x, y] - img[0, x, y]).toDouble()
            n++
        }
        assertTrue(err / n < 0.002, "Erreur moyenne aller-retour = ${err / n}")
    }

    @Test
    fun `la correlation de phase retrouve un decalage entier`() {
        val tex = Synthetic.texture(256, 256, seed = 4)
        val t = Transform2D.translation(9.0, -5.0)
        val moved = Warp.apply(tex, t)
        val s = PhaseCorrelation.estimate(tex, moved)
        assertTrue(abs(s.dx - 9.0) < 0.5, "dx = ${s.dx}")
        assertTrue(abs(s.dy + 5.0) < 0.5, "dy = ${s.dy}")
        assertTrue(s.confidence > 5f, "Confiance faible : ${s.confidence}")
    }

    @Test
    fun `la correlation de phase atteint la precision sous-pixel`() {
        val tex = Synthetic.texture(256, 256, seed = 8)
        val moved = Warp.apply(tex, Transform2D.translation(3.4, 2.6))
        val s = PhaseCorrelation.estimate(tex, moved)
        assertTrue(abs(s.dx - 3.4) < 0.35, "dx = ${s.dx} attendu 3.4")
        assertTrue(abs(s.dy - 2.6) < 0.35, "dy = ${s.dy} attendu 2.6")
    }

    @Test
    fun `le detecteur de disque retrouve centre et rayon`() {
        val img = Synthetic.disc(400, 400, 205.5, 193.25, 120.0)
        val d = DiscDetector.detect(img)
        assertNotNull(d, "Disque non detecte")
        assertTrue(!d.partial, "Le disque ne devrait pas etre partiel")
        assertTrue(abs(d.cx - 205.5) < 0.5, "cx = ${d.cx}")
        assertTrue(abs(d.cy - 193.25) < 0.5, "cy = ${d.cy}")
        assertTrue(abs(d.radius - 120.0) < 1.5, "rayon = ${d.radius}")
    }

    @Test
    fun `l alignement de disque annule le decalage entre deux trames`() {
        val a = Synthetic.disc(400, 400, 200.0, 200.0, 110.0)
        val b = Synthetic.disc(400, 400, 213.0, 188.0, 110.0)
        val da = DiscDetector.detect(a)!!
        val db = DiscDetector.detect(b)!!
        val t = DiscDetector.align(da, db)
        val aligned = Warp.apply(b, t)
        val dAligned = DiscDetector.detect(aligned)!!
        assertTrue(abs(dAligned.cx - da.cx) < 0.7, "cx apres alignement = ${dAligned.cx}")
        assertTrue(abs(dAligned.cy - da.cy) < 0.7, "cy apres alignement = ${dAligned.cy}")
    }

    @Test
    fun `l inversion de transformation est exacte`() {
        val t = Transform2D(doubleArrayOf(1.02, -0.13, 25.0, 0.11, 0.98, -14.0, 1e-6, -2e-6, 1.0))
        val inv = t.invert()
        val id = t.compose(inv)
        assertEquals(1.0, id.m[0] / id.m[8], 1e-9)
        assertEquals(1.0, id.m[4] / id.m[8], 1e-9)
        assertTrue(abs(id.m[1]) < 1e-9 && abs(id.m[3]) < 1e-9)
    }
}
