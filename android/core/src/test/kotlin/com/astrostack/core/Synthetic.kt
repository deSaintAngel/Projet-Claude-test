package com.astrostack.core

import com.astrostack.core.image.BayerPattern
import com.astrostack.core.image.FloatImage
import com.astrostack.core.registration.Transform2D
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generateurs d'images synthetiques pour les tests.
 *
 * Toute la validation du moteur repose sur des scenes dont la verite
 * terrain est connue exactement : positions d'etoiles, transformation
 * appliquee, gradient injecte. C'est le seul moyen de verifier qu'un
 * recalage retrouve bien le decalage impose, au dixieme de pixel pres.
 */
object Synthetic {

    data class StarSpec(val x: Double, val y: Double, val flux: Double, val fwhm: Double)

    fun starField(
        width: Int,
        height: Int,
        count: Int,
        seed: Int = 42,
        margin: Int = 30,
        fwhm: Double = 3.0,
        /**
         * Flux minimal. Fixe a 0,15 pour que meme la plus faible etoile
         * culmine a ~7 sigma au-dessus du bruit par defaut : les tests
         * mesurent alors la qualite du detecteur, pas la limite de detection
         * du jeu de donnees.
         */
        minFlux: Double = 0.15,
    ): List<StarSpec> {
        val rng = Random(seed)
        return List(count) {
            StarSpec(
                x = margin + rng.nextDouble() * (width - 2.0 * margin),
                y = margin + rng.nextDouble() * (height - 2.0 * margin),
                flux = minFlux + rng.nextDouble().let { v -> v * v * v } * 3.0,
                fwhm = fwhm * (0.9 + rng.nextDouble() * 0.2),
            )
        }
    }

    /** Rend une liste d'etoiles gaussiennes sur un fond constant, avec bruit. */
    fun render(
        width: Int,
        height: Int,
        stars: List<StarSpec>,
        background: Float = 0.05f,
        noise: Float = 0.002f,
        seed: Int = 7,
        channels: Int = 1,
    ): FloatImage {
        val img = FloatImage(width, height, channels)
        java.util.Arrays.fill(img.data, background)
        for (s in stars) {
            val sigma = s.fwhm / 2.3548
            val r = (sigma * 4).toInt().coerceAtLeast(2)
            val amp = s.flux / (2 * Math.PI * sigma * sigma)
            val x0 = (s.x - r).toInt().coerceAtLeast(0)
            val x1 = (s.x + r).toInt().coerceAtMost(width - 1)
            val y0 = (s.y - r).toInt().coerceAtLeast(0)
            val y1 = (s.y + r).toInt().coerceAtMost(height - 1)
            for (y in y0..y1) for (x in x0..x1) {
                val dx = x - s.x
                val dy = y - s.y
                val v = amp * exp(-(dx * dx + dy * dy) / (2 * sigma * sigma))
                for (c in 0 until channels) img[c, x, y] = img[c, x, y] + v.toFloat()
            }
        }
        if (noise > 0f) {
            val rng = Random(seed)
            for (i in img.data.indices) {
                img.data[i] += (gaussian(rng) * noise).toFloat()
                if (img.data[i] < 0f) img.data[i] = 0f
            }
        }
        return img
    }

    fun transformStars(stars: List<StarSpec>, t: Transform2D): List<StarSpec> =
        stars.map { StarSpec(t.applyX(it.x, it.y), t.applyY(it.x, it.y), it.flux, it.fwhm) }

    /** Disque uniforme a bord adouci : modele de Soleil ou de Lune. */
    fun disc(width: Int, height: Int, cx: Double, cy: Double, radius: Double, level: Float = 0.8f): FloatImage {
        val img = FloatImage(width, height, 1)
        for (y in 0 until height) for (x in 0 until width) {
            val dx = x - cx
            val dy = y - cy
            val d = Math.sqrt(dx * dx + dy * dy)
            val v = ((radius - d) / 1.5 + 0.5).coerceIn(0.0, 1.0)
            img[0, x, y] = (0.02 + v * level).toFloat()
        }
        return img
    }

    /** Gradient lineaire + composante quadratique : modele de pollution lumineuse. */
    fun gradient(width: Int, height: Int, amplitude: Float = 0.1f): FloatImage {
        val img = FloatImage(width, height, 1)
        for (y in 0 until height) for (x in 0 until width) {
            val fx = x.toDouble() / width
            val fy = y.toDouble() / height
            img[0, x, y] = (amplitude * (0.3 + 0.5 * fx + 0.4 * fy - 0.3 * fx * fy)).toFloat()
        }
        return img
    }

    /** Motif texture deterministe, utile pour la correlation de phase. */
    fun texture(width: Int, height: Int, seed: Int = 3): FloatImage {
        val img = FloatImage(width, height, 1)
        val rng = Random(seed)
        val blobs = List(120) {
            Triple(rng.nextDouble() * width, rng.nextDouble() * height, 3.0 + rng.nextDouble() * 12.0)
        }
        for (y in 0 until height) for (x in 0 until width) {
            var v = 0.2
            for ((bx, by, br) in blobs) {
                val dx = x - bx
                val dy = y - by
                v += 0.35 * exp(-(dx * dx + dy * dy) / (2 * br * br))
            }
            img[0, x, y] = v.toFloat().coerceIn(0f, 1f)
        }
        return img
    }

    /** Echantillonne une image RGB en motif de Bayer. */
    fun toBayer(rgb: FloatImage, pattern: BayerPattern): FloatImage {
        val out = FloatImage(rgb.width, rgb.height, 1)
        for (y in 0 until rgb.height) for (x in 0 until rgb.width) {
            val c = com.astrostack.core.calib.Debayer.colorAt(pattern, x, y)
            out[0, x, y] = rgb[c, x, y]
        }
        return out
    }

    /** Image RGB douce : sert de verite terrain pour le dematricage. */
    fun smoothColor(width: Int, height: Int): FloatImage {
        val img = FloatImage(width, height, 3)
        for (y in 0 until height) for (x in 0 until width) {
            val fx = x.toDouble() / width * 2 * Math.PI
            val fy = y.toDouble() / height * 2 * Math.PI
            img[0, x, y] = (0.5 + 0.3 * sin(fx * 1.5)).toFloat()
            img[1, x, y] = (0.5 + 0.3 * cos(fy * 1.5)).toFloat()
            img[2, x, y] = (0.5 + 0.2 * sin(fx + fy)).toFloat()
        }
        return img
    }

    /** Tirage gaussien par Box-Muller. */
    fun gaussian(rng: Random): Double {
        var u = 0.0
        while (u <= 1e-12) u = rng.nextDouble()
        val v = rng.nextDouble()
        return Math.sqrt(-2.0 * Math.log(u)) * cos(2 * Math.PI * v)
    }
}
