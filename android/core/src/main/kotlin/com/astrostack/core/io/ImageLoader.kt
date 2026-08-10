package com.astrostack.core.io

import com.astrostack.core.image.AstroImage
import com.astrostack.core.image.ImageMeta

/**
 * Point d'entree unique de lecture, avec decodeurs enfichables.
 *
 * FITS et TIFF sont geres nativement par le moteur. Les formats grand public
 * (JPEG, PNG, HEIF, WebP) sont delegues a la plateforme : l'application
 * enregistre un decodeur adosse a `BitmapFactory` au demarrage.
 */
object ImageLoader {

    fun interface Decoder {
        fun decode(source: ImageSource): AstroImage
    }

    private val decoders = LinkedHashMap<String, Decoder>()

    /** Extensions gerees sans decodeur externe. */
    val NATIVE_EXTENSIONS: Set<String> = FitsIO.EXTENSIONS + TiffIO.EXTENSIONS

    /** Extensions typiquement fournies par la plateforme. */
    val PLATFORM_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "heic", "heif", "bmp")

    @Synchronized
    fun registerDecoder(extensions: Collection<String>, decoder: Decoder) {
        for (e in extensions) decoders[e.lowercase()] = decoder
    }

    @Synchronized
    fun supports(extension: String): Boolean {
        val e = extension.lowercase()
        return e in NATIVE_EXTENSIONS || e in decoders
    }

    fun isSupported(source: ImageSource): Boolean = supports(source.extension)

    fun load(source: ImageSource): AstroImage {
        val ext = source.extension
        return when {
            ext in FitsIO.EXTENSIONS -> FitsIO.read(source)
            ext in TiffIO.EXTENSIONS -> TiffIO.read(source)
            else -> {
                val d = synchronized(this) { decoders[ext] }
                    ?: throw UnsupportedOperationException("Format non gere: .$ext (${source.name})")
                d.decode(source)
            }
        }
    }

    /** Entete seule quand c'est possible, sinon lecture complete. */
    fun loadMeta(source: ImageSource): ImageMeta = when (source.extension) {
        in FitsIO.EXTENSIONS -> FitsIO.readMeta(source)
        else -> ImageMeta(name = source.name)
    }
}
