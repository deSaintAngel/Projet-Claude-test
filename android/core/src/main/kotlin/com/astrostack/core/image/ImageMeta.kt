package com.astrostack.core.image

/** Motif de la matrice de Bayer tel que declare par le capteur. */
enum class BayerPattern { NONE, RGGB, BGGR, GRBG, GBRG;

    companion object {
        fun parse(s: String?): BayerPattern = when (s?.trim()?.uppercase()) {
            "RGGB" -> RGGB
            "BGGR" -> BGGR
            "GRBG" -> GRBG
            "GBRG" -> GBRG
            else -> NONE
        }
    }
}

/**
 * Metadonnees utiles au pipeline. Volontairement minimales : seuls les
 * champs qui influencent un traitement sont conserves (appairage des darks
 * par temps de pose/gain/temperature, dematricage, echelle de plaque).
 */
data class ImageMeta(
    val name: String = "",
    val exposure: Double = 0.0,
    val gain: Int = -1,
    val offset: Int = -1,
    val ccdTemp: Double = Double.NaN,
    val dateObs: String? = null,
    val instrument: String? = null,
    val filter: String? = null,
    val objectName: String? = null,
    val bayer: BayerPattern = BayerPattern.NONE,
    val bayerOffsetX: Int = 0,
    val bayerOffsetY: Int = 0,
    val pixelSizeUm: Double = Double.NaN,
    val focalLengthMm: Double = Double.NaN,
    val bitDepth: Int = 16,
    val bottomUp: Boolean = false,
    val extra: Map<String, String> = emptyMap(),
) {
    /** Echelle de plaque en secondes d'arc par pixel, si les infos optiques sont presentes. */
    val arcsecPerPixel: Double
        get() = if (pixelSizeUm.isNaN() || focalLengthMm.isNaN() || focalLengthMm <= 0.0) Double.NaN
        else 206.264806 * pixelSizeUm / focalLengthMm

    /** Deux poses sont calibrables ensemble si pose/gain/offset concordent. */
    fun matchesCalibration(other: ImageMeta, exposureTolerance: Double = 0.05): Boolean {
        val expOk = kotlin.math.abs(exposure - other.exposure) <= exposureTolerance * maxOf(1.0, exposure)
        val gainOk = gain < 0 || other.gain < 0 || gain == other.gain
        return expOk && gainOk
    }
}

/** Image + metadonnees : l'unite manipulee par tout le pipeline. */
data class AstroImage(val image: FloatImage, val meta: ImageMeta) {
    val width get() = image.width
    val height get() = image.height
    val channels get() = image.channels
}
